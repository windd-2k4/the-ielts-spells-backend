"""Publish the curated Foundation Reading draft with corrected evidence offsets."""

import argparse
import copy
import json
from pathlib import Path

from publish_session_1_2_tests import authorized_session
from sync_reading_builder_evidence_offsets import visible_text


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
TEST_ID = "8d72896d-cc34-413f-80ed-ce7813fbd64f"
BACKUP = Path(__file__).resolve().parents[1] / "data" / "foundation-reading-curated-draft-backup.json"


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    session = authorized_session("phong20040610a4@gmail.com")
    url = f"{API}/{TEST_ID}"
    detail = checked(session.get(url, timeout=45))
    assert detail["code"] == "TST-000161", detail.get("code")
    assert detail["status"] == "PUBLISHED", detail["status"]
    original = detail["builderContent"]
    fixed = copy.deepcopy(original)
    changed = 0
    spans = 0
    for passage in fixed["passages"]:
        text = visible_text(passage["content"])
        for group in passage["questionGroups"]:
            for question in group["questions"]:
                for span in question.get("evidenceSpans", []):
                    quote = span.get("quote")
                    if not quote:
                        continue
                    assert text.count(quote) == 1, (question["number"], quote[:60])
                    start = text.find(quote)
                    end = start + len(quote)
                    spans += 1
                    if (span.get("start"), span.get("end")) != (start, end):
                        span["start"], span["end"] = start, end
                        changed += 1
                legacy = question.get("passageSpan")
                if legacy and legacy.get("quote"):
                    quote = legacy["quote"]
                    assert text.count(quote) == 1, (question["number"], quote[:60])
                    start = text.find(quote)
                    end = start + len(quote)
                    if (legacy.get("start"), legacy.get("end")) != (start, end):
                        legacy["start"], legacy["end"] = start, end
                        changed += 1
    print("QUESTION_SPANS", spans, "FIELDS_CHANGED", changed, flush=True)
    if not args.apply:
        return
    BACKUP.parent.mkdir(parents=True, exist_ok=True)
    if BACKUP.exists():
        assert json.loads(BACKUP.read_text(encoding="utf-8")) == original, "Backup differs"
    else:
        BACKUP.write_text(json.dumps(original, ensure_ascii=False, indent=2), encoding="utf-8")
    checked(session.post(url + "/revisions", json={"draftRevision": detail["draftRevision"]}, timeout=45))
    detail = checked(session.get(url, timeout=45))
    payload = {key: detail.get(key) for key in (
        "title", "description", "skill", "testType", "durationMinutes",
        "version", "tags", "draftRevision", "collection",
    )}
    payload["builderContent"] = fixed
    detail = checked(session.put(url, json=payload, timeout=60))
    validation = checked(session.get(url + "/validation", timeout=45))
    assert validation["publishable"], validation["issues"]
    detail = checked(session.patch(url + "/status", json={
        "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
    }, timeout=60))
    print("PUBLISHED", detail["code"], detail["version"], flush=True)


if __name__ == "__main__":
    main()
