"""Restore source table and question 6 in published Holiday on Jackson Island.

Dry run by default; --apply publishes a new version.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000276"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
FIRST_TEMPLATE = """Place | Anna's accommodation | Things Anna did | Anna's recommendation
Camford | with cousin (example) | went shopping in the market | need to take [[1]]
Newtown | — | bus tour | visit the [[2]]
Golden Beach | in a [[3]] | [[4]] | Stay for at least [[5]]
[[6]] | in a motel | went [[7]] | book some lessons in advance"""
SECOND_TEMPLATE = """- Try the [[8]] at the cafe on the mountain.
- Hire a [[9]].
- Buy a [[10]] before the holiday."""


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
    session = authorized_session("phong20040610a4@gmail.com")
    endpoint = f"{API}/{test_id}"
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    assert builder["format"] == "SECTION_1" and len(builder["parts"]) == 1
    groups = builder["parts"][0]["questionGroups"]
    assert len(groups) == 2
    first, second = groups
    assert [q["number"] for q in first["questions"]] == list(range(1, 8))
    assert [q["number"] for q in second["questions"]] == [8, 9, 10]
    assert first["questions"][5]["correctAnswers"] == ["motel"]
    assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", FIRST_TEMPLATE)] == list(range(1, 8))
    assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", SECOND_TEMPLATE)] == [8, 9, 10]
    source = builder["sourceMaterial"]["answerExplanationEvidenceText"]
    assert "White Mountain" in source and "in a motel" in source
    first["gapFillTitle"] = "Holiday on Jackson Island"
    first["gapFillTemplate"] = FIRST_TEMPLATE
    second["gapFillTitle"] = "More Advice"
    second["gapFillTemplate"] = SECOND_TEMPLATE
    q6 = first["questions"][5]
    q6["prompt"] = "Place: ___; Anna's accommodation: in a motel"
    q6["correctAnswers"] = ["White Mountain"]
    q6["acceptableAnswers"] = ["White Mountain"]
    q6["explanation"] = "Câu 6 nằm ở cột địa điểm. Anna nói họ đi vào trung tâm đảo tới White Mountain; 'in a motel' đã được cho sẵn ở cột chỗ ở."
    q6["evidenceQuote"] = "we drove into the center of the island to White Mountain"
    first["questionEvidenceQuotes"]["6"] = q6["evidenceQuote"]
    assert q6["evidenceQuote"] in source
    if not args.apply:
        print("READY", CODE, "question 6 and source layouts")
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
    assert groups[0]["questions"][5]["correctAnswers"] == ["White Mountain"]
    assert groups[0]["gapFillTemplate"] == FIRST_TEMPLATE
    assert groups[1]["gapFillTemplate"] == SECOND_TEMPLATE
    print("PUBLISHED", CODE, "question 6 and layouts verified")


if __name__ == "__main__":
    main()
