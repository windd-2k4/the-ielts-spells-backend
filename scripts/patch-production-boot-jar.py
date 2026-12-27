from pathlib import Path
from shutil import copyfileobj
from sys import argv
from zipfile import ZipFile

target = "BOOT-INF/classes/com/theieltsspells/learninglibrary/infrastructure/storage/FileStorageService.class"
source, replacement, destination = map(Path, argv[1:4])
count = 0
with ZipFile(source) as original, ZipFile(destination, "w") as patched:
    for entry in original.infolist():
        if entry.filename == target:
            patched.writestr(entry, replacement.read_bytes())
            count += 1
        else:
            with original.open(entry) as old, patched.open(entry, "w") as new:
                copyfileobj(old, new, length=1024 * 1024)
if count != 1:
    destination.unlink(missing_ok=True)
    raise SystemExit(f"Expected one storage class, found {count}")
with ZipFile(destination) as patched:
    if patched.read(target) != replacement.read_bytes():
        raise SystemExit("Storage patch verification failed")
print("Patched one storage class; all other entries copied")
