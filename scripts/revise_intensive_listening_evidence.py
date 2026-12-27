"""Publish corrected Listening v2 snapshots with visible evidence and clean directions.

Uses the versioned revision API, preserving v1 and all pinned student attempts.
"""

import argparse
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
RANGE = re.compile(r"(?i)questions?\s*(\d+)\s*[-\u2013\u2014\ufffdto ]+\s*(\d+)")


def transform(builder):
    directions = 0
    limits = 0
    evidence = 0
    for group in builder["parts"][0]["questionGroups"]:
        quote_map = group.get("questionEvidenceQuotes") or {}
        if not quote_map:
            quote_map = {str(q["number"]): q["evidenceQuote"].strip()
                         for q in group["questions"] if q.get("evidenceQuote", "").strip()}
            assert len(quote_map) == len(group["questions"])
            group["questionEvidenceQuotes"] = quote_map
            evidence += len(quote_map)
        else:
            assert all(str(q["number"]) in quote_map for q in group["questions"])
        instruction = group.get("instructions") or ""
        match = RANGE.search(instruction)
        start, end = group.get("startQuestionNo"), group.get("endQuestionNo")
        if match and (int(match[1]), int(match[2])) != (start, end):
            group["instructions"] = instruction[:match.start()] + f"questions {start}\u2013{end}" + instruction[match.end():]
            directions += 1
        if group.get("typeFormat") == "DIAGRAM_LABELING" and group.get("sharedOptions") and group.get("wordLimitRule"):
            group["wordLimitRule"] = ""
            limits += 1
    return evidence, directions, limits


def get(session, path):
    response = session.get(path, timeout=45)
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--code")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text,code from tests where catalog_collection='INTENSIVE'
                          and primary_skill='LISTENING' and status<>'ARCHIVED'
                          and cast(substring(code from 'TST-([0-9]+)') as int)>=202 order by code""")
        rows = cursor.fetchall()
    assert len(rows) == 76
    if args.code:
        rows = [row for row in rows if row[1] == args.code]
        assert len(rows) == 1
    session = authorized_session("phong20040610a4@gmail.com")
    revised = 0
    for test_id, code in rows:
        url = f"{API}/{test_id}"
        detail = get(session, url)
        assert detail["code"] == code and detail["collection"] == "INTENSIVE"
        if detail["status"] == "PUBLISHED" and detail["publishedVersion"]["versionNumber"] >= 2:
            print("ALREADY_V2", code, flush=True)
            continue
        if detail["status"] == "PUBLISHED":
            response = session.post(url + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45)
            response.raise_for_status()
            detail = response.json()
        assert detail["status"] == "DRAFT" and detail["publishedVersion"]["versionNumber"] == 1, code
        evidence, directions, limits = transform(detail["builderContent"])
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = detail["builderContent"]
        response = session.put(url, json=payload, timeout=60)
        response.raise_for_status()
        saved = response.json()
        validation = get(session, url + "/validation")
        if not validation["publishable"]:
            raise RuntimeError(f"Validation blocked {code}: {validation['issues']}")
        response = session.patch(url + "/status", json={"status": "PUBLISHED", "draftRevision": saved["draftRevision"]}, timeout=60)
        response.raise_for_status()
        published = response.json()
        assert published["publishedVersion"]["versionNumber"] == 2, code
        revised += 1
        print("REVISED", code, "evidence", evidence, "directions", directions, "limits", limits, flush=True)
    print("COMPLETE", revised, "/", len(rows), flush=True)


if __name__ == "__main__":
    main()
