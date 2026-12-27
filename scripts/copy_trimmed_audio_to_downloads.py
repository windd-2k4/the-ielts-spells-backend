"""Copy verified short Section 4 files to the user's AudioLR folder, without overwrite."""

import hashlib
import re
import shutil
from pathlib import Path

from prepare_trimmed_intensive_audio import TRANSFER_START
from repair_five_listening_drafts import connection


SOURCE = Path(__file__).resolve().parents[1] / "data" / "intensive-trimmed-audio"
DESTINATION = Path(r"C:\Users\msi gaming\Downloads\AudioLR").resolve()


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


with connection() as db, db.cursor() as cursor:
    cursor.execute("select code,title from tests where code=any(%s) order by code",
                   (list(TRANSFER_START),))
    rows = cursor.fetchall()
assert len(rows) == len(TRANSFER_START)
for code, title in rows:
    source = SOURCE / f"{code}-section-only.mp3"
    assert source.is_file(), source
    safe_title = re.sub(r'[<>:"/\\|?*]', "_", title).rstrip(" .")
    target = DESTINATION / f"{safe_title}_section only.mp3"
    assert target.resolve().parent == DESTINATION
    if target.exists():
        assert digest(source) == digest(target), target
        print("EXISTING", target.name)
        continue
    with source.open("rb") as input_stream, target.open("xb") as output_stream:
        shutil.copyfileobj(input_stream, output_stream)
    assert digest(source) == digest(target)
    print("COPIED", target.name)
