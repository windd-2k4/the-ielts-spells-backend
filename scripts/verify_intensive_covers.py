"""Read-only check that Intensive covers are present and downloadable."""

import io
from urllib.parse import urljoin

from PIL import Image
from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection


with connection() as db, db.cursor() as cursor:
    cursor.execute("""select count(*),
                      count(*) filter (where builder_content -> 'coverImage' is null),
                      count(*) filter (where builder_content -> 'coverImage' ->> 'altText'
                                        like 'Ảnh thật%'),
                      count(*) filter (where builder_content -> 'coverImage' ->> 'altText'
                                        like 'Ảnh minh họa %'),
                      count(*) filter (where builder_content -> 'coverImage' ->> 'altText'
                                        like '%Nguồn ảnh:%')
               from public.tests where status <> 'ARCHIVED'
                 and catalog_collection = 'INTENSIVE'""")
    total, missing, real_photos, generated, credited = cursor.fetchone()
    cursor.execute("""select id::text from public.tests where code in
                   ('TST-000202', 'TST-000274', 'TST-000337') order by code""")
    sample_ids = [row[0] for row in cursor.fetchall()]

session = authorized_session("phong20040610a4@gmail.com")
for test_id in sample_ids:
    detail = session.get(f"https://api.theieltsspells.io.vn/api/v1/admin/test-bank/{test_id}", timeout=30)
    detail.raise_for_status()
    cover = detail.json()["builderContent"]["coverImage"]
    image_url = urljoin("https://api.theieltsspells.io.vn/api/v1/", cover["fileUrl"].lstrip("/"))
    image_response = session.get(image_url, timeout=30)
    image_response.raise_for_status()
    image = Image.open(io.BytesIO(image_response.content))
    print("SAMPLE_OK", detail.json()["code"], image.size)
print("INTENSIVE", total, "MISSING", missing, "NEW_PHOTOS", real_photos,
      "CREDITED", credited, "GENERATED_LEFT", generated)
if missing or generated or real_photos != 122 or credited != 122:
    raise SystemExit(1)
