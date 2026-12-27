"""Make Reading evidence quotations match their highlighted passage text.

Previous published versions are retained through the admin revision flow.
"""

import argparse
import html
import re

from fix_intensive_source_gap_templates import API, checked_response
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


def norm(value):
    return re.sub(
        r"[^a-z0-9]+", " ", html.unescape(re.sub(r"<[^>]*>", " ", str(value or ""))).lower()
    ).strip()


def changes(builder):
    section = builder["passages"][0]
    body = norm(section["content"])
    changed = []
    for group in section["questionGroups"]:
        for question in group["questions"]:
            quote = norm(question.get("evidenceQuote"))
            if not quote or len(quote.split()) < 4 or quote in body:
                continue
            spans = question.get("evidenceSpans") or []
            assert len(spans) == 1, question["number"]
            exact = spans[0]["quote"]
            assert norm(exact) in body, question["number"]
            question["evidenceQuote"] = exact
            changed.append(question["number"])
    return changed


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text,code,builder_content from tests
                          where catalog_collection='INTENSIVE' and status='PUBLISHED'
                          and primary_skill='READING' order by code""")
        rows = cursor.fetchall()
    targets = [(test_id, code) for test_id, code, builder in rows if changes(builder)]
    print("TARGETS", len(targets), flush=True)
    if not args.apply:
        for _, code in targets:
            print("READY", code, flush=True)
        return
    session = authorized_session("phong20040610a4@gmail.com")
    for test_id, code in targets:
        endpoint = f"{API}/{test_id}"
        detail = checked_response(session.get(endpoint, timeout=45))
        assert detail["code"] == code and detail["status"] == "PUBLISHED"
        assert changes(detail["builderContent"])
        # Obtain a fresh draft based on the current published version.
        checked_response(session.post(endpoint + "/revisions",
                                      json={"draftRevision": detail["draftRevision"]}, timeout=45))
        detail = checked_response(session.get(endpoint, timeout=45))
        numbers = changes(detail["builderContent"])
        assert numbers, code
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes", "version",
                    "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        detail = checked_response(session.put(endpoint, json=payload, timeout=60))
        validation = checked_response(session.get(endpoint + "/validation", timeout=45))
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: validation failed {validation['issues']}")
        checked_response(session.patch(endpoint + "/status",
                                       json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                                       timeout=60))
        print("PUBLISHED", code, len(numbers), flush=True)


if __name__ == "__main__":
    main()
