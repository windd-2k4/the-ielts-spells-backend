"""Exercise every published Intensive test through the real student API.

Uses the existing QA learner. Creates graded attempts but no report files.
"""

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
        raise RuntimeError(f"{method} {url}: HTTP {response.status_code}: {response.text[:300]}")
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--code", help="Limit to one test code for a spot check")
    parser.add_argument("--skill", choices=("READING", "LISTENING"))
    parser.add_argument("--min-code-number", type=int)
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select code,title,primary_skill,current_published_version_id::text,builder_content
                          from tests where catalog_collection='INTENSIVE' and status='PUBLISHED' order by code""")
        rows = cursor.fetchall()
    assert len(rows) == 162 and all(row[3] for row in rows)
    session = authorized_session(LEARNER)
    for skill in ("READING", "LISTENING"):
        count = 0
        page = 0
        while True:
            data = call(session, "GET", f"{API}/practice-tests", params={
                "skill": skill, "collection": "INTENSIVE", "page": page, "size": 48})
            count += len(data["content"])
            if data.get("last") or not data["content"]:
                break
            page += 1
        expected = sum(row[2] == skill for row in rows)
        assert count == expected == data["totalElements"], (skill, count, expected)
        print("CATALOG", skill, count, flush=True)
    if args.code:
        rows = [row for row in rows if row[0] == args.code]
        assert len(rows) == 1
    if args.skill:
        rows = [row for row in rows if row[2] == args.skill]
    if args.min_code_number:
        rows = [row for row in rows if int(row[0].split("-")[1]) >= args.min_code_number]
    checked = 0
    questions = 0
    for code, title, skill, version_id, builder in rows:
        route = skill.lower()
        answers = known_answers(builder)
        started = call(session, "POST", f"{API}/{route}/catalog/{version_id}/attempts",
                       params={"restart": "true"} if skill == "READING" else None)
        attempt = started["attemptId"]
        assert started["status"] == "IN_PROGRESS" and len(started["sections"]) == 1, code
        section = started["sections"][0]
        delivered = [q for g in section["questionGroups"] for q in g["questions"]]
        assert len(delivered) == len(answers) and {q["number"] for q in delivered} == set(answers), code
        if skill == "LISTENING":
            for group in section["questionGroups"]:
                quotes = group["answerConfig"].get("questionEvidenceQuotes") or {}
                assert all(str(q["number"]) in quotes and quotes[str(q["number"])].strip()
                           for q in group["questions"]), f"{code}: evidence missing from learner view"
        if skill == "READING":
            assert len(plain(section.get("contentHtml"))) >= 1000, code
        else:
            assert section.get("audioUrl"), code
        payload = {"responses": [{"questionKey": q["key"], "answer": answers[q["number"]],
                                  "clientRevision": 1} for q in delivered]}
        saved = call(session, "PUT", f"{API}/{route}/attempts/{attempt}/responses", json=payload)
        assert len(saved["responses"]) == len(delivered), code
        resumed = call(session, "GET", f"{API}/{route}/attempts/{attempt}")
        assert len(resumed["responses"]) == len(delivered), code
        submitted = call(session, "POST", f"{API}/{route}/attempts/{attempt}/submit")
        result = call(session, "GET", f"{API}/{route}/attempts/{attempt}/result")
        assert submitted["status"] == result["status"] == "GRADED", code
        assert len(result["questions"]) == len(delivered), code
        bad = [q["questionNo"] for q in result["questions"] if not q["answered"] or not q["correct"]]
        if bad:
            raise RuntimeError(f"{code}: known answers marked wrong {bad}")
        lacking = [q["questionNo"] for q in result["questions"] if not plain(q.get("explanation"))]
        if lacking:
            raise RuntimeError(f"{code}: missing explanations {lacking}")
        checked += 1
        questions += len(delivered)
        if checked % 10 == 0 or checked == len(rows):
            print("GRADED", checked, "/", len(rows), "QUESTIONS", questions, code, flush=True)
    print("PASS", checked, questions, flush=True)


if __name__ == "__main__":
    main()
