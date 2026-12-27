"""Locate the four original Part recordings inside published Listening Test 4 audio.

Downloads only already authorized library files and compares their RMS
envelopes against the published full recording. Does not alter any test.
"""

import hashlib
from pathlib import Path

import av
import numpy as np
from scipy import signal

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


FILES = [
    ("part1", "38b8f7eb-eb35-4342-8820-8c7d3904b5a1"),
    ("part2", "be760c34-f098-4ad9-8645-46c3d80b7dd1"),
    ("part3", "ea88fae3-c94d-420e-a1bc-228138a86935"),
    # This accessible legacy copy has the same filename and size as the
    # source-named file, whose R2 object currently returns Access Denied.
    ("part4", "9e8c0e86-2d55-4e83-a8b3-7f4120e0d1f6"),
    ("full", "29ed3ce8-eb36-489b-a42f-e805cac16286"),
]
CACHE = Path("data/vol10-test4-audio-audit")
API = "https://api.theieltsspells.io.vn/api/v1/admin/library/files/{}/content"
RATE = 8000
WINDOW = RATE // 4


def download(name, file_id, checksum, session):
    path = CACHE / f"{name}.mp3"
    if path.exists() and hashlib.sha256(path.read_bytes()).hexdigest() == checksum:
        return path
    response = session.get(API.format(file_id), stream=True, timeout=120)
    response.raise_for_status()
    if not response.headers.get("Content-Type", "").startswith("audio/"):
        raise RuntimeError(f"Non-audio response for {name}")
    digest = hashlib.sha256()
    with path.open("wb") as stream:
        for chunk in response.iter_content(1024 * 1024):
            if chunk:
                stream.write(chunk)
                digest.update(chunk)
    if digest.hexdigest() != checksum:
        raise RuntimeError(f"SHA-256 mismatch for {name}")
    return path


def envelope(path):
    with av.open(str(path)) as container:
        stream = container.streams.audio[0]
        resampler = av.AudioResampler(format="flt", layout="mono", rate=RATE)
        chunks = []
        for frame in container.decode(stream):
            chunks.extend(resampled.to_ndarray().reshape(-1)
                          for resampled in resampler.resample(frame))
        chunks.extend(resampled.to_ndarray().reshape(-1)
                      for resampled in resampler.resample(None))
    samples = np.concatenate(chunks)
    length = len(samples) // WINDOW
    frames = samples[:length * WINDOW].reshape(length, WINDOW)
    rms = np.sqrt(np.mean(frames * frames, axis=1))
    return np.log1p(rms * 100), len(samples) / RATE


def best_match(full, part):
    centered = part - part.mean()
    cross = signal.correlate(full, centered, mode="valid", method="fft")
    squares = np.r_[0.0, np.cumsum(full * full)]
    sums = np.r_[0.0, np.cumsum(full)]
    n = len(part)
    variance = (squares[n:] - squares[:-n]) - (sums[n:] - sums[:-n]) ** 2 / n
    denominator = np.sqrt(np.maximum(variance, 0) * np.sum(centered * centered))
    scores = cross / np.maximum(denominator, 1e-8)
    index = int(np.argmax(scores))
    return index / 4, float(scores[index])


def main():
    CACHE.mkdir(parents=True, exist_ok=True)
    with connection() as database, database.cursor() as cursor:
        cursor.execute("SELECT id::text,checksum_sha256 FROM learning_resource_files WHERE id=ANY(%s::uuid[])",
                       ([file_id for _, file_id in FILES] +
                        ["184c575b-8924-4a6c-87ea-cd1dbb5158db"],))
        checksums = dict(cursor.fetchall())
        checksums["9e8c0e86-2d55-4e83-a8b3-7f4120e0d1f6"] = checksums[
            "184c575b-8924-4a6c-87ea-cd1dbb5158db"]
    session = authorized_session("phong20040610a4@gmail.com")
    paths = {name: download(name, file_id, checksums[file_id], session)
             for name, file_id in FILES}
    full, full_seconds = envelope(paths["full"])
    print("FULL_SECONDS", round(full_seconds, 2))
    for name, _ in FILES[:-1]:
        part, seconds = envelope(paths[name])
        offset, correlation = best_match(full, part)
        print(name, "seconds", round(seconds, 2), "offset", round(offset, 2),
              "correlation", round(correlation, 4))


if __name__ == "__main__":
    main()
