"""Restore Swimming Lessons note layout from its source screenshots."""

import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


TEMPLATE = """# Classes available
Example: Water Babies
For babies of three months upwards
Focus: water familiarisation using [[1]]
Cost: £3.80 per lesson

# Beginners
For people with no experience of swimming
Focus: [[2]] techniques; opening the eyes underwater; swimming five metres

# Intermediate
Focus: learning main swimming strokes; introduction to [[3]]; swimming underwater; [[4]] in the water
Cost: £61 per course
Other information: maximum of 12 pupils per class; class is for [[5]]

# Advances
Focus: more efficient techniques; improving [[6]]; competitions

# Other information
Date when Intermediate course begins: Tuesday [[7]] (need to register soon)
Time: 7.30 p.m.
Participants will be provided with a swimming [[8]]
Bring change for the [[9]]

# Benefits of swimming
Health benefits
Improvement in [[10]]
Could save a life"""


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code='TST-000277'")
        test_id = cursor.fetchone()[0]
    session = authorized_session("phong20040610a4@gmail.com")
    endpoint = f"https://api.theieltsspells.io.vn/api/v1/admin/test-bank/{test_id}"
    detail = checked(session.get(endpoint, timeout=45))
    assert detail["status"] == "PUBLISHED"
    group = detail["builderContent"]["parts"][0]["questionGroups"][0]
    assert group["gapFillTemplate"] != TEMPLATE
    assert [int(n) for n in __import__("re").findall(r"\[\[(\d+)\]\]", TEMPLATE)] == list(range(1, 11))
    builder = copy.deepcopy(detail["builderContent"])
    builder["parts"][0]["questionGroups"][0]["gapFillTemplate"] = TEMPLATE
    checked(session.post(endpoint + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45))
    detail = checked(session.get(endpoint, timeout=45))
    payload = {key: detail.get(key) for key in (
        "title", "description", "skill", "testType", "durationMinutes",
        "version", "tags", "draftRevision", "collection",
    )}
    payload["builderContent"] = builder
    detail = checked(session.put(endpoint, json=payload, timeout=60))
    validation = checked(session.get(endpoint + "/validation", timeout=45))
    assert validation["publishable"], validation["issues"]
    detail = checked(session.patch(endpoint + "/status", json={
        "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
    }, timeout=60))
    print("PUBLISHED", detail["code"], detail["version"])


if __name__ == "__main__":
    main()
