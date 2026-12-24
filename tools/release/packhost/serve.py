#!/usr/bin/env python3
# Emergence Native pack host: serves signed game, runtime and driver packs read-only over HTTPS.
# GPL-3.0-only.
#
# Its own service (emergence-packs), its own port and its own self-signed certificate, which the app
# pins (as it does the report inbox's). It shares nothing with the other services on the server: a
# pack takedown means deleting files here, and the report inbox keeps running.
#
# Serves files only from ROOT (no directory listings, no dot files, GET and HEAD only), supports
# byte ranges so a dropped download resumes, and keeps no access log (no addresses are recorded).
import http.server
import os
import re
import ssl
import sys

ROOT = os.environ.get("PACKS_ROOT", "/var/lib/emergence-packs/www")
PORT = int(os.environ.get("PACKS_PORT", "18445"))
CERT = os.environ.get("PACKS_CERT", "/opt/emergence-packs/cert.pem")
KEY = os.environ.get("PACKS_KEY", "/opt/emergence-packs/key.pem")
NAME = re.compile(r"^/(?:[A-Za-z0-9][A-Za-z0-9._-]{0,127}/){0,2}[A-Za-z0-9][A-Za-z0-9._-]{0,127}$")
CHUNK = 1 << 16


class Handler(http.server.BaseHTTPRequestHandler):
    server_version = "packs"
    sys_version = ""
    protocol_version = "HTTP/1.1"
    timeout = 60

    def log_message(self, *args):
        pass  # no access log

    def _file(self):
        path = self.path.split("?", 1)[0]
        if not NAME.match(path) or ".." in path:
            return None
        full = os.path.realpath(os.path.join(ROOT, path.lstrip("/")))
        if not full.startswith(os.path.realpath(ROOT) + os.sep) or not os.path.isfile(full):
            return None
        return full

    def _send(self, head_only):
        full = self._file()
        if full is None:
            self.send_error(404)
            return
        size = os.path.getsize(full)
        start, end, status = 0, size - 1, 200
        rng = self.headers.get("Range")
        if rng:
            m = re.match(r"^bytes=(\d*)-(\d*)$", rng.strip())
            if not m or (m.group(1) == "" and m.group(2) == ""):
                self.send_error(416)
                return
            if m.group(1) == "":
                start = max(0, size - int(m.group(2)))
            else:
                start = int(m.group(1))
                if m.group(2):
                    end = min(end, int(m.group(2)))
            if start > end or start >= size:
                self.send_response(416)
                self.send_header("Content-Range", f"bytes */{size}")
                self.send_header("Content-Length", "0")
                self.end_headers()
                return
            status = 206
        self.send_response(status)
        ctype = "application/json" if full.endswith(".json") else "application/octet-stream"
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(end - start + 1))
        self.send_header("Accept-Ranges", "bytes")
        self.send_header("Cache-Control", "no-cache" if "index.json" in full else "public, max-age=86400")
        if status == 206:
            self.send_header("Content-Range", f"bytes {start}-{end}/{size}")
        self.end_headers()
        if head_only:
            return
        with open(full, "rb") as f:
            f.seek(start)
            left = end - start + 1
            while left > 0:
                chunk = f.read(min(CHUNK, left))
                if not chunk:
                    break
                self.wfile.write(chunk)
                left -= len(chunk)

    def do_GET(self):
        self._send(False)

    def do_HEAD(self):
        self._send(True)

    def _refuse(self):
        self.send_error(405)

    do_POST = do_PUT = do_DELETE = do_PATCH = do_OPTIONS = _refuse


class Server(http.server.ThreadingHTTPServer):
    daemon_threads = True
    request_queue_size = 64
    ctx = None

    def get_request(self):
        # The TLS handshake runs on the connection's own thread (at its first read), so a slow or
        # silent client can't hold up the accept loop.
        sock, addr = self.socket.accept()
        sock.settimeout(60)
        return self.ctx.wrap_socket(sock, server_side=True, do_handshake_on_connect=False), addr


def by_name(tls, folder):
    """Clients that ask for this server by name get domain.pem/domain.key from the folder, when both are there.
    A client that uses the bare address sends no name and keeps getting the certificate it has pinned."""
    cert, key = os.path.join(folder, "domain.pem"), os.path.join(folder, "domain.key")
    if not (os.path.isfile(cert) and os.path.isfile(key)):
        return
    named = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    named.minimum_version = ssl.TLSVersion.TLSv1_2
    named.load_cert_chain(cert, key)

    def pick(sock, name, _):
        if name:
            sock.context = named
    tls.sni_callback = pick


def main():
    ctx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER)
    ctx.minimum_version = ssl.TLSVersion.TLSv1_2
    ctx.load_cert_chain(CERT, KEY)
    by_name(ctx, os.path.dirname(CERT))
    Server.ctx = ctx
    httpd = Server(("0.0.0.0", PORT), Handler)
    print(f"emergence-packs on {PORT}, root {ROOT}", file=sys.stderr, flush=True)
    httpd.serve_forever()


if __name__ == "__main__":
    main()
