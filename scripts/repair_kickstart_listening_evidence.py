"""Add transcript-verified evidence to the 20 Kickstart Listening questions.

Dry run by default; --apply publishes a new version.
"""

import argparse
import copy
import html
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000200"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
EVIDENCE = {
    1: "He's going to the football match in the afternoon.",
    2: "No, that's in the evening.",
    3: "But he'd like a bicycle ride.",
    4: "Your father wants to take Simon to the park in the afternoon.",
    5: "And then, a quiet evening watching TV.",
    6: "Have you been sailing before? No.",
    7: "The most I can pay is £380.",
    8: "October's too late for me, so I'll go in September.",
    9: "Well, I'd prefer a lake in the mountains.",
    10: "Can I pay by credit card?",
    11: "But first, they're taken to ride in the park away from the traffic.",
    12: "Then the instructors themselves are in blue shirts.",
    13: "all our instructors have to submit a reference",
    14: "their instructor might tell them a story",
    15: "Now, what happens if there's rain? Do the classes still run? Oh yes.",
    16: "And a snack for break time?",
    17: "Charlie has to take medication every few hours",
    18: "every child's helmet fits properly",
    19: "they'll meet up in the tent",
    20: "$199. We've managed to keep the price more or less the same as last year.",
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
    assert len(builder["parts"]) == 3
    assert len(EVIDENCE) == 20
    for part in builder["parts"]:
        transcript = html.unescape(re.sub(r"<[^>]+>", " ", part.get("transcriptHtml") or ""))
        transcript = re.sub(r"\s+", " ", transcript)
        for group in part["questionGroups"]:
            evidence_map = group.setdefault("questionEvidenceQuotes", {})
            for question in group["questions"]:
                number = question["number"]
                quote = EVIDENCE[number]
                assert quote.lower() in transcript.lower(), (number, quote)
                question["evidenceQuote"] = quote
                evidence_map[str(number)] = quote
                assert question.get("explanation") and question.get("correctAnswers")
    if not args.apply:
        print("READY", CODE, "20 transcript evidence quotes")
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
    for part in published["parts"]:
        for group in part["questionGroups"]:
            for q in group["questions"]:
                assert q["evidenceQuote"] == EVIDENCE[q["number"]]
    print("PUBLISHED", CODE, "20 evidence quotes verified")


if __name__ == "__main__":
    main()
