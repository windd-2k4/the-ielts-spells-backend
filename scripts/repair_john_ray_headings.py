"""Restore all nine source headings and their roman labels in John Ray Reading.

Dry run by default; --apply publishes a new version.
"""

import argparse
import copy
import uuid

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000205"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
SOURCE = {
    "i": "Ray’s account of his working methods",
    "ii": "The botanical expert who inspired Ray",
    "iii": "A succession of academic achievements",
    "iv": "Ray’s informal tuition",
    "v": "Ray’s appreciation of his contemporary academic culture",
    "vi": "A childhood interest in plants",
    "vii": "Plans for a bold new project",
    "viii": "A description of the content of Ray’s first book",
    "ix": "A change of direction for Ray",
}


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
    group = builder["passages"][0]["questionGroups"][0]
    assert group["typeFormat"] == "MATCHING_HEADINGS" and len(group["questions"]) == 7
    existing = {o["text"]: o for o in group["sharedOptions"]}
    assert len(existing) == 7 and set(existing).issubset(set(SOURCE.values()))
    answer_ids = {a for q in group["questions"] for a in q["correctAnswers"]}
    assert answer_ids.issubset({o["id"] for o in existing.values()})
    options = []
    for code, text in SOURCE.items():
        if text in existing:
            option = existing[text]
            option["code"] = code
        else:
            option = {
                "id": str(uuid.uuid5(uuid.NAMESPACE_URL, f"{CODE}:heading:{code}")),
                "code": code,
                "text": text,
            }
        options.append(option)
    group["sharedOptions"] = options
    assert answer_ids.issubset({o["id"] for o in options})
    if not args.apply:
        print("READY", CODE, "nine headings and stable answer IDs")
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
    current = published["passages"][0]["questionGroups"][0]
    assert {o["code"]: o["text"] for o in current["sharedOptions"]} == SOURCE
    assert answer_ids == {a for q in current["questions"] for a in q["correctAnswers"]}
    print("PUBLISHED", CODE, "headings verified")


if __name__ == "__main__":
    main()
