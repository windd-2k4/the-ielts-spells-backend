"""The IELTS Spells: one-meeting Zoom Basic chat synchronizer (Python standard library)."""
import argparse
import json
import re
import sys
import time
import unicodedata
import urllib.error
import urllib.parse
import urllib.request
from datetime import datetime, timezone
from pathlib import Path

HEADER = re.compile(r"^(?:\[)?((?:(?:\d{4}-\d{2}-\d{2}|\d{1,2}/\d{1,2}/\d{4})\s+)?\d{1,2}:\d{2}:\d{2}(?:\s?[AP]M)?)(?:\])?\s+(?:From\s+)?(.+?)\s+to\s+(.+?):\s?(.*)$", re.I)
MAX_BYTES = 2 * 1024 * 1024

def normalize(text):
    return ' '.join(unicodedata.normalize('NFC', text).split()).lower()

def summarize(raw):
    """Only counts leave the computer. Never upload messages, private bodies, or file paths."""
    if len(raw) > MAX_BYTES:
        raise ValueError('File chat vuot 2 MB.')
    text = raw.decode('utf-8-sig', errors='strict')
    if '\0' in text:
        raise ValueError('File khong phai van ban UTF-8.')
    people, private = {}, 0
    sender = recipient = None
    body = []
    for line in (text + '\n00:00:00 From __END__ to Everyone: ').splitlines():
        match = HEADER.match(line)
        if match:
            if sender is not None and '\n'.join(body).strip():
                if normalize(recipient) in {'everyone', 'mọi người', 'tất cả'}:
                    key = normalize(sender)
                    if not key or len(sender) > 200:
                        raise ValueError('Ten nguoi gui khong hop le.')
                    entry = people.setdefault(key, {'name': sender, 'messages': 0})
                    entry['messages'] += 1
                else:
                    private += 1
            sender, recipient, body = match[2].strip(), match[3].strip(), [match[4]]
        elif sender is not None:
            body.append(line)
        elif line.strip():
            raise ValueError('Khong nhan dien dinh dang chat; can gio + From ten to Everyone: noi dung.')
    if len(people) > 1000 or sum(p['messages'] for p in people.values()) + private > 100000:
        raise ValueError('So tin nhan hoac nguoi tham gia vuot gioi han.')
    if not text.strip():
        raise ValueError('File chat rong; khong tu hieu la khong co tuong tac.')
    return {'people': sorted(people.values(), key=lambda p: normalize(p['name'])), 'privateMessages': private}

class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        return None  # The scoped credential must never follow a redirect to another destination.

def check_config(config, allow_localhost=False):
    url = urllib.parse.urlsplit(config.get('apiUrl', ''))
    local = allow_localhost and url.hostname in {'127.0.0.1', 'localhost', '::1'}
    if (url.scheme != 'https' and not (local and url.scheme == 'http')) or not url.hostname or url.username or url.password or url.query or url.fragment or url.path.rstrip('/') != '/api/v1':
        raise ValueError('apiUrl phai la dia chi HTTPS cua backend, ket thuc bang /api/v1.')
    if not re.fullmatch(r'[A-Za-z0-9_-]{43}', config.get('token', '')) or not config.get('meetingUuid'):
        raise ValueError('Tep ket noi khong hop le.')
    if datetime.fromisoformat(config['expiresAt'].replace('Z', '+00:00')) <= datetime.now(timezone.utc):
        raise ValueError('Ma ket noi da het han; tai lai tu trang diem danh.')
    return config['apiUrl'].rstrip('/')

def request(config, path, payload=None):
    raw = None if payload is None else json.dumps(payload, ensure_ascii=False).encode('utf-8')
    req = urllib.request.Request(config['apiUrl'].rstrip('/') + '/webhooks/zoom/local-chat' + path, data=raw,
            headers={'X-Zoom-Sync-Token': config['token'], 'Content-Type': 'application/json'})
    with urllib.request.build_opener(NoRedirect()).open(req, timeout=20) as response:
        return json.loads(response.read(65536))

