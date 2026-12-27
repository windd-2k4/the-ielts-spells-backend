"""Set measured duration on Session Listening tests via the normal publish flow."""

import argparse
import json
import re
from pathlib import Path

from publish_session_1_2_tests import authorized_session


BASE = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
AUDIT = Path("data/session-1-2-audio-file-audit-20261220.json")


def request_ok(response):
    if response.status_code != 200:
        raise RuntimeError(f"HTTP {response.status_code}: {response.text[:500]}")
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    audit = json.loads(AUDIT.read_text(encoding="utf-8"))
    if len(audit) != 16 or len({row["title"] for row in audit}) != 16:
        raise RuntimeError("Expected sixteen unique audio audit rows")
    session = authorized_session("phong20040610a4@gmail.com")
    changes = []
    for row in audit:
        if row["checksumMatches"] is False or row["seconds"] < 240:
            raise RuntimeError(f"Audio audit did not pass: {row['title']}")
        tests = request_ok(session.get(BASE, params={"query": row["title"], "page": 0, "size": 100}, timeout=30))
        matching = [item for item in tests["content"] if item["title"] == row["title"] and item["status"] == "PUBLISHED"]
        if len(matching) != 1:
            raise RuntimeError(f"Expected one published test for {row['title']}")
        current = request_ok(session.get(f"{BASE}/{matching[0]['id']}", timeout=30))
        part = current["builderContent"]["parts"][0]
        if part.get("partNo") != row["partNo"]:
            raise RuntimeError(f"Part number changed: {row['title']}")
        old = part.get("audioDurationSeconds") or 0
        measured = row["seconds"]
        if old > 0 and abs(old - measured) > 1.0:
            raise RuntimeError(f"Stored duration differs from audio: {row['title']}")
        if old > 0:
            continue
        changes.append((row["title"], matching[0]["id"], current, measured))
    print("MISSING_DURATIONS", len(changes))
    for title, test_id, current, seconds in changes:
        print(title, seconds)
    if not args.apply:
        return
    for title, test_id, current, seconds in changes:
        url = f"{BASE}/{test_id}"
        latest = request_ok(session.get(url, timeout=30))
        if latest["draftRevision"] != current["draftRevision"]:
            raise RuntimeError(f"Concurrent edit: {title}")
        revision = request_ok(session.post(url + "/revisions", json={"draftRevision": current["draftRevision"]}, timeout=40))
        builder = revision["builderContent"]
        builder["parts"][0]["audioDurationSeconds"] = seconds
        payload = {
            "title": revision["title"], "description": revision["description"],
            "skill": revision["skill"], "testType": revision["testType"],
            "durationMinutes": revision["durationMinutes"], "version": revision["version"],
            "tags": revision["tags"], "builderContent": builder,
            "draftRevision": revision["draftRevision"], "collection": "INTENSIVE",
        }
        updated = request_ok(session.put(url, json=payload, timeout=60))
        validation = request_ok(session.get(url + "/validation", timeout=30))
        if not validation["publishable"]:
            raise RuntimeError(f"Validation blocked {title}: {validation['issues']}")
        published = request_ok(session.patch(url + "/status", json={"status": "PUBLISHED", "draftRevision": updated["draftRevision"]}, timeout=60))
        if published["status"] != "PUBLISHED" or abs(published["builderContent"]["parts"][0]["audioDurationSeconds"] - seconds) > 0.01:
            raise RuntimeError(f"Duration publication failed: {title}")
        print("PUBLISHED_DURATION", title, published["publishedVersion"]["versionLabel"], flush=True)


if __name__ == "__main__":
    main()
