"""Restore source heading choices and Section B placement in Multi-tasking.

Dry run by default; --apply publishes a new version.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000204"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
OPTIONS = {
    "ii": ("How the brain processes multiple tasks", "The effects of multi-tasking on neurological structure"),
    "viii": ("The effects of modern technology on attention span", "Gender and the structure of the brain"),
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
    passage = builder["passages"][0]
    group = passage["questionGroups"][0]
    assert group["typeFormat"] == "MATCHING_HEADINGS"
    opts = {o["code"]: o for o in group["sharedOptions"]}
    for code, (old, new) in OPTIONS.items():
        assert opts[code]["text"] == old
        opts[code]["text"] = new
    content = passage["content"]
    assert content.count("<p>It’s true that") == 1
    assert content.count("<p>B. Take the classic") == 1
    content = content.replace("<p>It’s true that", "<p>B. It’s true that")
    content = content.replace("<p>B. Take the classic", "<p>Take the classic")
    passage["content"] = content
    if not args.apply:
        print("READY", CODE, "headings and Section B")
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
    p = published["passages"][0]
    assert "<p>B. It’s true that" in p["content"] and "<p>B. Take the classic" not in p["content"]
    assert all({o["code"]: o["text"] for o in p["questionGroups"][0]["sharedOptions"]}[key] == new
               for key, (_, new) in OPTIONS.items())
    print("PUBLISHED", CODE, "source layout verified")


if __name__ == "__main__":
    main()
