"""Publish focused display views for oversized screenshots in five existing tests.

Only illustration viewport metadata changes; questions, answers and media stay intact.
The two continuation files already exist in the learning library.
"""

import argparse
import copy

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


API = "https://api.theieltsspells.io.vn/api/v1/admin/test-bank"
SIZE = {"sourceWidth": 1872, "sourceHeight": 473}
TALL = {"sourceWidth": 1872, "sourceHeight": 673}


def crop(x, y, width, height, source):
    value = {"x": x, "y": y, "width": width, "height": height, **source}
    assert x >= 0 and y >= 0 and x + width <= source["sourceWidth"]
    assert y + height <= source["sourceHeight"]
    return value


REPAIRS = {
    "TST-000247": {
        "format": "MATCHING_FEATURES", "asset": "a113e70a-f7ad-5333-9575-a204df3a5e2b",
        "questions": (7, 10), "crop": crop(0, 62, 652, 427, {"sourceWidth": 1000, "sourceHeight": 495}),
    },
    "TST-000296": {
        "format": "DIAGRAM_LABELING", "asset": "1df16402-b3f3-503d-8d2b-db587e0191ec",
        "questions": (1, 6), "crop": crop(195, 106, 540, 314, SIZE),
        "additionalViews": [{"fileUrl": "/admin/library/files/284d0ee7-d7d2-59d0-beab-80b1cef0b91a/content",
                             "crop": crop(195, 205, 540, 200, SIZE)}],
    },
    "TST-000298": {
        "format": "MATCHING_FEATURES", "asset": "0ab58e69-9155-51c7-bd23-b2a241414091",
        "questions": (6, 10), "crop": crop(33, 0, 830, 455, SIZE),
    },
    "TST-000306": {
        "format": "MATCHING_FEATURES", "asset": "8814953d-be3c-51e9-af6c-e79b605b78e9",
        "questions": (5, 10), "crop": crop(99, 110, 739, 455, {"sourceWidth": 1872, "sourceHeight": 585}),
    },
    "TST-000316": {
        "format": "DIAGRAM_LABELING", "asset": "c04e1e27-ac6d-5184-9cb0-7bd293fc3105",
        "questions": (1, 3), "crop": crop(974, 225, 816, 200, TALL),
        "additionalViews": [{"fileUrl": "/admin/library/files/cdadd2c0-2c16-5c27-9641-94a1ceaf2e44/content",
                             "crop": crop(974, 225, 816, 325, TALL)}],
        "sourceQuestionStart": 14,
    },
}


def checked(response):
    response.raise_for_status()
    return response.json()


def target_group(builder, spec):
    units = builder.get("passages", builder.get("parts", []))
    groups = [group for unit in units for group in unit["questionGroups"]
              if group.get("typeFormat") == spec["format"]
              and [question["number"] for question in group["questions"]]
              == list(range(spec["questions"][0], spec["questions"][1] + 1))]
    assert len(groups) == 1, (spec, len(groups))
    group = groups[0]
    assert group["illustration"]["assetId"] == spec["asset"]
    return group


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--apply", action="store_true")
    args = parser.parse_args()
    with connection() as database, database.cursor() as cursor:
        cursor.execute("SELECT code, id::text FROM tests WHERE code=ANY(%s) AND status='PUBLISHED'", (list(REPAIRS),))
        ids = dict(cursor.fetchall())
        assert set(ids) == set(REPAIRS), set(REPAIRS) - set(ids)
        for spec in REPAIRS.values():
            for view in spec.get("additionalViews", []):
                file_id = view["fileUrl"].split("/")[-2]
                cursor.execute("SELECT 1 FROM learning_resource_files WHERE id::text=%s", (file_id,))
                assert cursor.fetchone(), file_id

    session = authorized_session("phong20040610a4@gmail.com")
    for code, spec in REPAIRS.items():
        endpoint = f"{API}/{ids[code]}"
        detail = checked(session.get(endpoint, timeout=45))
        builder = copy.deepcopy(detail["builderContent"])
        group = target_group(builder, spec)
        illustration = group["illustration"]
        expected = {key: value for key, value in spec.items() if key in ("crop", "additionalViews", "sourceQuestionStart")}
        for key, value in expected.items():
            illustration[key] = value
        print("READY", code, spec["format"], spec["questions"], flush=True)
        if not args.apply:
            continue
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
            raise RuntimeError(f"{code}: {validation['issues']}")
        checked(session.patch(endpoint + "/status", json={
            "status": "PUBLISHED", "draftRevision": detail["draftRevision"],
        }, timeout=60))
        with connection() as database, database.cursor() as cursor:
            cursor.execute("""SELECT v.builder_content FROM tests t JOIN test_versions v
                ON v.id=t.current_published_version_id WHERE t.code=%s""", (code,))
            published = cursor.fetchone()[0]
        actual = target_group(published, spec)["illustration"]
        assert all(actual.get(key) == value for key, value in expected.items()), code
        print("PUBLISHED", code, flush=True)


if __name__ == "__main__":
    main()
