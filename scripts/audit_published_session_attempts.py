"""Exercise all published Session 1–2 tests through the real student API.

Uses an existing demo learner and submits the known correct answers. This creates
24 graded QA attempts in that demo learner's history; it never changes test data.
"""

import argparse
import html
import json
import re
from pathlib import Path

from complete_session_reading_details import TITLES as READING_TITLES
from import_source_listening_details import SOURCES as LISTENING_SOURCES
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


LISTENING_TITLES = set(LISTENING_SOURCES) | {
    "Rivermead School: facilities open to the public",
    "Presentation on Foot Injuries among Sports Players",
    "Vacuum cleaner",
}
ALL_TITLES = LISTENING_TITLES | READING_TITLES
API = "http://localhost:8081/api/v1/student"


def plain(text):
    return re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", text or ""))).strip()


def tests():
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute(
                """select title, primary_skill, current_published_version_id::text,
                          builder_content
                     from public.tests
                    where status = 'PUBLISHED' and title = any(%s)""",
                (list(ALL_TITLES),),
            )
            rows = cursor.fetchall()
    if len(rows) != 24 or {row[0] for row in rows} != ALL_TITLES:
        raise RuntimeError("Published Session set is incomplete")
    return sorted(rows, key=lambda row: row[0])


def request(session, method, url, **kwargs):
    response = session.request(method, url, timeout=45, **kwargs)
    if not response.ok:
        raise RuntimeError(f"{method} {url.rsplit('/', 1)[-1]}: HTTP {response.status_code}: {response.text[:350]}")
    return response.json()


def known_answers(builder):
    mapped = {}
    for part in builder.get("parts") or builder.get("passages"):
        for group in part["questionGroups"]:
            questions = group["questions"]
            multiple = group.get("typeFormat") == "MULTIPLE_ANSWERS"
            for position, question in enumerate(questions):
                answers = question["correctAnswers"]
                chosen = answers[position % len(answers)] if multiple else answers[0]
                mapped[int(question["number"])] = {"value": chosen}
    return mapped


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--learner-email", required=True)
    parser.add_argument("--title", help="Rerun a single published test")
    parser.add_argument("--api", default=API)
    parser.add_argument("--output")
    args = parser.parse_args()
    api = args.api.rstrip("/")
    rows = tests()
    session = authorized_session(args.learner_email)
    for skill in ("READING", "LISTENING"):
        catalog = request(session, "GET", f"{api}/practice-tests",
                          params={"skill": skill, "collection": "INTENSIVE", "page": 0, "size": 100})
        expected = {title for title, row_skill, _, _ in rows if row_skill == skill}
        visible = {item["title"] for item in catalog["content"]}
        missing = expected - visible
        if missing:
            raise RuntimeError(f"Missing from {skill} Intensive catalog: {sorted(missing)}")
        print(json.dumps({"catalog": skill, "visibleExpected": len(expected)}, ensure_ascii=True), flush=True)

    if args.title:
        rows = [row for row in rows if row[0] == args.title]
        if len(rows) != 1:
            raise RuntimeError("Expected exactly one matching published test")

    results = []
    for title, skill, version_id, builder in rows:
        route = "listening" if skill == "LISTENING" else "reading"
        answers = known_answers(builder)
        started = request(session, "POST", f"{api}/{route}/catalog/{version_id}/attempts")
        attempt_id = started["attemptId"]
        if started["status"] != "IN_PROGRESS" or len(started["sections"]) != 1:
            raise RuntimeError(f"{title}: invalid start payload")
        section = started["sections"][0]
        delivered = [q for group in section["questionGroups"] for q in group["questions"]]
        if len(delivered) != len(answers) or {q["number"] for q in delivered} != set(answers):
            raise RuntimeError(f"{title}: published questions differ from builder")
        if skill == "READING":
            if len(plain(section.get("contentHtml"))) < 1000:
                raise RuntimeError(f"{title}: published passage unavailable")
        elif not section.get("audioUrl"):
            raise RuntimeError(f"{title}: published audio unavailable")
        payload = {"responses": [{
            "questionKey": question["key"],
            "answer": answers[question["number"]],
            "clientRevision": 1,
        } for question in delivered]}
        saved = request(session, "PUT", f"{api}/{route}/attempts/{attempt_id}/responses", json=payload)
        if len(saved["responses"]) != len(delivered):
            raise RuntimeError(f"{title}: response save incomplete")
        resumed = request(session, "GET", f"{api}/{route}/attempts/{attempt_id}")
        if len(resumed["responses"]) != len(delivered):
            raise RuntimeError(f"{title}: responses not persisted")
        submitted = request(session, "POST", f"{api}/{route}/attempts/{attempt_id}/submit")
        result = request(session, "GET", f"{api}/{route}/attempts/{attempt_id}/result")
        if submitted["status"] != "GRADED" or result["status"] != "GRADED":
            raise RuntimeError(f"{title}: submission not graded")
        if len(result["questions"]) != len(delivered):
            raise RuntimeError(f"{title}: result question count mismatch")
        for question in result["questions"]:
            number = question["questionNo"]
            if not question["answered"] or not question["correct"]:
                raise RuntimeError(f"{title} Q{number}: known answer graded incorrectly")
            if not plain(question.get("explanation")):
                raise RuntimeError(f"{title} Q{number}: explanation missing from result")
            if skill == "READING":
                evidence = question.get("evidenceSpans") or []
                if not evidence:
                    raise RuntimeError(f"{title} Q{number}: evidence missing from result")
                for span in evidence:
                    if span.get("mode") == "DIRECT_QUOTE" and span.get("quote") not in plain(section["contentHtml"]):
                        raise RuntimeError(f"{title} Q{number}: quote not in delivered passage")
        row = {"title": title, "skill": skill, "attemptId": attempt_id,
               "questions": len(delivered), "correct": result["correctCount"],
               "maxScore": result["maxScore"], "autoScore": result["autoScore"]}
        results.append(row)
        print(json.dumps(row, ensure_ascii=True), flush=True)
    output = Path(args.output) if args.output else Path(
        "data/session-1-2-rivermead-revision-qa-20261218.json" if args.title
        else "data/session-1-2-published-attempt-qa-20261218.json")
    output.write_text(json.dumps(results, ensure_ascii=False, indent=2), encoding="utf-8")
    print("ATTEMPTS_OK", len(results), "QUESTIONS", sum(row["questions"] for row in results), flush=True)


if __name__ == "__main__":
    main()
