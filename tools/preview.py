#!/usr/bin/env python3
"""Serve the browser simulator, shared artwork and (when built) the installable APK."""
import argparse
from collections import OrderedDict
from hashlib import sha256
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer
from io import BytesIO
from pathlib import Path
from threading import Lock
from urllib.parse import unquote, urlsplit

ROOT = Path(__file__).resolve().parents[1]
APK = 'Vezel-Drive-Console.apk'
DOWNLOADS = {f'download/{name}': name for name in (APK, f'{APK}.sha256')}
PAGE = ('', 'index.html')
ASSET_PREFIX = '_preview/'
ENTRY_ASSETS = ('console.css', 'console.js', 'icons.svg')
UI_ASSETS = (*ENTRY_ASSETS, 'home-map.js', 'navigation.js')


def request_path(url):
    return unquote(urlsplit(url).path).strip('/')


class Preview(SimpleHTTPRequestHandler):
    personal = False
    # Keep recent small UI snapshots so scripts and styles still match their page if an edit
    # lands while the iframe is loading. Shared photos, audio and APKs are not copied into RAM.
    revisions = OrderedDict()
    revision_lock = Lock()

    extensions_map = {**SimpleHTTPRequestHandler.extensions_map,
                      '.apk': 'application/vnd.android.package-archive',
                      '.sha256': 'text/plain; charset=utf-8'}

    def uncached(self, path):
        return (self.personal or path in PAGE or path in UI_ASSETS or path in DOWNLOADS
                or path.startswith(ASSET_PREFIX))

    def dashboard_document(self):
        folder = ROOT / 'preview'
        html = (folder / 'index.html').read_bytes()
        assets = {name: (folder / name).read_bytes() for name in UI_ASSETS}
        digest = sha256(html)
        for content in assets.values():
            digest.update(sha256(content).digest())
        revision = digest.hexdigest()[:16]
        with self.revision_lock:
            self.revisions[revision] = assets
            self.revisions.move_to_end(revision)
            if len(self.revisions) > 3:
                self.revisions.popitem(last=False)
        # Use new paths, not just headers or a query string: an iframe can already be holding
        # older /console.css and /console.js responses under their original URLs.
        for name in ENTRY_ASSETS:
            html = html.replace(f'"/{name}'.encode(), f'"/{ASSET_PREFIX}{revision}/{name}'.encode())
        return html

    def send_bytes(self, content, mime):
        self.send_response(200)
        self.send_header('Content-Type', mime)
        self.send_header('Content-Length', str(len(content)))
        self.end_headers()
        return BytesIO(content)

    def send_head(self):
        path = request_path(self.path)
        if path in PAGE:
            try:
                content = self.dashboard_document()
            except OSError:
                self.send_error(503, 'Preview files are updating; reload the page')
                return None
            return self.send_bytes(content, 'text/html; charset=utf-8')
        if path.startswith(ASSET_PREFIX):
            revision, _, name = path[len(ASSET_PREFIX):].partition('/')
            with self.revision_lock:
                content = self.revisions.get(revision, {}).get(name)
            if content is None:
                self.send_error(404, 'Preview asset not found; reload the dashboard')
                return None
            return self.send_bytes(content, self.guess_type(name))
        if self.uncached(path):
            # Don't send a false 304 for files restored with an earlier modification time.
            del self.headers['If-Modified-Since']
        return super().send_head()

    def translate_path(self, url):
        path = request_path(url)
        folder = ROOT / 'preview'
        if path == 'shared/honda-badge.webp':
            folder, path = ROOT / 'app/src/main/res/drawable-nodpi', 'honda_badge.webp'
        elif path.startswith('shared/'):
            folder, path = ROOT / 'shared', path.removeprefix('shared/')
        elif path in DOWNLOADS:
            folder, path = ROOT / 'artifacts', DOWNLOADS[path]
        if folder == ROOT / 'artifacts' and self.personal:
            folder = folder / 'private'
        target = (folder / (path or 'index.html')).resolve()
        if not target.is_relative_to(folder) or not target.is_file():
            return str(ROOT / 'preview' / '.not-found')
        return str(target)

    def end_headers(self):
        self.send_header('X-Content-Type-Options', 'nosniff')
        path = request_path(self.path)
        download = DOWNLOADS.get(path)
        self.send_header('Cache-Control', 'no-store' if self.uncached(path) else 'no-cache')
        if download:
            self.send_header('Content-Disposition', f'attachment; filename="{download}"')
        super().end_headers()


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--port', type=int, default=3000)
    parser.add_argument('--personal', action='store_true', help='Serve the Git-ignored personal APK instead of the generic download')
    args = parser.parse_args()
    if args.personal and not (ROOT / 'artifacts' / 'private' / APK).is_file():
        parser.error('--personal requires an APK from tools/build-apk.sh --personal')
    Preview.personal = args.personal
    with ThreadingHTTPServer(('0.0.0.0', args.port), Preview) as server:
        print(f'Vezel Drive Console preview on port {args.port}', flush=True)
        server.serve_forever()
