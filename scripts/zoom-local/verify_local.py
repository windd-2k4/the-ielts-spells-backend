"""Smoke checks for the dedicated Zoom local environment; initialize its trial sheet if absent."""
import json
import subprocess
import urllib.error
import urllib.request
from pathlib import Path

runtime = Path(__file__).resolve().parents[3] / ".qa" / "zoom-local-20261217"
config = json.loads((runtime / "runtime.json").read_text(encoding="utf-8"))


def call(url, method="GET", headers=None, data=None):
    request = urllib.request.Request(url, data=data, headers=headers or {}, method=method)
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            return response.status, response.read()
    except urllib.error.HTTPError as error:
        return error.code, error.read()


status, raw = call("http://127.0.0.1:8098/auth/v1/token?grant_type=password", "POST", {"Content-Type": "application/json"},
                   json.dumps({"email": config["login_email"], "password": config["login_password"]}).encode())
assert status == 200, "Local login is unavailable"
token = json.loads(raw)["access_token"]
headers = {"Authorization": "Bearer " + token}
base = "http://127.0.0.1:8096/api/v1"
status, raw = call(base + "/admin/settings/zoom", headers=headers)
assert status == 200 and json.loads(raw)["encryptionReady"], "Local Zoom encryption is unavailable"
assert call(base + "/admin/settings/zoom")[0] == 401
parts = token.split(".")
parts[2] = ("A" if parts[2][0] != "A" else "B") + parts[2][1:]
assert call(base + "/admin/settings/zoom", headers={"Authorization": "Bearer " + ".".join(parts)})[0] == 401
assert call(base + "/admin/courses/" + config["course_id"], headers=headers)[0] == 200
sheet_path = base + "/admin/courses/" + config["course_id"] + "/attendance/sessions/" + config["session_id"]
status, raw = call(sheet_path, headers=headers)
if status == 404:
    status, raw = call(sheet_path + "/initialize", "POST", headers=headers)
assert status == 200
assert len(json.loads(raw)["students"]) == 3, "Trial roster missing or duplicated"
sql = "select current_database(); select version from flyway_schema_history where success order by installed_rank desc limit 1; select count(*) from pg_tables where schemaname='public' and (tablename like 'billing_%' or tablename like '%invoice%' or tablename in ('orders','payment_transactions','bank_accounts'));"
check = subprocess.run(["docker", "exec", "ielts-zoom-local-20261217", "psql", "-U", "zoom_local", "-d", "zoom_local", "-Atc", sql], capture_output=True, text=True, check=True)
assert check.stdout.strip().splitlines() == ["zoom_local", "151", "0"], "Unexpected database scope or migration state"
tunnel = json.loads((runtime / "tunnel.json").read_text(encoding="utf-8-sig"))
for path in ["/api/v1/admin/settings/zoom", "/auth/v1/user", "/actuator/health"]:
    assert call(tunnel["baseUrl"] + path, headers={"ngrok-skip-browser-warning": "zoom-local-test"})[0] == 404, "Tunnel exposed a non-webhook route"
assert call(tunnel["baseUrl"] + "/api/v1/admin/settings/zoom", "POST", {"Content-Type": "application/json"}, b"{}")[0] == 404
assert call(tunnel["webhookUrl"], "POST", {"Content-Type": "application/json", "ngrok-skip-browser-warning": "zoom-local-test"}, b"{}")[0] in (401, 503)
report = {"database": "zoom_local", "migration": "151", "financialTables": 0, "trialStudents": 3,
          "localLogin": "PASS", "jwtSignatureValidation": "PASS", "zoomEncryption": "PASS",
          "publicRouteIsolation": "PASS", "realZoomMeeting": "AWAITING_USER_CONNECTION"}
(runtime / "verification.json").write_text(json.dumps(report, indent=2), encoding="utf-8")
print(json.dumps(report, indent=2))
