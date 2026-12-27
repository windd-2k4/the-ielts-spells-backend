"""Realign guitar passage evidence spans after restoring a missing source word."""

import copy
import html
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000196"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
    endpoint = f"{API}/{test_id}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    passage = builder["passages"][0]
    plain = re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", passage["content"]))).strip()
    changed = []
    for group in passage["questionGroups"]:
        for question in group["questions"]:
            if question["number"] not in (12, 13):
                continue
            for span in [question.get("passageSpan"), *question.get("evidenceSpans", [])]:
                if not span or not span.get("quote"):
                    continue
                quote = span["quote"]
                assert plain.count(quote) == 1, (question["number"], quote)
                span["start"] = plain.index(quote)
                span["end"] = span["start"] + len(quote)
            changed.append(question["number"])
    assert changed == [12, 13]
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
    p = published["passages"][0]
    plain = re.sub(r"\s+", " ", html.unescape(re.sub(r"<[^>]+>", " ", p["content"]))).strip()
    for group in p["questionGroups"]:
        for question in group["questions"]:
            if question["number"] not in changed:
                continue
            for span in [question.get("passageSpan"), *question.get("evidenceSpans", [])]:
                if span and span.get("quote"):
                    assert plain[span["start"]:span["end"]] == span["quote"]
    print("PUBLISHED", CODE, "evidence offsets verified")


if __name__ == "__main__":
    main()
