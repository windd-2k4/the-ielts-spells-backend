"""Move leaked gap answers into their question slots in published Intensive tests.

Only touches the allowlisted tests below. Every edit creates and publishes a new
version through the admin API, leaving earlier published versions intact.
"""

import argparse
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
ADMIN = "phong20040610a4@gmail.com"
CODES = (
    "TST-000213", "TST-000226", "TST-000260", "TST-000266",
    "TST-000281", "TST-000292", "TST-000295", "TST-000300",
    "TST-000301", "TST-000318", "TST-000323", "TST-000324",
)
GAP_TYPES = {
    "FILL_IN_BLANK", "SHORT_ANSWER", "SENTENCE_COMPLETION",
    "SUMMARY_COMPLETION", "NOTE_COMPLETION", "TABLE_COMPLETION",
    "FLOW_CHART_COMPLETION",
}


def replace_answer(text, answer, replacement):
    matches = list(re.finditer(r"(?i)\b" + re.escape(answer) + r"\b", text))
    if not matches:
        return text, False
    match = matches[-1]
    return text[:match.start()] + replacement + text[match.end():], True


def repair_group(group):
    if group.get("typeFormat") not in GAP_TYPES:
        return []
    template = group.get("gapFillTemplate") or ""
    changed = []
    # Process from right to left so slot positions remain stable.
    for index in range(len(group["questions"]), 0, -1):
        q = group["questions"][index - 1]
        answers = q.get("correctAnswers") or []
        if len(answers) != 1:
            continue
        answer = str(answers[0]).strip()
        if len(answer) < 3 or not re.fullmatch(r"[A-Za-z0-9 -]+", answer):
            continue
        slot = f"[[{index}]]"
        slot_pos = template.find(slot)
        if slot_pos < 0:
            continue
        prior_slot = list(re.finditer(r"\[\[\d+\]\]", template[:slot_pos]))
        segment_start = prior_slot[-1].end() if prior_slot else 0
        segment = template[segment_start:slot_pos]
        # The answer must be in the text intended for this slot, not earlier context.
        repaired_segment, moved = replace_answer(segment, answer, slot)
        if moved:
            template = template[:segment_start] + repaired_segment + template[slot_pos + len(slot):]
            changed.append(q["number"])
        prompt, hidden = replace_answer(q.get("prompt") or "", answer, "_____")
        if hidden:
            q["prompt"] = prompt
            if q["number"] not in changed:
                changed.append(q["number"])
    group["gapFillTemplate"] = template
    return sorted(changed)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    parser.add_argument("--code", choices=CODES)
    args = parser.parse_args()
    codes = [args.code] if args.code else list(CODES)
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select id::text,code from tests where code=any(%s)
                          and catalog_collection='INTENSIVE' and status='PUBLISHED'""", (codes,))
        rows = {code: test_id for test_id, code in cursor.fetchall()}
    assert set(rows) == set(codes), set(codes) - set(rows)
    session = authorized_session(ADMIN)
    for code in codes:
        endpoint = f"{API}/{rows[code]}"
        response = session.get(endpoint, timeout=45)
        response.raise_for_status()
        detail = response.json()
        assert detail["status"] == "PUBLISHED" and detail["code"] == code
        builder = detail["builderContent"]
        sections = builder.get("parts") or builder.get("passages")
        changes = []
        for group in sections[0]["questionGroups"]:
            changes.extend(repair_group(group))
        print(code, "changed", sorted(set(changes)), flush=True)
        if not changes or not args.apply:
            continue
        response = session.post(endpoint + "/revisions",
                                json={"draftRevision": detail["draftRevision"]}, timeout=45)
        response.raise_for_status()
        detail = session.get(endpoint, timeout=45).json()
        assert detail["status"] == "DRAFT"
        payload = {key: detail.get(key) for key in
                   ("title", "description", "skill", "testType", "durationMinutes",
                    "version", "tags", "draftRevision", "collection")}
        payload["builderContent"] = builder
        response = session.put(endpoint, json=payload, timeout=60)
        response.raise_for_status()
        detail = response.json()
        validation_response = session.get(endpoint + "/validation", timeout=45)
        validation_response.raise_for_status()
        validation = validation_response.json()
        if not validation["publishable"]:
            raise RuntimeError(f"{code}: {validation['issues']}")
        response = session.patch(endpoint + "/status",
                                 json={"status": "PUBLISHED", "draftRevision": detail["draftRevision"]},
                                 timeout=60)
        response.raise_for_status()
        print("PUBLISHED", code, flush=True)


if __name__ == "__main__":
    main()
