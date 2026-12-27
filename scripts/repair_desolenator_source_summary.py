"""Restore the original six-gap Desolenator summary; dry-run by default."""

import argparse
import copy
import re

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000208"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
SUMMARY = """The energy required to operate the Desolenator comes from sunlight. The device can be used in different locations, as it has [[1]].
Water is fed into a pipe, and a [[2]] of water flows over a solar panel. The water then enters a boiler, where it turns into steam.
Any particles in the water are caught in a [[3]].
The purified water comes out through one tube, and all types of [[4]] come out through another.
A screen displays the [[5]] of the device, and transmits the information to the company so that they know when the Desolenator requires [[6]]."""


def checked(response):
    response.raise_for_status()
    return response.json()


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as db, db.cursor() as cursor:
        cursor.execute("select id::text from tests where code=%s and status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
    endpoint = f"{API}/{test_id}"
    session = authorized_session("phong20040610a4@gmail.com")
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    group = builder["passages"][0]["questionGroups"][1]
    assert group["typeFormat"] == "NOTE_COMPLETION"
    assert [q["number"] for q in group["questions"]] == list(range(8, 14))
    assert re.findall(r"\[\[(\d+)\]\]", SUMMARY) == [str(n) for n in range(1, 7)]
    assert "two 21 [[1]]" in group["gapFillTemplate"] or "[[8]]" in group["gapFillTemplate"]
    group["gapFillTemplate"] = SUMMARY
    group["instructions"] = "Complete the summary below. Choose ONE WORD ONLY from the passage for each answer."
    if not args.apply:
        print("READY", CODE, "six source gaps")
        return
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
    assert published["passages"][0]["questionGroups"][1]["gapFillTemplate"] == SUMMARY
    print("PUBLISHED", CODE, "summary verified")


if __name__ == "__main__":
    main()
