"""Copy repaired published Reading evidence offsets back to editable builder data.

Read-only by default. --apply creates and publishes corrected versions.
"""

import argparse
import copy
from html.parser import HTMLParser

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"


def checked(response):
    response.raise_for_status()
    return response.json()


class TextOnly(HTMLParser):
    def __init__(self):
        super().__init__(convert_charrefs=True)
        self.parts = []

    def handle_data(self, data):
        self.parts.append(data)


def visible_text(markup):
    parser = TextOnly()
    parser.feed(markup)
    return "".join(parser.parts)


def current_rows():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.code,t.id::text,t.current_published_version_id::text,v.builder_content,
            q.question_key,e.evidence_order,e.start_offset,e.end_offset,e.quote,e.evidence_mode
            from tests t join test_versions v on v.id=t.current_published_version_id
            join test_version_question_evidence e on e.test_version_id=v.id
            join test_version_questions q on q.id=e.question_id
            where t.status='PUBLISHED' and t.primary_skill='READING'
            order by t.code,q.question_key,e.evidence_order""")
        return cursor.fetchall()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    by_code = {}
    for code, test_id, version_id, builder, question_key, order, start, end, quote, mode in current_rows():
        item = by_code.setdefault(code, {
            "id": test_id, "version": version_id, "builder": builder, "evidence": {},
        })
        item["evidence"][(question_key, order)] = (start, end, quote, mode)
    session = authorized_session("phong20040610a4@gmail.com") if args.apply else None
    changed_tests = 0
    changed_spans = 0
    quote_mismatches = []
    for code, item in by_code.items():
        builder = copy.deepcopy(item["builder"])
        changed = 0
        for passage in builder.get("passages", []):
            for group in passage.get("questionGroups", []):
                for question in group.get("questions", []):
                    for order, span in enumerate(question.get("evidenceSpans", [])):
                        row = item["evidence"].get((question["id"], order))
                        if row is None or row[3] == "NO_DIRECT_EVIDENCE" or not span.get("quote"):
                            continue
                        start, end, quote, _ = row
                        if span["quote"] != quote:
                            quote_mismatches.append((code, question["number"], order))
                            continue
                        if (span.get("start"), span.get("end")) != (start, end):
                            span["start"], span["end"] = start, end
                            changed += 1
                    legacy = question.get("passageSpan")
                    if legacy and legacy.get("quote"):
                        first = item["evidence"].get((question["id"], 0))
                        if first and legacy["quote"] == first[2] and first[3] != "NO_DIRECT_EVIDENCE":
                            if (legacy.get("start"), legacy.get("end")) != first[:2]:
                                legacy["start"], legacy["end"] = first[:2]
                                changed += 1
        if not changed:
            continue
        changed_tests += 1
        changed_spans += changed
        print("READY", code, changed, flush=True)
        if not args.apply:
            continue
        endpoint = f"{API}/{item['id']}"
        detail = checked(session.get(endpoint, timeout=45))
        if detail["builderContent"] != item["builder"]:
            draft = detail["builderContent"]
            same_except_html = (
                set(draft) == set(item["builder"])
                and len(draft.get("passages", [])) == len(builder.get("passages", []))
                and all(
                    visible_text(a["content"]) == visible_text(b["content"])
                    and a["questionGroups"] == b["questionGroups"]
                    for a, b in zip(draft.get("passages", []), item["builder"].get("passages", []))
                )
            )
            if not same_except_html:
                print("SKIP_UNPUBLISHED_DRAFT", code, flush=True)
                continue
            for draft_passage, updated_passage in zip(draft["passages"], builder["passages"]):
                updated_passage["content"] = draft_passage["content"]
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
            raise RuntimeError((code, validation["issues"]))
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        print("PUBLISHED", code, flush=True)
    print("TOTAL", changed_tests, changed_spans, "quote_mismatches", quote_mismatches)


if __name__ == "__main__":
    main()
