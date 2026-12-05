import importlib.util
import json
import tempfile
import threading
import unittest
import urllib.error
from datetime import datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path
from unittest.mock import patch

SOURCE = Path(__file__).resolve().parents[1] / 'src/main/resources/zoom-basic/zoom_basic_sync.py'
spec = importlib.util.spec_from_file_location('zoom_basic_sync', SOURCE)
sync = importlib.util.module_from_spec(spec)
spec.loader.exec_module(sync)

def config():
    return {'apiUrl': 'http://127.0.0.1:8081/api/v1', 'token': 'x' * 43,
            'meetingUuid': 'test-occurrence', 'expiresAt': (datetime.now(timezone.utc) + timedelta(hours=1)).isoformat()}

class CompanionTests(unittest.TestCase):
    def test_only_nonempty_public_messages_count_and_no_contents_leave_the_parser(self):
        result = sync.summarize(('\ufeff19:00:01 From An to Everyone: first answer\ncontinued answer\n'
                '19:00:02 From An to Teacher: PRIVATE BODY\n19:00:03 From An to Everyone:   \n'
                '19:00:04 From An to Mọi người: second answer\n').encode())
        self.assertEqual(result, {'people': [{'name': 'An', 'messages': 2}], 'privateMessages': 1})
        self.assertNotIn('answer', json.dumps(result))
        self.assertNotIn('PRIVATE', json.dumps(result))

    def test_empty_invalid_or_oversize_chat_is_not_treated_as_zero_interactions(self):
        for data in [b'', b'AI summary without chat headers', b'\xff', b'\0', b'x' * (sync.MAX_BYTES + 1)]:
            with self.assertRaises((ValueError, UnicodeError)):
                sync.summarize(data)

    def test_http_remote_servers_expired_or_malformed_credentials_are_rejected(self):
        for change in [{'apiUrl': 'http://example.com/api/v1'}, {'apiUrl': 'https://user:pass@example.com/api/v1'},
                       {'apiUrl': 'https://example.com/api/v1?token=x'}, {'token': 'bad'}, {'expiresAt': '2020-01-01T00:00:00Z'}]:
            with self.assertRaises(ValueError):
                sync.check_config(config() | change, allow_localhost=True)

    def test_file_must_be_stable_before_upload_and_ambiguous_folders_stop(self):
        with tempfile.TemporaryDirectory() as directory:
            folder = Path(directory)
            (folder / 'meeting_saved_chat.txt').write_text('19:00:01 From An to Everyone: hi')
            with patch.object(sync, 'request', return_value={'meetingUuid': 'test-occurrence', 'canUpload': True, 'received': False}) as request:
                self.assertEqual(sync.run(config(), folder, allow_localhost=True, once=True), 2)
                self.assertEqual(request.call_count, 1)
            (folder / 'other.txt').write_text('another meeting')
            with self.assertRaises(ValueError):
                sync.run(config(), folder, allow_localhost=True, once=True)

    def test_transient_network_failure_is_retryable(self):
        with patch.object(sync, 'request', side_effect=urllib.error.URLError('offline')):
            self.assertIsNone(sync.retryable_request(config(), '/status'))

    def test_redirect_never_forwards_device_token(self):
        reached = []
        class Handler(BaseHTTPRequestHandler):
            def log_message(self, *args): pass
            def do_GET(self):
                if self.path.endswith('/status'):
                    self.send_response(302);self.send_header('Location', '/stolen');self.end_headers()
                else:
                    reached.append(self.headers.get('X-Zoom-Sync-Token'));self.send_response(200);self.end_headers();self.wfile.write(b'{}')
        server = HTTPServer(('127.0.0.1', 0), Handler)
        thread = threading.Thread(target=server.serve_forever, daemon=True);thread.start()
        try:
            with self.assertRaises(urllib.error.HTTPError):
                sync.request(config() | {'apiUrl': f'http://127.0.0.1:{server.server_port}/api/v1'}, '/status')
            self.assertEqual(reached, [])
        finally:
            server.shutdown();server.server_close();thread.join()

if __name__ == '__main__':
    unittest.main()
