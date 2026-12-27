"""Reattach the ten unavailable Listening files through the current media store."""

import hashlib
import re
from pathlib import Path

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1"
AUDIO = Path(r"C:\Users\msi gaming\Downloads\AudioLR")
CODES = (
    "TST-000233", "TST-000234", "TST-000235", "TST-000238", "TST-000239",
    "TST-000240", "TST-000266", "TST-000272", "TST-000283", "TST-000299",
)


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def verify_remote(session, path, expected_hash):
    value = hashlib.sha256()
    with session.get(API + path, stream=True, timeout=90) as response:
        if response.status_code != 200 or not response.headers.get("Content-Type", "").startswith("audio/"):
            return False
        for chunk in response.iter_content(1024 * 1024):
            value.update(chunk)
    return value.hexdigest() == expected_hash


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.id::text,t.code,t.builder_content#>>'{parts,0,audioFilename}',
                              t.builder_content#>>'{parts,0,audioUrl}',f.checksum_sha256,f.size_bytes
                         from tests t join learning_resource_files f on
                           f.id::text=substring(t.builder_content#>>'{parts,0,audioUrl}'
                                                from '/files/([0-9a-f-]{36})/content')
                        where t.code=any(%s) and t.status='DRAFT'
                        order by t.code""", (list(CODES),))
        rows = cursor.fetchall()
    if {row[1] for row in rows} != set(CODES):
        raise RuntimeError("Expected exactly ten unavailable draft audio files")
    session = authorized_session("phong20040610a4@gmail.com")
    for test_id, code, filename, old_url, expected_hash, expected_size in rows:
        path = AUDIO / filename
        if not path.is_file() or path.stat().st_size != expected_size:
            raise RuntimeError(f"Missing or changed source audio for {code}")
        checksum = digest(path)
        if checksum.lower() != expected_hash.lower():
            raise RuntimeError(f"Source audio checksum differs for {code}")
        endpoint = f"{API}/admin/test-bank/{test_id}"
        detail_response = session.get(endpoint, timeout=30)
        detail_response.raise_for_status()
        detail = detail_response.json()
        part = detail["builderContent"]["parts"][0]
        if detail["code"] != code or detail["status"] != "DRAFT":
            raise RuntimeError(f"Draft changed for {code}")
        current_url = part.get("audioUrl")
        if current_url != old_url:
            if verify_remote(session, current_url, checksum):
                print("ALREADY_FIXED", code, flush=True)
                continue
            raise RuntimeError(f"Audio was edited by another user for {code}")
        if verify_remote(session, current_url, checksum):
            print("ALREADY_PLAYABLE", code, flush=True)
            continue
        with path.open("rb") as stream:
            upload = session.post(f"{API}/admin/library/media",
                                  files={"file": (filename, stream, "audio/mpeg")}, timeout=180)
        upload.raise_for_status()
        media = upload.json()
        if not verify_remote(session, media["fileUrl"], checksum):
            raise RuntimeError(f"Uploaded audio failed delivery or checksum verification for {code}")
        part["audioUrl"] = media["fileUrl"]
        part["audioFilename"] = filename
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        update = session.put(endpoint, json=payload, timeout=60)
        update.raise_for_status()
        saved_url = update.json()["builderContent"]["parts"][0]["audioUrl"]
        if saved_url != media["fileUrl"]:
            raise RuntimeError(f"New audio URL was not saved for {code}")
        print("REPAIRED", code, flush=True)


if __name__ == "__main__":
    main()
