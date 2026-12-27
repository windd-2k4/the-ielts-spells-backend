"""Validate, then publish exactly the 24 Session 1–2 tests via the admin API.

Default mode is read only. --publish performs the status transitions. It uses a
short lived session for the existing admin account; credentials are never logged.
"""

import argparse
import json
from pathlib import Path

import requests

from complete_session_reading_details import TITLES as READING_TITLES
from import_source_listening_details import SOURCES as LISTENING_SOURCES
from repair_five_listening_drafts import connection


LISTENING_TITLES = set(LISTENING_SOURCES) | {
    "Rivermead School: facilities open to the public",
    "Presentation on Foot Injuries among Sports Players",
    "Vacuum cleaner",
}
ALL_TITLES = LISTENING_TITLES | READING_TITLES
BASE = "http://localhost:8081/api/v1/admin/test-bank"


def environment():
    values = {}
    for line in Path(".env").read_text(encoding="utf-8").splitlines():
        if "=" in line and not line.lstrip().startswith("#"):
            key, value = line.split("=", 1)
            values[key.strip()] = value.strip().strip('"')
    return values


def authorized_session(email):
    env = environment()
    auth_base = env["SUPABASE_URL"].rstrip("/") + "/auth/v1"
    admin_headers = {
        "apikey": env["SUPABASE_SERVICE_ROLE_KEY"],
        "Authorization": "Bearer " + env["SUPABASE_SERVICE_ROLE_KEY"],
    }
    generated = requests.post(
        auth_base + "/admin/generate_link", headers=admin_headers,
        json={"type": "magiclink", "email": email}, timeout=30,
    )
    generated.raise_for_status()
    verified = requests.post(
        auth_base + "/verify",
        headers={"apikey": env["SUPABASE_SERVICE_ROLE_KEY"]},
        json={"type": "magiclink", "token_hash": generated.json()["hashed_token"]},
        timeout=30,
    )
    verified.raise_for_status()
    session = requests.Session()
    session.headers.update({"Authorization": "Bearer " + verified.json()["access_token"]})
    return session


def current_tests():
    with connection() as db:
        with db.cursor() as cursor:
            cursor.execute(
                """select id::text, title, status, draft_revision, catalog_collection,
                          current_published_version_id::text
                     from public.tests where status <> 'ARCHIVED' and title = any(%s)""",
                (list(ALL_TITLES),),
            )
            rows = cursor.fetchall()
    if len(rows) != 24 or {row[1] for row in rows} != ALL_TITLES:
        raise RuntimeError("Expected exactly 24 unique active Session tests")
    if any(row[4] != "INTENSIVE" for row in rows):
        raise RuntimeError("Not every Session test is in the Intensive collection")
    return sorted(rows, key=lambda row: row[1])


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--admin-email", required=True)
    parser.add_argument("--publish", action="store_true")
    args = parser.parse_args()
    rows = current_tests()
    if any(row[2] != ("PUBLISHED" if row[1] == "Vacuum cleaner" else "DRAFT") for row in rows):
        raise RuntimeError("Unexpected status before publication")
    session = authorized_session(args.admin_email)
    validations = []
    for test_id, title, status, revision, collection, version_id in rows:
        response = session.get(f"{BASE}/{test_id}/validation", timeout=40)
        response.raise_for_status()
        body = response.json()
        validations.append((test_id, title, status, revision, body))
        print(json.dumps({"title": title, "status": status,
                          "publishable": body["publishable"],
                          "issues": body["issues"]}, ensure_ascii=True), flush=True)
    blocked = [title for _, title, _, _, body in validations if not body["publishable"]]
    if blocked:
        raise RuntimeError("Validation blocked: " + ", ".join(blocked))
    if not args.publish:
        print("VALIDATION_OK 24/24; no status changed", flush=True)
        return
    for test_id, title, status, revision, body in validations:
        if status == "PUBLISHED":
            continue
        response = session.patch(
            f"{BASE}/{test_id}/status",
            json={"status": "PUBLISHED", "draftRevision": revision}, timeout=60,
        )
        if response.status_code != 200:
            print(json.dumps({"title": title, "httpStatus": response.status_code,
                              "message": response.text[:400]}, ensure_ascii=True), flush=True)
            raise RuntimeError("Publish failed: " + title)
        result = response.json()
        if result.get("status") != "PUBLISHED" or not result.get("publishedVersion"):
            raise RuntimeError("Publish response incomplete: " + title)
        print(json.dumps({"published": title, "id": test_id,
                          "version": result["publishedVersion"].get("versionNumber")},
                         ensure_ascii=True), flush=True)
    final = current_tests()
    if any(row[2] != "PUBLISHED" or row[5] is None for row in final):
        raise RuntimeError("At least one test lacks a published version")
    print("PUBLISHED_OK 24/24", flush=True)


if __name__ == "__main__":
    main()
