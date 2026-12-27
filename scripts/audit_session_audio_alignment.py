"""Read-only ASR spot check of Session 1–2 Listening media against stored transcripts.

Downloads each private audio asset to a temporary file, transcribes two excerpts,
compares the recognized speech with the saved transcript, and removes the temp file.
No database rows or storage objects are changed.
"""

import argparse
import html
import json
import re
import tempfile
from pathlib import Path

import av
import requests
from faster_whisper import WhisperModel
from rapidfuzz import fuzz

from import_source_listening_details import SOURCES
from repair_five_listening_drafts import connection


TITLES = set(SOURCES) | {
    "Rivermead School: facilities open to the public",
    "Presentation on Foot Injuries among Sports Players",
    "Vacuum cleaner",
}


def environment():
    values = {}
    for line in Path(".env").read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip().strip('"')
    return values


def normal(value):
    value = html.unescape(re.sub(r"<[^>]+>", " ", value)).lower()
    return re.sub(r"\s+", " ", re.sub(r"[^a-z0-9' ]+", " ", value)).strip()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--full", action="store_true", help="Transcribe the entire recording")
    parser.add_argument("--title", help="Transcribe one test only")
    args = parser.parse_args()
    # PyAV 19 removed this optional argument while the installed faster-whisper
    # decoder still passes it. Drop only that argument for this QA process.
    original_av_open = av.open

    def compatible_av_open(*args, **kwargs):
        kwargs.pop("metadata_errors", None)
        return original_av_open(*args, **kwargs)

    av.open = compatible_av_open
    env = environment()
    base = env["SUPABASE_URL"].rstrip("/")
    headers = {"Authorization": "Bearer " + env["SUPABASE_SERVICE_ROLE_KEY"]}
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute(
                """select t.title, t.builder_content, f.bucket_name, f.object_path, f.size_bytes
                   from public.tests t
                   join public.learning_resource_files f on
                     f.id::text = substring(t.builder_content->'parts'->0->>'audioUrl'
                                             from '/files/([0-9a-f-]{36})/content')
                   where t.status <> 'ARCHIVED' and t.title = any(%s)""",
                (list(TITLES),),
            )
            rows = cursor.fetchall()
    if {row[0] for row in rows} != TITLES:
        raise RuntimeError("The active Listening set is incomplete")
    if args.title:
        rows = [row for row in rows if row[0] == args.title]
        if len(rows) != 1:
            raise RuntimeError("Expected exactly one matching Listening test")

    model = WhisperModel("tiny.en", device="cpu", compute_type="int8")
    results = []
    for title, builder, bucket, object_path, expected_size in sorted(rows):
        filename = None
        try:
            with tempfile.NamedTemporaryFile(prefix="ielts-audio-qa-", suffix=".mp3", delete=False) as file:
                filename = file.name
                response = requests.get(
                    f"{base}/storage/v1/object/authenticated/{bucket}/{object_path}",
                    headers=headers,
                    stream=True,
                    timeout=90,
                )
                response.raise_for_status()
                size = 0
                for chunk in response.iter_content(chunk_size=1024 * 1024):
                    file.write(chunk)
                    size += len(chunk)
            if size != expected_size:
                raise RuntimeError("download size mismatch")
            segments, info = model.transcribe(
                filename, language="en", beam_size=1,
                clip_timestamps="0" if args.full else "0,80,150,220",
                condition_on_previous_text=False,
            )
            recognized = normal(" ".join(segment.text for segment in segments))
            transcript = normal(builder["parts"][0].get("transcriptHtml", ""))
            similarity = round(fuzz.partial_ratio(recognized, transcript), 1) if recognized else 0
            result = {
                "title": title, "audioSeconds": round(info.duration),
                "bytes": size, "recognizedWords": len(recognized.split()),
                "transcriptWords": len(transcript.split()),
                "partialSimilarity": similarity,
                "recognizedSample": recognized[:260],
                "recognizedEnding": recognized[-260:],
            }
            results.append(result)
            print(json.dumps(result, ensure_ascii=True), flush=True)
        finally:
            if filename:
                Path(filename).unlink(missing_ok=True)
    output = Path("data/session-1-2-rivermead-audio-20261218.json" if args.title
                  else "data/session-1-2-audio-alignment-full-20261218.json" if args.full
                  else "data/session-1-2-audio-alignment-20261218.json")
    output.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print("RESULTS_FILE", output, flush=True)


if __name__ == "__main__":
    main()
