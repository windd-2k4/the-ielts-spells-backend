"""Opt-in local login and webhook-only relay for an isolated Zoom trial.

Not part of the production application. Both servers bind to loopback only.
Only the relay port should be passed to a tunnel.
"""
import argparse
import base64
import hmac
import json
import time
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit, parse_qs

from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import padding

ISSUER = "http://127.0.0.1:8098/auth/v1"
ORIGINS = {"http://127.0.0.1:5186", "http://localhost:5186"}


def b64(value):
    return base64.urlsafe_b64encode(value).rstrip(b"=").decode()


def make_handler(directory, mode):
    config = json.loads((directory / "runtime.json").read_text(encoding="utf-8"))
    key = serialization.load_pem_private_key((directory / "auth-private.pem").read_bytes(), password=None)
    public = key.public_key().public_numbers()
    user = {"id": config["admin_id"], "email": config["login_email"], "aud": "authenticated", "role": "authenticated",
            "app_metadata": {"provider": "email", "providers": ["email"]},
            "user_metadata": {"full_name": "Zoom Local Admin"}, "created_at": "2026-12-17T00:00:00Z"}

    def token():
        now = int(time.time())
        header = b64(json.dumps({"alg": "RS256", "typ": "JWT", "kid": "zoom-local-only"}).encode())
        body = b64(json.dumps({"iss": ISSUER, "sub": user["id"], "aud": "authenticated", "role": "authenticated",
                               "user_roles": ["admin"], "iat": now, "exp": now + 7200, "email": user["email"]}).encode())
        message = (header + "." + body).encode()
        signature = key.sign(message, padding.PKCS1v15(), hashes.SHA256())
        return header + "." + body + "." + b64(signature)

    class Handler(BaseHTTPRequestHandler):
        def log_message(self, fmt, *args):
            # Never log bodies, headers, tokens or a query string.
            print(mode, self.command, urlsplit(self.path).path, flush=True)

        def reply(self, status, body=None):
            data = b"" if body is None else json.dumps(body).encode()
            self.send_response(status)
            origin = self.headers.get("Origin")
            if mode == "auth" and origin in ORIGINS:
                self.send_header("Access-Control-Allow-Origin", origin)
                self.send_header("Vary", "Origin")
                self.send_header("Access-Control-Allow-Headers", "authorization,apikey,content-type,x-client-info,x-supabase-api-version")
                self.send_header("Access-Control-Allow-Methods", "GET,POST,OPTIONS")
            self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def body(self):
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 <= size <= 1024 * 1024:
                raise ValueError("Body size")
            return self.rfile.read(size)

        def authorized(self):
            try:
                raw = self.headers.get("Authorization", "").removeprefix("Bearer ")
                header, body, signature = raw.split(".")
                key.public_key().verify(base64.urlsafe_b64decode(signature + "=" * (-len(signature) % 4)),
                                        (header + "." + body).encode(), padding.PKCS1v15(), hashes.SHA256())
                payload = json.loads(base64.urlsafe_b64decode(body + "=" * (-len(body) % 4)))
                return payload["iss"] == ISSUER and payload["sub"] == user["id"] and payload["exp"] > time.time()
            except Exception:
                return False

        def do_OPTIONS(self):
            self.reply(204 if mode == "auth" and self.headers.get("Origin") in ORIGINS else 404)

        def do_GET(self):
            path = urlsplit(self.path).path
            if mode != "auth":
                return self.reply(404)
            if path == "/health":
                return self.reply(200, {"status": "UP", "scope": "zoom-local-only"})
            if path == "/auth/v1/.well-known/jwks.json":
                return self.reply(200, {"keys": [{"kty": "RSA", "kid": "zoom-local-only", "use": "sig", "alg": "RS256",
                    "n": b64(public.n.to_bytes((public.n.bit_length()+7)//8, "big")),
                    "e": b64(public.e.to_bytes((public.e.bit_length()+7)//8, "big"))}]})
            if path == "/auth/v1/user" and self.authorized():
                return self.reply(200, user)
            self.reply(401 if path == "/auth/v1/user" else 404, {"message": "Local session required"})

        def do_POST(self):
            path = urlsplit(self.path).path
            if mode == "webhook":
                if self.path != "/api/v1/webhooks/zoom":
                    return self.reply(404)
                try:
                    raw = self.body()
                    headers = {k: self.headers[k] for k in ("Content-Type", "x-zm-signature", "x-zm-request-timestamp") if k in self.headers}
                    request = urllib.request.Request("http://127.0.0.1:8096/api/v1/webhooks/zoom", data=raw, headers=headers, method="POST")
                    try:
                        response = urllib.request.urlopen(request, timeout=25)
                    except urllib.error.HTTPError as e:
                        response = e
                    with response:
                        data = response.read(1024 * 1024)
                        self.send_response(response.code)
                        self.send_header("Content-Type", "application/json")
                        self.send_header("Content-Length", str(len(data)))
                        self.end_headers()
                        self.wfile.write(data)
                except ValueError:
                    self.reply(413)
                except Exception:
                    self.reply(502, {"message": "Local Zoom backend unavailable"})
                return
            if path == "/auth/v1/logout" and self.authorized():
                return self.reply(204)
            if path != "/auth/v1/token":
                return self.reply(404)
            try:
                data = json.loads(self.body())
                grant = parse_qs(urlsplit(self.path).query).get("grant_type", [""])[0]
                password_ok = hmac.compare_digest(str(data.get("email", "")), config["login_email"]) and hmac.compare_digest(str(data.get("password", "")), config["login_password"])
                refresh_ok = hmac.compare_digest(str(data.get("refresh_token", "")), config["refresh_token"])
                if not ((grant == "password" and password_ok) or (grant == "refresh_token" and refresh_ok)):
                    return self.reply(400, {"error": "invalid_grant", "error_description": "Invalid local login credentials"})
                self.reply(200, {"access_token": token(), "token_type": "bearer", "expires_in": 7200,
                                 "expires_at": int(time.time()) + 7200, "refresh_token": config["refresh_token"], "user": user})
            except Exception:
                self.reply(400, {"message": "Invalid local login request"})

    return Handler


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=["auth", "webhook"])
    parser.add_argument("--directory", type=Path, required=True)
    args = parser.parse_args()
    port = 8098 if args.mode == "auth" else 8097
    print(f"Zoom local {args.mode} on loopback port {port}", flush=True)
    ThreadingHTTPServer(("127.0.0.1", port), make_handler(args.directory, args.mode)).serve_forever()
