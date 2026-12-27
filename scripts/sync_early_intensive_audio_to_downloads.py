"""Save the sixteen early-session web audio files absent from AudioLR locally."""

import hashlib
import re
import shutil
import tempfile
from pathlib import Path

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


CODES = ["TST-000167", *[f"TST-{n:06d}" for n in range(170, 185)]]
FOLDER = Path(r"C:\Users\msi gaming\Downloads\AudioLR").resolve()


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


with connection() as db, db.cursor() as cursor:
    cursor.execute("""select t.code,t.title,f.id::text,f.size_bytes,f.checksum_sha256
                      from tests t join learning_resource_files f on
                      f.id::text=substring(t.builder_content#>>'{parts,0,audioUrl}'
                                           from '/files/([0-9a-f-]{36})/content')
                      where t.code=any(%s) and t.status='PUBLISHED' order by t.code""",
                   (CODES,))
    rows = cursor.fetchall()
assert len(rows) == 16
session = authorized_session("phong20040610a4@gmail.com")
for code, title, file_id, expected_size, checksum in rows:
    number = int(code.split("-")[1])
    session_number = 2 if 171 <= number <= 177 else 1
    safe_title = re.sub(r'[<>:"/\\|?*]', "_", title).rstrip(" .")
    target = FOLDER / f"L{session_number}_{safe_title}.mp3"
    assert target.resolve().parent == FOLDER
    if target.exists():
        assert target.stat().st_size == expected_size
        assert not checksum or digest(target) == checksum
        print("EXISTING", target.name, flush=True)
        continue
    temporary = None
    try:
        with tempfile.NamedTemporaryFile(prefix="early-ielts-audio-", suffix=".mp3",
                                         delete=False) as stream:
            temporary = Path(stream.name)
            response = session.get(
                f"https://api.theieltsspells.io.vn/api/v1/admin/library/files/{file_id}/content",
                stream=True, timeout=90)
            response.raise_for_status()
            for chunk in response.iter_content(1024 * 1024):
                stream.write(chunk)
        assert temporary.stat().st_size == expected_size, code
        if checksum:
            assert digest(temporary) == checksum, code
        with temporary.open("rb") as input_stream, target.open("xb") as output_stream:
            shutil.copyfileobj(input_stream, output_stream)
        assert target.stat().st_size == expected_size and digest(target) == digest(temporary), code
        print("SAVED", target.name, flush=True)
    finally:
        if temporary:
            temporary.unlink(missing_ok=True)
