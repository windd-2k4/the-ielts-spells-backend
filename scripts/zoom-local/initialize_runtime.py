"""Generate local-only credentials once. Never print passwords or keys."""
import json
import secrets
import uuid
from pathlib import Path
from cryptography.hazmat.primitives.asymmetric import rsa
from cryptography.hazmat.primitives import serialization

directory = Path(__file__).resolve().parents[3] / ".qa" / "zoom-local-20261217"
directory.mkdir(parents=True, exist_ok=True)
if not (directory / "runtime.json").exists():
    config = {"admin_id": str(uuid.uuid4()), "course_id": str(uuid.uuid4()), "session_id": str(uuid.uuid4()),
              "login_email": "zoom-admin@local.test", "login_password": secrets.token_urlsafe(18),
              "refresh_token": secrets.token_urlsafe(40), "database_password": secrets.token_urlsafe(32),
              "zoom_settings_key": secrets.token_urlsafe(48)}
    (directory / "runtime.json").write_text(json.dumps(config, indent=2), encoding="utf-8")
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    (directory / "auth-private.pem").write_bytes(key.private_bytes(serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()))
config = json.loads((directory / "runtime.json").read_text(encoding="utf-8"))
(directory / "docker.env").write_text("POSTGRES_DB=zoom_local\nPOSTGRES_USER=zoom_local\nPOSTGRES_PASSWORD=" + config["database_password"] + "\n", encoding="utf-8")
(directory / "backend.properties").write_text("\n".join([
    "spring.datasource.url=jdbc:postgresql://127.0.0.1:55446/zoom_local", "spring.datasource.username=zoom_local",
    "spring.datasource.password=" + config["database_password"], "ZOOM_SETTINGS_KEY=" + config["zoom_settings_key"],
    "zoom.local.admin=" + config["admin_id"], "zoom.local.course=" + config["course_id"], "zoom.local.session=" + config["session_id"]]) + "\n", encoding="utf-8")
(directory / "LOCAL_LOGIN.txt").write_text("ZOOM LOCAL ONLY\nURL: http://127.0.0.1:5186/settings/zoom\nEmail: " + config["login_email"] + "\nPassword: " + config["login_password"] + "\n\nNot a production account. Keep this file on this computer.\n", encoding="utf-8")
print("Local runtime prepared; existing keys and data preserved.")
