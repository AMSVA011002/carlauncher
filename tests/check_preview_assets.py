"""Exercise the live preview with stale cache validators and a same-timestamp edit."""
import os
import re
import shutil
import sys
from http.client import HTTPConnection
from http.server import ThreadingHTTPServer
from pathlib import Path
from tempfile import TemporaryDirectory
from threading import Thread

root = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(root))
from tools import preview


class QuietPreview(preview.Preview):
    def log_message(self, *args):
        pass


def check(server, folder):
    def request(path, method='GET'):
        conn = HTTPConnection('127.0.0.1', server.server_port, timeout=5)
        try:
            conn.request(method, path, headers={
                'Host': '3000-preview.e2b.app',
                'If-Modified-Since': 'Sat, 01 Jan 2050 00:00:00 GMT',
            })
            response = conn.getresponse()
            return response.status, response.headers, response.read()
        finally:
            conn.close()

    def get(path, mime):
        status, headers, data = request(path)
        assert status == 200, (path, status)
        assert headers['Cache-Control'] == 'no-store', path
        assert mime in headers['Content-Type'], path
        return data

    def revision(html):
        match = re.search(rb'href="(/_preview/[a-f0-9]{16}/)console\.css"', html)
        assert match, 'The dashboard must not load CSS from an old unversioned URL'
        prefix = match[1].decode()
        assert f'src="{prefix}console.js"'.encode() in html
        assert f'href="{prefix}icons.svg#home"'.encode() in html
        return prefix

    html = get('/', 'text/html')
    old = revision(html)
    assert get('/index.html', 'text/html') == html
    for name, mime in [('console.css', 'text/css'), ('console.js', 'javascript'),
                       ('home-map.js', 'javascript'), ('navigation.js', 'javascript'),
                       ('icons.svg', 'image/svg+xml')]:
        assert get(old + name, mime) == (folder / 'preview' / name).read_bytes()

    css = folder / 'preview/console.css'
    original, stat = css.read_bytes(), css.stat()
    updated = original + b'\n/* test edit with restored timestamp */\n'
    css.write_bytes(updated)
    os.utime(css, ns=(stat.st_atime_ns, stat.st_mtime_ns))
    new = revision(get('/', 'text/html'))
    assert new != old, 'The URL must change based on content, not the file timestamp'
    assert get(new + 'console.css', 'text/css') == updated
    assert get(old + 'console.css', 'text/css') == original, 'An in-flight page keeps its matching styles'
    assert get('/console.css', 'text/css') == updated, 'Do not revalidate a stale legacy stylesheet'

    status, headers, data = request('/download/Vezel-Drive-Console.apk', 'HEAD')
    assert status == 200 and headers['Cache-Control'] == 'no-store' and not data
    assert headers['Content-Disposition'] == 'attachment; filename="Vezel-Drive-Console.apk"'
    assert get('/download/Vezel-Drive-Console.apk', 'application/vnd.android.package-archive') == b'APK fixture'


if __name__ == '__main__':
    with TemporaryDirectory() as temp:
        folder = Path(temp)
        shutil.copytree(root / 'preview', folder / 'preview')
        (folder / 'artifacts').mkdir()
        (folder / 'artifacts' / preview.APK).write_bytes(b'APK fixture')
        preview.ROOT = folder
        with ThreadingHTTPServer(('127.0.0.1', 0), QuietPreview) as server:
            worker = Thread(target=server.serve_forever, daemon=True)
            worker.start()
            try:
                check(server, folder)
            finally:
                server.shutdown()
                worker.join()
    print('Preview HTML, CSS, scripts and icons stay in sync after a same-timestamp edit; APK download is unchanged.')
