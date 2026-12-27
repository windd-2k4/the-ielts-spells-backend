"""Restore one missing source word in the published guitar passage."""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000196"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
OLD = "At the end of the 19th century, manufacturer Orville Gibson"
NEW = "At the end of the 19th century, guitar manufacturer Orville Gibson"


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
    endpoint = f"{API}/{test_id}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    passage = builder["passages"][0]
    assert passage["content"].count(OLD) == 1
    passage["content"] = passage["content"].replace(OLD, NEW)
    if not args.apply:
        print("READY", CODE)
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
    assert NEW in published["passages"][0]["content"]
    print("PUBLISHED", CODE, "source word verified")


if __name__ == "__main__":
    main()
