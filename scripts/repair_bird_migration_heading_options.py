"""Restore the three source heading options in published Bird Migration.

Dry run by default. --apply creates and publishes a new version.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000202"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
FIXES = {
    "iii": ("The food supply and the cold season", "The influence of weather on the migration route"),
    "vi": ("The obstacles of wind", "The best wintering grounds for birds"),
    "ix": ("The dangers of a long journey", "The contrast between long-distance migration and short-distance migration"),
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
    assert group["typeFormat"] == "MATCHING_HEADINGS"
    assert len(group["questions"]) == 7
    options = {o["code"]: o for o in group["sharedOptions"]}
    assert set(options) == {"i", "ii", "iii", "iv", "v", "vi", "vii", "viii", "ix", "x"}
    for key, (old, new) in FIXES.items():
        assert options[key]["text"] == old
        options[key]["text"] = new
    if not args.apply:
        print("READY", CODE, "source headings iii, vi, ix")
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
    current = {o["code"]: o["text"] for o in published["passages"][0]["questionGroups"][0]["sharedOptions"]}
    assert all(current[key] == new for key, (_, new) in FIXES.items())
    print("PUBLISHED", CODE, "heading options verified")


if __name__ == "__main__":
    main()
