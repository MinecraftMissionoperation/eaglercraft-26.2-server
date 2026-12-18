"""Serve one existing, locally authorized client file on loopback for testing."""
import argparse
import shutil
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

parser = argparse.ArgumentParser()
parser.add_argument("client", type=Path)
parser.add_argument("--port", type=int, default=8765)
args = parser.parse_args()
if not args.client.is_file():
    raise SystemExit("Client file not found")


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.path not in ("/", "/client.html"):
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/html; charset=utf-8")
        self.send_header("Content-Length", str(args.client.stat().st_size))
        self.end_headers()
        with args.client.open("rb") as source:
            shutil.copyfileobj(source, self.wfile)


ThreadingHTTPServer(("127.0.0.1", args.port), Handler).serve_forever()
