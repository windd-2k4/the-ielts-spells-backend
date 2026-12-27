"""Restore source headings and context in two mixed-format Listening tests.

Dry run by default; --apply publishes new versions.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
LAYOUTS = {
    "TST-000285": (1, "Why do people have a negative attitude to maths?", """Research method: interview
Importance | Females | Males
First-level importance | Poor [[4]] | Fear of [[5]]
Second-level importance | No obvious [[6]] | Belief that you need a [[7]] for maths
Third-level importance | Low awareness of alternative strategies to solve maths problems

# How do people solve maths questions?
Research method: [[8]] of people's strategies
Strategy | successful | unsuccessful
Most common strategy | Understanding the question as a [[9]] | Applying a solution learned previously
Second most common strategy | Using visualisation | Giving up after first [[10]] of the problem"""),
    "TST-000301": (1, "Clothes and equipment", """# Bring:
- boots with thick soles
- spare [[5]]
- light waterproofs
- sun cream: strength - [[6]]
- a [[7]] folder for map, etc."""),
}


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    session = authorized_session("phong20040610a4@gmail.com")
    for code, (group_index, title, template) in LAYOUTS.items():
        with connection() as db, db.cursor() as cursor:
            cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (code,))
            test_id = cursor.fetchone()[0]
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        builder = copy.deepcopy(detail["builderContent"])
        groups = builder["parts"][0]["questionGroups"]
        group = groups[group_index]
        nums = [q["number"] for q in group["questions"]]
        slots = [int(n) for n in re.findall(r"\[\[(\d+)\]\]", template)]
        assert nums == slots, (code, nums, slots)
        assert group["typeFormat"] in ("NOTE_COMPLETION", "TABLE_COMPLETION")
        group["gapFillTitle"] = title
        group["gapFillTemplate"] = template
        if not args.apply:
            print("READY", code, title)
            continue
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
            raise RuntimeError(f"{code}: {validation['issues']}")
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        with connection() as db, db.cursor() as cursor:
            cursor.execute("""select v.builder_content from tests t join test_versions v
                on v.id=t.current_published_version_id where t.code=%s""", (code,))
            published = cursor.fetchone()[0]
        assert published["parts"][0]["questionGroups"][group_index]["gapFillTemplate"] == template
        print("PUBLISHED", code)


if __name__ == "__main__":
    main()
