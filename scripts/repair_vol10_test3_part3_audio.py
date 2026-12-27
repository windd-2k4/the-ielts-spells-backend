"""Swap the broken Part 3 audio link for an identical verified library file.

Dry run by default. --apply publishes a new test version.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000151"
BAD_FILE = "99334c64-df1f-481c-8c41-7e8518c8afac"
GOOD_FILE = "0600d309-9d36-4bf0-8fa3-7e40e044e2fb"
FILE_URL = "/admin/library/files/{}/content"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
        cursor.execute("select checksum_sha256,size_bytes from learning_resource_files where id=%s", (BAD_FILE,))
        checksum, size = cursor.fetchone()
        cursor.execute("select size_bytes from learning_resource_files where id=%s", (GOOD_FILE,))
        assert cursor.fetchone()[0] == size == 12361512
    assert checksum == "2301dae3a585e78dd715fd74456f6bdba88b7bd161327193d6f893cb85272ece"
    session = authorized_session("phong20040610a4@gmail.com")
    media_url = "https://api.theieltsspells.io.vn/api/v1" + FILE_URL.format(GOOD_FILE)
    response = session.head(media_url, timeout=30)
    assert response.status_code == 200 and response.headers.get("Content-Type", "").startswith("audio/")
    endpoint = f"{API}/{test_id}"
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    assert builder["audioMode"] == "PER_PART"
    part = next(p for p in builder["parts"] if p["partNo"] == 3)
    assert part["audioUrl"] == FILE_URL.format(BAD_FILE)
    part["audioUrl"] = FILE_URL.format(GOOD_FILE)
    part["audioFilename"] = "L16_T2_Autonomous-Underwater-Vehicles-AUVs.mp3"
    if not args.apply:
        print("READY", CODE, "Part 3 audio replacement")
        return
    checked(session.post(endpoint + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45))
    detail = checked(session.get(endpoint, timeout=45))
    payload = {key: detail.get(key) for key in (
        "title", "description", "skill", "testType", "durationMinutes",
        "version", "tags", "draftRevision", "collection",
    )}
    payload["builderContent"] = builder
    detail = checked(session.put(endpoint, json=payload, timeout=60))
    validation = checked(session.get(endpoint + "/validation", timeout=45))
    if not validation["publishable"]:
        raise RuntimeError(str(validation["issues"]))
    checked(session.patch(endpoint + "/status", json={
        "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
    }, timeout=60))
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select v.builder_content from tests t join test_versions v
            on v.id=t.current_published_version_id where t.code=%s""", (CODE,))
        published = cursor.fetchone()[0]
    assert next(p for p in published["parts"] if p["partNo"] == 3)["audioUrl"] == FILE_URL.format(GOOD_FILE)
    print("PUBLISHED", CODE, "Part 3 audio verified")


if __name__ == "__main__":
    main()
