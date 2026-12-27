"""Correct source-verified Vol.10 Listening Test 4 question 30 and republish.

REAL IELTS history 2974996, `Xem chi tiết`, shows C (do a drawing).
The existing explanation also names C and quotes copying a chameleon picture,
but the stored key and its final line incorrectly say B.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000153"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"


def checked(response):
    response.raise_for_status()
    return response.json()


def question_30(builder):
    questions = [question for part in builder["parts"]
                 for group in part["questionGroups"]
                 for question in group["questions"] if question["number"] == 30]
    assert len(questions) == 1
    return questions[0]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as database, database.cursor() as cursor:
        cursor.execute("SELECT id::text FROM tests WHERE code=%s AND status='PUBLISHED'", (CODE,))
        test_id = cursor.fetchone()[0]
    session = authorized_session("phong20040610a4@gmail.com")
    endpoint = f"{API}/{test_id}"
    detail = checked(session.get(endpoint, timeout=45))
    builder = copy.deepcopy(detail["builderContent"])
    question = question_30(builder)
    assert question["correctAnswers"] == ["B"], question["correctAnswers"]
    assert "30.    C – do a drawing" in question["explanation"]
    assert question["explanation"].rstrip().endswith("=>  Đáp án là B")
    question["correctAnswers"] = ["C"]
    question["explanation"] = question["explanation"].rstrip()[:-1] + "C"
    if not args.apply:
        print("READY", CODE, "Q30 B -> C")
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
    with connection() as database, database.cursor() as cursor:
        cursor.execute("""SELECT v.builder_content FROM tests t JOIN test_versions v
            ON v.id=t.current_published_version_id WHERE t.code=%s""", (CODE,))
        published = cursor.fetchone()[0]
    assert question_30(published)["correctAnswers"] == ["C"]
    assert question_30(published)["explanation"].rstrip().endswith("=>  Đáp án là C")
    print("PUBLISHED", CODE, "Q30 C")


if __name__ == "__main__":
    main()
