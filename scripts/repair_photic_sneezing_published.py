"""Restore source-numbered notes and answers for published Photic Sneezing.

Dry run by default; --apply publishes a new version and preserves past attempts.
"""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000291"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
TEMPLATE = """# Background
Some people react to sunlight by:
- a prickle in the nose, relieved by a sneeze
- faster [[1]]
- watery eyes
This 'photic' sneeze cannot be controlled and is a [[2]] reflex.

# Sneezing in general
- A sneeze is caused by some kind of irritation in the nose.
- Nerve endings in the [[3]] are stimulated, leading to an explosion of air.
- It is co-ordinated by the same mechanism that controls the production of [[4]].

# Research into photic sneezing
The condition has been known for thousands of years.
Aristotle: Why does the sun cause sneezing while a [[5]] does not?
Bacon showed the cause was light.
Everett found 80% of photic sneezers shared the habit with [[6]].

# Indicators
Photic sneezers usually produce the same [[7]] of sneezes.
The reaction is caused by a [[8]] in brightness.
The sneeze takes [[9]] to recharge.

# Application
The condition was often ignored apart from some research on photic sneezing among [[10]].
But studying it may result in breakthroughs for more serious conditions."""
ANSWER_DATA = {
    1: ("faster ___", "breathing", "an increase in their breathing rate"),
    2: ("This 'photic' sneeze cannot be controlled and is a ___ reflex.", "common", "And it's very common."),
    3: ("Nerve endings in the ___ are stimulated, leading to an explosion of air.", "face", "stimulation of the nerve endings all over the face"),
    4: ("It is co-ordinated by the same mechanism that controls the production of ___.", "tears", "for example, tears in the eyes"),
    5: ("Aristotle: Why does the sun cause sneezing while a ___ does not?", "fire", "whereas the heat of a fire does not?"),
    6: ("Everett found 80% of photic sneezers shared the habit with ___.", "relatives", "80% of sneezers reported other sneezers among their relatives"),
    7: ("Photic sneezers usually produce the same ___ of sneezes.", "number", "almost always sneeze a set number of times"),
    8: ("The reaction is caused by a ___ in brightness.", "contrast", "the sneeze depends on a contrast"),
    9: ("The sneeze takes ___ to recharge.", "time", "The body needs time before it can be recharged"),
    10: ("The condition was often ignored apart from some research on photic sneezing among ___.", "pilots", "for pilots"),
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
    assert len(builder["parts"]) == 1 and builder["format"] == "SECTION_4"
    group = builder["parts"][0]["questionGroups"][0]
    questions = group["questions"]
    assert group["typeFormat"] == "NOTE_COMPLETION"
    assert [q["number"] for q in questions] == list(range(1, 11))
    assert questions[1]["correctAnswers"] == ["face"]
    assert [int(x) for x in re.findall(r"\[\[(\d+)\]\]", TEMPLATE)] == list(range(1, 11))
    source = builder["sourceMaterial"]["answerExplanationEvidenceText"].lower()
    group["title"] = "Questions 1–10"
    group["gapFillTitle"] = "PHOTIC SNEEZING"
    group["gapFillTemplate"] = TEMPLATE
    for number, (prompt, answer, evidence) in ANSWER_DATA.items():
        q = questions[number - 1]
        q["prompt"] = prompt
        q["correctAnswers"] = [answer]
        q["acceptableAnswers"] = [answer]
        q["evidenceQuote"] = evidence
        q["explanation"] = f"Bài nghe nêu '{evidence}'. Từ phù hợp với chỗ trống là '{answer}'."
        group["questionEvidenceQuotes"][str(number)] = evidence
        assert answer.lower() in source and evidence.lower() in source
    if not args.apply:
        print("READY", CODE, "source answers 1-10 and note layout")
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
    current = published["parts"][0]["questionGroups"][0]
    assert current["gapFillTemplate"] == TEMPLATE
    assert [q["correctAnswers"][0] for q in current["questions"]] == [x[1] for x in ANSWER_DATA.values()]
    print("PUBLISHED", CODE, "answers and layout verified")


if __name__ == "__main__":
    main()
