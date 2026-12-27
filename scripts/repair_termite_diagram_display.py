"""Set the readable diagram viewport and source-number guide for R14_Termite Mounds.

The existing image is a 1872x673 screenshot of the entire source page. Its
actual diagram occupies the right-hand region. This change preserves image
pixels and answer data; the student renderer crops the viewport at display.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODE = "TST-000326"
IMAGE_ID = "0ed4ffc5-0287-5aaf-9634-5b2f2dd46e1c"
API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
CROP = {"x": 958, "y": 243, "width": 886, "height": 382,
        "sourceWidth": 1872, "sourceHeight": 673}


def checked(response):
    response.raise_for_status()
    return response.json()


def diagram_group(builder):
    groups = [group for passage in builder["passages"]
              for group in passage["questionGroups"]
              if group.get("typeFormat") == "DIAGRAM_LABELING"]
    assert len(groups) == 1
    group = groups[0]
    assert [question["number"] for question in group["questions"]] == [8, 9, 10, 11]
    assert group["illustration"]["assetId"] == IMAGE_ID
    return group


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
    group = diagram_group(builder)
    assert not group["illustration"].get("crop")
    group["illustration"]["crop"] = CROP
    group["illustration"]["sourceQuestionStart"] = 34
    if not args.apply:
        print("READY", CODE, "diagram viewport", CROP)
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
    illustration = diagram_group(published)["illustration"]
    assert illustration["crop"] == CROP
    assert illustration["sourceQuestionStart"] == 34
    print("PUBLISHED", CODE, "diagram viewport")


if __name__ == "__main__":
    main()
