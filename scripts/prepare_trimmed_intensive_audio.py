"""Create new Section 4 audio files that end before ten-minute answer transfer.

Source and published assets are never overwritten. Originals are checksum verified.
"""

import hashlib
import subprocess
import tempfile
from pathlib import Path

import av
import imageio_ffmpeg

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


FOLDER = Path(r"C:\Users\msi gaming\Downloads\AudioLR")
OUTPUT = Path(__file__).resolve().parents[1] / "data" / "intensive-trimmed-audio"
TRANSFER_START = {
    "TST-000258": 495,
    "TST-000260": 300,
    "TST-000261": 396,
    "TST-000262": 347,
    "TST-000263": 321,
    "TST-000264": 403,
    "TST-000265": 423,
    "TST-000266": 374,
    "TST-000287": 449,
    "TST-000288": 431,
    "TST-000291": 378,
    "TST-000295": 380,
}


def digest(path):
    value = hashlib.sha256()
    with path.open("rb") as stream:
        for chunk in iter(lambda: stream.read(1024 * 1024), b""):
            value.update(chunk)
    return value.hexdigest()


def main():
    with connection() as db, db.cursor() as cursor:
        cursor.execute("""select t.code,t.builder_content#>>'{parts,0,audioFilename}',
                              f.id::text,f.size_bytes,f.checksum_sha256
                          from tests t join learning_resource_files f on
                          f.id::text=substring(t.builder_content#>>'{parts,0,audioUrl}'
                                               from '/files/([0-9a-f-]{36})/content')
                          where t.code=any(%s) and t.status='PUBLISHED' order by t.code""",
                       (list(TRANSFER_START),))
        rows = cursor.fetchall()
    assert len(rows) == len(TRANSFER_START)
    OUTPUT.mkdir(exist_ok=True)
    session = None
    for code, name, file_id, size, checksum in rows:
        output = OUTPUT / f"{code}-section-only.mp3"
        if output.exists():
            with av.open(str(output)) as media:
                seconds = media.duration / 1_000_000
            assert 250 < seconds < 600 and abs(seconds - TRANSFER_START[code]) < 3, (code, seconds)
            print("EXISTING", code, round(seconds), output.stat().st_size, flush=True)
            continue
        source = FOLDER / name
        temporary = None
        try:
            if not source.is_file() or source.stat().st_size != size or not checksum or digest(source) != checksum:
                if session is None:
                    session = authorized_session("phong20040610a4@gmail.com")
                with tempfile.NamedTemporaryFile(prefix="intensive-source-", suffix=".mp3",
                                                 delete=False) as stream:
                    temporary = Path(stream.name)
                    response = session.get(
                        f"https://api.theieltsspells.io.vn/api/v1/admin/library/files/{file_id}/content",
                        stream=True, timeout=90)
                    response.raise_for_status()
                    for chunk in response.iter_content(1024 * 1024):
                        stream.write(chunk)
                source = temporary
            assert source.stat().st_size == size and (not checksum or digest(source) == checksum), code
            subprocess.run([
                imageio_ffmpeg.get_ffmpeg_exe(), "-nostdin", "-hide_banner", "-loglevel", "error",
                "-i", str(source), "-t", str(TRANSFER_START[code]), "-map", "0:a:0",
                "-c:a", "copy", str(output),
            ], check=True)
            with av.open(str(output)) as media:
                seconds = media.duration / 1_000_000
            assert 250 < seconds < 600 and abs(seconds - TRANSFER_START[code]) < 3, (code, seconds)
            print("PREPARED", code, round(seconds), output.stat().st_size, flush=True)
        finally:
            if temporary:
                temporary.unlink(missing_ok=True)


if __name__ == "__main__":
    main()
