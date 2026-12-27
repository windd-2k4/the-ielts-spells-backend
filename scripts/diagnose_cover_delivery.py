"""Read-only status checks for a test cover through local and production APIs."""

from publish_session_1_2_tests import authorized_session
from repair_five_listening_drafts import connection

with connection() as db, db.cursor() as cursor:
    cursor.execute("select id::text from public.tests where code='TST-000321'")
    test_id = cursor.fetchone()[0]

session = authorized_session("phong20040610a4@gmail.com")
for base in ("http://localhost:8081/api/v1", "https://api.theieltsspells.io.vn/api/v1"):
    detail_response = session.get(f"{base}/admin/test-bank/{test_id}", timeout=30)
    print("DETAIL", base, detail_response.status_code)
    if detail_response.status_code != 200:
        continue
    cover = detail_response.json()["builderContent"]["coverImage"]
    path = cover["fileUrl"]
    content = session.get(base + path, timeout=30)
    print("CONTENT", content.status_code, content.headers.get("content-type"), len(content.content))
    browser_content = session.get(base + path, headers={"Origin": "http://localhost:5174"}, timeout=30)
    print("LOCAL_CORS", browser_content.headers.get("access-control-allow-origin"))
    signed = session.get(base + path.replace("/content", "/signed-url"), timeout=30)
    print("SIGNED", signed.status_code)
    if signed.status_code == 200:
        direct = session.get(signed.json()["url"], timeout=30)
        print("DIRECT", direct.status_code, direct.headers.get("content-type"), len(direct.content))
