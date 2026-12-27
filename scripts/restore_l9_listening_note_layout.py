"""Restore the complete note layout of two published L9 Listening tests.

Run from the backend repository. Without --apply this only checks the live data.
Publication creates a new version, retaining the previous version for old attempts.
"""

import argparse
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
UPDATES = {
    "TST-000262": {
        "title": "GAMIFICATION",
        "group_title": "Questions 1–10",
        "template": """# What is it?
- The use of gaming techniques in non-game situations
- In business, it is frequently used for [[1]]
- Uses people’s desire to win a reward
- Not a new idea, e.g. incentive schemes were first used by [[2]]

# Uses
- To get online [[3]] quickly
- To persuade people to change their [[4]]
- For training purposes, e.g. simulators used by [[5]] and town planners

# Successful examples
- Official campaigns
- Australian government: to encourage people to [[6]] more
- Overseas local authority: to reward drivers for not speeding

# Health
- a staircase at a station that worked like a [[7]]
- a game that helps recovery when old people hurt their [[8]] in a fall

# Things to consider
- It’s important for gamification to be [[9]]
- Need to think about the laws regarding [[10]]""",
    },
    "TST-000263": {
        "title": "Absence from work",
        "template": """Absence may be frequent or occasional.
# Main factors involved
• the [[1]] of employees (e.g. females are likely to have responsibility for children)
• employees’ [[2]] (but the evidence is inconclusive)
• the [[3]] of the organization (absenteeism may be acceptable)
• the type of work (higher absence among employees in [[4]])
• the [[5]] of an employee’s work group

# Public sector versus private sector
Public sector has higher absence levels
Possible explanation—the public sector is less [[6]]
Systems may be more bureaucratic because of [[7]] factors (e.g. state controls)
More recent literature suggests public sector organisations usually
• have a [[8]] workforce
• have more female and more older employees
• provide [[9]] for longer, with fewer restrictions
• are less likely to [[10]] employees""",
        "group_title": "Questions 1–10",
    },
}


def checked(response):
    response.raise_for_status()
    return response.json()


def target_group(detail, code):
    assert detail["code"] == code and detail["status"] in {"PUBLISHED", "DRAFT"}, code
    parts = detail["builderContent"]["parts"]
    assert len(parts) == 1 and len(parts[0]["questionGroups"]) == 1, code
    group = parts[0]["questionGroups"][0]
    assert group["typeFormat"] == "NOTE_COMPLETION", code
    assert [q["number"] for q in group["questions"]] == list(range(1, 11)), code
    assert group.get("gapFillTemplate"), code
    return group


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute(
            "select id::text, code from tests where code = any(%s) and status in ('PUBLISHED', 'DRAFT')",
            (list(UPDATES),),
        )
        rows = cursor.fetchall()
    assert {code for _, code in rows} == set(UPDATES), "Missing L9 tests"
    session = authorized_session("phong20040610a4@gmail.com")
    for test_id, code in sorted(rows, key=lambda row: row[1]):
        endpoint = f"{API}/{test_id}"
        detail = checked(session.get(endpoint, timeout=45))
        group = target_group(detail, code)
        update = UPDATES[code]
        template = update["template"]
        assert [int(n) for n in re.findall(r"\[\[(\d+)\]\]", template)] == list(range(1, 11)), code
        if (detail["status"] == "PUBLISHED" and detail["builderContent"].get("format") == "SECTION_4"
                and group.get("gapFillTitle") == update["title"]
                and group["gapFillTemplate"] == template
                and group["title"] == update.get("group_title", group["title"])):
            print("ALREADY_CURRENT", code, flush=True)
            continue
        assert group.get("gapFillTitle") in (None, update["title"]), code
        assert group["gapFillTemplate"] == template or not group.get("gapFillTitle"), code
        if not args.apply:
            print("READY", code, "new note headings and context", flush=True)
            continue
        if detail["status"] == "PUBLISHED":
            checked(session.post(endpoint + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45))
            detail = checked(session.get(endpoint, timeout=45))
        group = target_group(detail, code)
        assert detail["builderContent"].get("format") in {"SECTION_1", "SECTION_4"}, code
        detail["builderContent"]["format"] = "SECTION_4"
        group["gapFillTitle"] = update["title"]
        group["gapFillTemplate"] = template
        if "group_title" in update:
            assert group["title"] in ("Complete the notes below.", update["group_title"]), code
            group["title"] = update["group_title"]
        payload = {key: detail.get(key) for key in (
            "title", "description", "skill", "testType", "durationMinutes", "version",
            "tags", "draftRevision", "collection",
        )}
        payload["builderContent"] = detail["builderContent"]
        detail = checked(session.put(endpoint, json=payload, timeout=60))
        validation = checked(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: {validation['issues']}")
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        published = checked(session.get(endpoint, timeout=45))
        published_group = target_group(published, code)
        assert published_group["gapFillTitle"] == update["title"]
        assert published_group["gapFillTemplate"] == template
        print("PUBLISHED", code, flush=True)


if __name__ == "__main__":
    main()
