"""Read-only ASR comparison for published Listening tests outside Intensive."""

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
    original_av_open = av.open

    def compatible_av_open(*args, **kwargs):
        kwargs.pop("metadata_errors", None)
        return original_av_open(*args, **kwargs)

    av.open = compatible_av_open
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.code,t.title,v.builder_content
                          from tests t join test_versions v
                          on v.id=t.current_published_version_id
                          where t.primary_skill='LISTENING' and t.status='PUBLISHED'
                          and coalesce(t.catalog_collection,'')<>'INTENSIVE'
                          order by t.code""")
        rows = cursor.fetchall()
    session = authorized_session("phong20040610a4@gmail.com")
    model = WhisperModel("tiny.en", device="cpu", compute_type="int8")
    for code, title, builder in rows:
        parts = builder.get("parts", [])
        full_url = builder.get("fullAudioUrl")
        items = [(full_url, parts)] if full_url else [(p.get("audioUrl"), [p]) for p in parts]
        for item_number, (url, relevant_parts) in enumerate(items, 1):
            filename = None
            try:
                file_id_match = re.search(r"/files/([0-9a-f-]{36})/content", url or "")
                download_url = (f"https://api.theieltsspells.io.vn/api/v1/admin/library/files/"
                                f"{file_id_match.group(1)}/content") if file_id_match else url
                if not download_url:
                    raise ValueError("Missing audio URL")
                with tempfile.NamedTemporaryFile(prefix="ielts-audio-audit-", suffix=".mp3", delete=False) as file:
                    filename = file.name
                    response = session.get(download_url, stream=True, timeout=120)
                    response.raise_for_status()
                    for chunk in response.iter_content(chunk_size=1024 * 1024):
                        file.write(chunk)
                segments, info = model.transcribe(filename, language="en", beam_size=1,
                                                   condition_on_previous_text=False)
                segments = list(segments)
                windows = [norm(" ".join(s.text for s in segments[i:i + 8]))
                           for i in range(0, len(segments), 8)]
                windows = [w for w in windows if len(w.split()) >= 8]
                part_transcripts = [norm(p.get("transcriptHtml")) for p in relevant_parts]
                combined = " ".join(part_transcripts)
                scores = sorted(fuzz.partial_ratio(w, combined) for w in windows)
                median = round(scores[len(scores) // 2]) if scores else 0
                weak = sum(score < 65 for score in scores)
                per_part = [max((fuzz.partial_ratio(w, transcript) for w in windows), default=0)
                            for transcript in part_transcripts]
                first = norm(" ".join(s.text for s in segments[:8]))[:75]
                last = norm(" ".join(s.text for s in segments[-8:]))[:75]
                print(f"{code} {title} file {item_number}/{len(items)} | {round(info.duration)}s | "
                      f"match {median}% | weak {weak}/{len(scores)} | "
                      f"per-part maxima {[round(x) for x in per_part]} | first {first} | last {last}",
                      flush=True)
            except Exception as exc:
                print(f"{code} file {item_number} ERROR {type(exc).__name__}: {exc}", flush=True)
            finally:
                if filename:
                    Path(filename).unlink(missing_ok=True)


if __name__ == "__main__":
    main()
