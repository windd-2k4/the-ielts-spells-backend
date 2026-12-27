import hashlib
from pathlib import Path
from repair_five_listening_drafts import connection

with connection() as c:
    with c.cursor() as q:
        q.execute("select checksum_sha256 from public.learning_resource_files where mime_type like 'audio/%' and checksum_sha256 is not null")
        hashes={r[0] for r in q.fetchall()}
files=list(Path(r'C:\Users\msi gaming\Downloads\AudioLR').iterdir())
matches=[]
for p in files:
    if hashlib.sha256(p.read_bytes()).hexdigest() in hashes:
        matches.append(p.name)
print(len(matches),matches)