def retryable_request(config, path, payload=None):
    try:
        return request(config, path, payload)
    except urllib.error.HTTPError as error:
        if error.code not in {429, 500, 502, 503, 504}:
            raise
    except (urllib.error.URLError, TimeoutError):
        pass
    print('Mat ket noi hoac may chu dang ban; se tu thu lai. Khong gui lai noi dung chat.', flush=True)
    return None

def run(config, folder, *, allow_localhost=False, once=False, stable_seconds=20, poll_seconds=5):
    check_config(config, allow_localhost)
    folder = Path(folder).resolve(strict=True)
    if not folder.is_dir():
        raise ValueError('Can chon dung thu muc chat cua mot lan hop.')
    previous, stable_since = None, time.monotonic()
    print('Dang theo doi thu muc da chon cho dung mot lan hop. Khong gui noi dung chat.', flush=True)
    while True:
        check_config(config, allow_localhost)
        files = [p for p in folder.glob('*.txt') if p.is_file() and not p.is_symlink()]
        if len(files) > 1:
            raise ValueError('Thu muc co nhieu file TXT. Hay chon rieng thu muc cua lan hop; khong tu doan file.')
        if files:
            path = files[0]
            stat = path.stat()
            signature = (path.name, stat.st_size, stat.st_mtime_ns)
            if signature != previous:
                previous, stable_since = signature, time.monotonic()
            status = retryable_request(config, '/status')
            if status is None:
                if once:
                    return 2
                time.sleep(poll_seconds)
                continue
            if status['meetingUuid'] != config['meetingUuid']:
                raise ValueError('Lan hop khong khop tep ket noi; dung dong bo.')
            if status['received']:
                print('May chu da nhan chat cua lan hop nay. Khong cong trung.', flush=True)
                return 0
            if status['canUpload'] and time.monotonic() - stable_since >= stable_seconds:
                if stat.st_size > MAX_BYTES:
                    raise ValueError('File chat vuot 2 MB.')
                raw = path.read_bytes()
                if path.stat().st_mtime_ns != stat.st_mtime_ns or len(raw) != stat.st_size:
                    previous = None
                    continue
                result = retryable_request(config, '', summarize(raw))
                if result is None:
                    if once:
                        return 2
                    time.sleep(poll_seconds)
                    continue
                print('Da dong bo. So hoc vien duoc dien nhap: ' + str(result['draftedStudents']) + '. Giao vien can duyet bang diem danh.', flush=True)
                return 0
        if once:
            return 2  # Not ready is not success; use a nonzero exit status for automation.
        time.sleep(poll_seconds)

def main():
    parser = argparse.ArgumentParser(description='Tu dong gui so tin cong khai cua mot lan hop Zoom Basic.')
    parser.add_argument('--config', type=Path, required=True)
    parser.add_argument('--folder', type=Path, help='Thu muc Zoom cua dung lan hop (khong phai thu muc Zoom goc).')
    parser.add_argument('--once', action='store_true')
    parser.add_argument('--allow-localhost', action='store_true', help='Chi dung cho kiem thu backend tren localhost.')
    args = parser.parse_args()
    config = json.loads(args.config.read_text(encoding='utf-8-sig'))
    check_config(config, args.allow_localhost)
    folder = args.folder
    if folder is None:
        import tkinter
        from tkinter import filedialog
        root = tkinter.Tk(); root.withdraw()
        folder = filedialog.askdirectory(title='Chon thu muc Zoom cua DUNG lan hop: ' + config['meetingId'])
        root.destroy()
        if not folder:
            return 2
    return run(config, folder, allow_localhost=args.allow_localhost, once=args.once)

if __name__ == '__main__':
    try:
        sys.exit(main())
    except urllib.error.HTTPError as error:
        print('May chu tu choi dong bo (HTTP ' + str(error.code) + '). Kiem tra ma ket noi, quyen va trang thai bang diem danh. Khong tu ghi de.', file=sys.stderr)
        sys.exit(1)
    except (ValueError, KeyError, OSError, urllib.error.URLError) as error:
        # Never print exception URLs/headers, which might accidentally include credential material.
        print('Khong dong bo duoc. Kiem tra tep ket noi, thu muc, dinh dang chat va mang; khong gui mat khau vao chat.', file=sys.stderr)
        sys.exit(1)
