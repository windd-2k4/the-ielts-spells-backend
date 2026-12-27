"""Exercise selected published tests with the dedicated QA learner."""

import argparse
import html
import re

from audit_published_session_attempts import known_answers
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/student"
LEARNER = "demo.adaptive.ca3319@theieltsspells.io.vn"


def plain(value):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", value or ""))).strip()


def call(session, method, url, **kwargs):
    response = session.request(method, url, timeout=60, **kwargs)
    if not response.ok:
        raise RuntimeError(f"{method} {url}: {response.status_code} {response.text[:400]}")
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--code", action="append", required=True)
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select code,primary_skill,current_published_version_id::text,builder_content
            from tests where code = any(%s) and status='PUBLISHED' order by code""", (args.code,))
        rows = cursor.fetchall()
    assert {row[0] for row in rows} == set(args.code)
    session = authorized_session(LEARNER)
    for code, skill, version_id, builder in rows:
        route = skill.lower()
        answers = known_answers(builder)
        started = call(session, "POST", f"{API}/{route}/catalog/{version_id}/attempts",
                       params={"restart": "true"})
        attempt = started["attemptId"]
        sections = started["sections"]
        delivered = [q for section in sections for group in section["questionGroups"]
                     for q in group["questions"]]
        assert started["status"] == "IN_PROGRESS", code
        assert len(delivered) == len(answers), (code, len(delivered), len(answers))
        assert {q["number"] for q in delivered} == set(answers), code
        for section in sections:
            if skill == "READING":
                assert len(plain(section.get("contentHtml"))) > 200, (code, section.get("title"))
            else:
                assert section.get("audioUrl"), (code, section.get("title"))
        payload = {"responses": [{
            "questionKey": question["key"],
            "answer": answers[question["number"]],
            "clientRevision": 1,
        } for question in delivered]}
        saved = call(session, "PUT", f"{API}/{route}/attempts/{attempt}/responses", json=payload)
        assert len(saved["responses"]) == len(delivered), code
        resumed = call(session, "GET", f"{API}/{route}/attempts/{attempt}")
        assert len(resumed["responses"]) == len(delivered), code
        submitted = call(session, "POST", f"{API}/{route}/attempts/{attempt}/submit")
        result = call(session, "GET", f"{API}/{route}/attempts/{attempt}/result")
        assert submitted["status"] == result["status"] == "GRADED", code
        assert len(result["questions"]) == len(delivered), (code, len(result["questions"]))
        bad = [q["questionNo"] for q in result["questions"] if not q["answered"] or not q["correct"]]
        lacking = [q["questionNo"] for q in result["questions"] if not plain(q.get("explanation"))]
        assert not bad, (code, "graded wrong", bad)
        assert not lacking, (code, "missing explanation", lacking)
        if skill == "READING":
            evidence_missing = [q["questionNo"] for q in result["questions"]
                                if not q.get("evidenceSpans")]
            assert not evidence_missing, (code, "missing evidence", evidence_missing)
        print("PASS", code, "sections", len(sections), "questions", len(delivered),
              "correct", result["correctCount"], "attempt", attempt, flush=True)


if __name__ == "__main__":
    main()
