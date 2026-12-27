"""Restore the notes and table layout for published Trimera Listening.

Read-only dry run by default. --apply publishes a new version.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000265"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
NOTES = """# Location
- southern Europe
- mountainous region overlooking a plain

# History
- 12,000 years ago: hunter-gatherers lived in area
- 5,000 years ago: farmers lived on banks of the rivers
- 2,500 years ago: became a trade centre
- 300 BC: invaded by Greeks
- 100 BC: invaded by Romans - trade in grain, olives and [[1]]
- 518 AD: city abandoned following earthquake

# Rediscovery of site
- 1706: French explorer believed the site was the remains of a [[2]]
- 19th century: a map was made of the site
- 1982: a complete [[3]] was made

# Excavation
- the [[4]] was the first place to be excavated
- a number of [[5]] were discovered
- evidence of a [[6]] industry was found"""
TABLE = """Buildings | Where | Notes
Doric House | Eastern area | inhabitants came here to collect [[7]]
Theatre | next to a stone [[8]] | capacity of 5,000
Stairway | south-western area | has sculptures of [[9]]
Roman Baths | central area | a statue of a Roman [[10]] was found"""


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
    groups = builder["parts"][0]["questionGroups"]
    assert len(groups) == 2
    first, second = groups
    assert [q["number"] for q in first["questions"]] == list(range(1, 7))
    assert [q["number"] for q in second["questions"]] == list(range(7, 11))
    assert first["typeFormat"] == "NOTE_COMPLETION" and second["typeFormat"] == "TABLE_COMPLETION"
    assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", NOTES)] == list(range(1, 7))
    assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", TABLE)] == list(range(7, 11))
    first["gapFillTemplate"] = NOTES
    second["gapFillTitle"] = "Important buildings"
    second["gapFillTemplate"] = TABLE
    first["questions"][2]["prompt"] = "1982: a complete ___ was made"
    first["questions"][3]["prompt"] = "The ___ was the first place to be excavated"
    first["questions"][4]["prompt"] = "A number of ___ were discovered"
    first["questions"][5]["prompt"] = "Evidence of a ___ industry was found"
    second["questions"][1]["prompt"] = "Theatre | Where: next to a stone ___ | Notes: capacity of 5,000"
    if not args.apply:
        print("READY", CODE, "notes and table")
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
    groups = published["parts"][0]["questionGroups"]
    assert groups[0]["gapFillTemplate"] == NOTES and groups[1]["gapFillTemplate"] == TABLE
    print("PUBLISHED", CODE, "layouts verified")


if __name__ == "__main__":
    main()
