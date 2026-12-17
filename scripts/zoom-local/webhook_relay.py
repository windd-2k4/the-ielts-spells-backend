"""Expose only the Zoom webhook through a loopback tunnel relay."""
import argparse
import urllib.error
import urllib.request
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer


class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args):
        pass  # Bodies, signatures and tokens must never enter the relay log.

    def reply(self, status, body=b""):
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_GET(self):
        self.reply(404)

    def do_POST(self):
        if self.path != "/api/v1/webhooks/zoom":
            self.reply(404)
            return
        try:
            size = int(self.headers.get("Content-Length", "0"))
        except ValueError:
            self.reply(400)
            return
        if size < 0 or size > 1024 * 1024:
            self.reply(413)
            return
        headers = {"Content-Type": "application/json"}
        for name in ("x-zm-request-timestamp", "x-zm-signature"):
            if self.headers.get(name):
                headers[name] = self.headers[name]
        request = urllib.request.Request(self.server.backend_url, data=self.rfile.read(size),
                                         headers=headers, method="POST")
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                self.reply(response.status, response.read())
        except urllib.error.HTTPError as error:
            self.reply(error.code, error.read())
        except (urllib.error.URLError, TimeoutError):
            self.reply(502)


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--backend-port", type=int, default=8081)
    parser.add_argument("--port", type=int, default=8097)
    args = parser.parse_args()
    if not all(1024 <= port <= 65535 for port in (args.backend_port, args.port)):
        parser.error("Ports must be between 1024 and 65535")
    server = ThreadingHTTPServer(("127.0.0.1", args.port), Handler)
    server.backend_url = f"http://127.0.0.1:{args.backend_port}/api/v1/webhooks/zoom"
    print(f"Zoom webhook relay ready on loopback port {args.port}; backend port {args.backend_port}", flush=True)
    server.serve_forever()
