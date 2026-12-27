"""Publish versioned Section 4 audio without the ten-minute answer-transfer tail."""

import argparse
import hashlib
from pathlib import Path

from fix_intensive_source_gap_templates import API as TEST_API, checked_response
from prepare_trimmed_intensive_audio import TRANSFER_START
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1"
FOLDER = Path(__file__).resolve().parents[1] / "data" / "intensive-trimmed-audio"


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def remote_digest(session, url):
    value = hashlib.sha256()
    with session.get(API + url, stream=True, timeout=90) as response:
        response.raise_for_status()
        assert response.headers.get("Content-Type", "").startswith("audio/"), url
        for chunk in response.iter_content(1024 * 1024):
            value.update(chunk)
    return value.hexdigest()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--code", choices=TRANSFER_START)
    args = parser.parse_args()
    selected = [args.code] if args.code else list(TRANSFER_START)
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text,code,builder_content#>>'{parts,0,audioUrl}'
                          from tests where code=any(%s) and status='PUBLISHED' order by code""",
                       (selected,))
        rows = cursor.fetchall()
    assert len(rows) == len(selected)
    session = authorized_session("phong20040610a4@gmail.com")
    for test_id, code, old_url in rows:
        path = FOLDER / f"{code}-section-only.mp3"
        assert path.is_file(), path
        expected_hash = digest(path)
        endpoint = f"{TEST_API}/{test_id}"
        detail = checked_response(session.get(endpoint, timeout=45))
        assert detail["code"] == code and detail["status"] == "PUBLISHED"
        part = detail["builderContent"]["parts"][0]
        if part.get("audioFilename") == path.name and remote_digest(session, part["audioUrl"]) == expected_hash:
            print("ALREADY_PUBLISHED", code, flush=True)
            continue
        if part["audioUrl"] != old_url:
            if remote_digest(session, part["audioUrl"]) == expected_hash:
                print("ALREADY_PUBLISHED", code, flush=True)
                continue
            raise RuntimeError(f"{code}: audio changed during preparation")
        if not args.apply:
            print("READY", code, path.stat().st_size, flush=True)
            continue
        with path.open("rb") as stream:
            media_response = session.post(
                f"{API}/admin/library/media",
                files={"file": (path.name, stream, "audio/mpeg")}, timeout=180,
            )
        media = checked_response(media_response)
        assert remote_digest(session, media["fileUrl"]) == expected_hash, code
        checked_response(session.post(endpoint + "/revisions",
                                      json={"draftRevision": detail["draftRevision"]}, timeout=45))
        detail = checked_response(session.get(endpoint, timeout=45))
        part = detail["builderContent"]["parts"][0]
        assert part["audioUrl"] == old_url, code
        part["audioUrl"] = media["fileUrl"]
        part["audioFilename"] = path.name
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        detail = checked_response(session.put(endpoint, json=payload, timeout=60))
        validation = checked_response(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: validation failed {validation['issues']}")
        checked_response(session.patch(endpoint + "/status",
                                       json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                                       timeout=60))
        assert remote_digest(session, media["fileUrl"]) == expected_hash, code
        print("PUBLISHED", code, round(TRANSFER_START[code] / 60, 1), flush=True)


if __name__ == "__main__":
    main()
