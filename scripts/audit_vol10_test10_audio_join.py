"""Compare both candidate Part 2 files with published Vol.10 Listening Test 10.

The source page names `p2-8.mp3`, while the imported draft once named
`p2-8-1-.mp3`. This audit checks their acoustic match with the full recording.
"""

from pathlib import Path

from audit_vol10_test4_audio_join import best_match, download, envelope
import audit_vol10_test4_audio_join as common
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


FILES = [
    ("part1", "b9928a60-442e-4d40-96ba-cb35405d6c2b"),
    ("part2_source", "30b1312d-b8e0-46e5-8966-734804b9d5e4"),
    ("part2_imported", "58a28999-2c83-47b8-86bb-d589568471ff"),
    ("part3", "016db489-f53a-4185-8b31-ca2ced8105ce"),
    ("part4", "e2c297b2-d945-4ba5-ac77-79a3040fe1a0"),
    ("full", "fbe96682-1e67-42bb-8419-cad63e5f26fb"),
]


def main():
    common.CACHE = Path("data/vol10-test10-audio-audit")
    common.CACHE.mkdir(parents=True, exist_ok=True)
    with connection() as database, database.cursor() as cursor:
        cursor.execute("SELECT id::text,checksum_sha256 FROM learning_resource_files WHERE id=ANY(%s::uuid[])",
                       ([file_id for _, file_id in FILES],))
        checksums = dict(cursor.fetchall())
    session = authorized_session("phong20040610a4@gmail.com")
    paths = {}
    for name, file_id in FILES:
        try:
            paths[name] = download(name, file_id, checksums[file_id], session)
        except Exception as error:
            if name != "part2_source":
                raise
            print("SOURCE_PART2_UNAVAILABLE", type(error).__name__)
    full, full_seconds = envelope(paths["full"])
    print("FULL_SECONDS", round(full_seconds, 2))
    for name, _ in FILES[:-1]:
        if name not in paths:
            continue
        part, seconds = envelope(paths[name])
        offset, correlation = best_match(full, part)
        print(name, "seconds", round(seconds, 2), "offset", round(offset, 2),
              "correlation", round(correlation, 4))


if __name__ == "__main__":
    main()
