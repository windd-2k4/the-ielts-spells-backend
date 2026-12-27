"""Read-only speech/transcript audit of every published Intensive Listening test.

Prints findings to the terminal; it does not create a report file or modify assets.
"""

import argparse
import html
import re
import tempfile
from pathlib import Path

import av
from faster_whisper import WhisperModel
from rapidfuzz import fuzz

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


def norm(value):
    value = html.unescape(re.sub(r"<[^>]*>", " ", value or "")).lower()
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9' ]+", " ", value)).strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--start", type=int, default=0)
    parser.add_argument("--limit", type=int, default=92)
    args = parser.parse_args()
    original_av_open = av.open

    def compatible_av_open(*a, **kw):
        kw.pop("metadata_errors", None)
        return original_av_open(*a, **kw)

    av.open = compatible_av_open
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.code,t.title,t.builder_content,f.id::text,f.size_bytes
                          from tests t join learning_resource_files f on
                          f.id::text = substring(t.builder_content->'parts'->0->>'audioUrl'
                          from '/files/([0-9a-f-]{36})/content')
                          where t.catalog_collection='INTENSIVE' and t.primary_skill='LISTENING'
                          and t.status='PUBLISHED' order by t.code""")
        rows = cursor.fetchall()
    assert len(rows) == 92
    rows = rows[args.start:args.start + args.limit]
    session = authorized_session("phong20040610a4@gmail.com")
    model = WhisperModel("tiny.en", device="cpu", compute_type="int8")
    for index, (code, title, builder, file_id, expected_size) in enumerate(rows, args.start):
        filename = None
        try:
            with tempfile.NamedTemporaryFile(prefix="ielts-audio-audit-", suffix=".mp3", delete=False) as file:
                filename = file.name
                response = session.get(
                    f"https://api.theieltsspells.io.vn/api/v1/admin/library/files/{file_id}/content",
                    stream=True, timeout=90,
                )
                response.raise_for_status()
                size = 0
                for chunk in response.iter_content(chunk_size=1024 * 1024):
                    file.write(chunk)
                    size += len(chunk)
            assert size == expected_size, (code, size, expected_size)
            segments, info = model.transcribe(
                filename, language="en", beam_size=1, condition_on_previous_text=False,
            )
            segments = list(segments)
            transcript = norm(builder["parts"][0]["transcriptHtml"])
            windows = [norm(" ".join(segment.text for segment in segments[i:i + 8]))
                       for i in range(0, len(segments), 8)]
            windows = [window for window in windows if len(window.split()) >= 8]
            scores = [fuzz.partial_ratio(window, transcript) for window in windows]
            scores.sort()
            median = round(scores[len(scores) // 2]) if scores else 0
            low = sum(score < 65 for score in scores)
            spoken = norm(" ".join(segment.text for segment in segments))
            first = norm(" ".join(segment.text for segment in segments[:8]))[:90]
            last = norm(" ".join(segment.text for segment in segments[-8:]))[:90]
            print(f"{index + 1:02d}/92 {code} {title} | {round(info.duration)}s | "
                  f"match {median}% | weak windows {low}/{len(scores)} | first: {first} | last: {last}",
                  flush=True)
        except Exception as exc:
            print(f"{index + 1:02d}/92 {code} ERROR {type(exc).__name__}: {exc}", flush=True)
        finally:
            if filename:
                Path(filename).unlink(missing_ok=True)


if __name__ == "__main__":
    main()
