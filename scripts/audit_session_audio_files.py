"""Verify current published Session audio bytes, duration, and section boundaries."""

import hashlib
import json
import re
import tempfile
from pathlib import Path

import av
import requests
from faster_whisper import WhisperModel

from audit_session_audio_alignment import TITLES, normal
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


OUTPUT = Path("data/session-1-2-audio-file-audit-20261220.json")


def main():
    session = authorized_session("phong20040610a4@gmail.com")
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute(
                """select t.title, t.builder_content, f.bucket_name, f.object_path,
                          f.size_bytes, f.checksum_sha256
                     from public.tests t
                     join public.learning_resource_files f on
                       f.id::text = substring(t.builder_content->'parts'->0->>'audioUrl'
                                               from '/files/([0-9a-f-]{36})/content')
                    where t.status='PUBLISHED' and t.title=any(%s)""",
                (list(TITLES),),
            )
            rows = cursor.fetchall()
    if len(rows) != 16 or {row[0] for row in rows} != TITLES:
        raise RuntimeError("Expected exactly sixteen published Listening audio files")

    original_open = av.open

    def compatible_open(*args, **kwargs):
        kwargs.pop("metadata_errors", None)
        return original_open(*args, **kwargs)

    av.open = compatible_open
    model = WhisperModel("tiny.en", device="cpu", compute_type="int8")
    results = []
    for title, builder, bucket, object_path, expected_size, checksum in sorted(rows):
        filename = None
        try:
            digest = hashlib.sha256()
            with tempfile.NamedTemporaryFile(prefix="ielts-audio-file-audit-", suffix=".mp3", delete=False) as file:
                filename = file.name
                file_id = re.search(r"/files/([0-9a-f-]{36})/content", builder["parts"][0]["audioUrl"]).group(1)
                access = session.get(
                    f"https://api.theieltsspells.io.vn/api/v1/admin/library/files/{file_id}/signed-url",
                    timeout=30,
                )
                access.raise_for_status()
                response = requests.get(access.json()["url"], stream=True, timeout=90)
                response.raise_for_status()
                size = 0
                for chunk in response.iter_content(chunk_size=1024 * 1024):
                    file.write(chunk)
                    digest.update(chunk)
                    size += len(chunk)
            with av.open(filename) as media:
                duration = media.duration / 1_000_000
                streams = [s for s in media.streams if s.type == "audio"]
                if not streams:
                    raise RuntimeError(f"No audio stream: {title}")
                stream = streams[0]
                stream_seconds = float(stream.duration * stream.time_base) if stream.duration else None
            if size != expected_size:
                raise RuntimeError(f"Storage size differs from database: {title}")
            checksum_matches = None if not checksum else digest.hexdigest().lower() == checksum.lower()
            if checksum_matches is False:
                raise RuntimeError(f"SHA256 checksum differs from database: {title}")
            if not 240 <= duration <= 900:
                raise RuntimeError(f"Unexpected section duration: {title}: {duration}")
            segments, _ = model.transcribe(
                filename, language="en", beam_size=1,
                clip_timestamps=f"0,40,{max(0, duration-38):.1f},{duration:.1f}",
                condition_on_previous_text=False,
            )
            boundaries = [(round(s.start, 1), round(s.end, 1), normal(s.text)) for s in segments]
            opening = " ".join(item[2] for item in boundaries if item[0] < 40)
            ending = " ".join(item[2] for item in boundaries if item[0] >= duration-40)
            result = {
                "title": title,
                "partNo": builder["parts"][0].get("partNo"),
                "seconds": round(duration, 3),
                "streamSeconds": round(stream_seconds, 3) if stream_seconds else None,
                "storedSeconds": builder["parts"][0].get("audioDurationSeconds"),
                "bytes": size,
                "checksumMatches": checksum_matches,
                "opening": opening,
                "ending": ending,
            }
            results.append(result)
            print(json.dumps(result, ensure_ascii=True), flush=True)
        finally:
            if filename:
                Path(filename).unlink(missing_ok=True)
    OUTPUT.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print("AUDITED", len(results), "FILES", flush=True)


if __name__ == "__main__":
    main()
