#!/usr/bin/env python3
"""Check a local TLS WebSocket upgrade without changing system trust settings."""
import argparse
import base64
import hashlib
import secrets
import socket
import ssl

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("--ca", required=True, help="CA or certificate for the local test endpoint")
parser.add_argument("--port", type=int, default=8443)
args = parser.parse_args()
key = base64.b64encode(secrets.token_bytes(16)).decode("ascii")
context = ssl.create_default_context(cafile=args.ca)
with socket.create_connection(("localhost", args.port), timeout=10) as raw:
    with context.wrap_socket(raw, server_hostname="localhost") as sock:
        sock.sendall((f"GET / HTTP/1.1\r\nHost: localhost:{args.port}\r\n"
                      "Upgrade: websocket\r\nConnection: Upgrade\r\n"
                      f"Sec-WebSocket-Key: {key}\r\nSec-WebSocket-Version: 13\r\n\r\n").encode("ascii"))
        response = b""
        while b"\r\n\r\n" not in response and len(response) < 16384:
            data = sock.recv(4096)
            if not data:
                break
            response += data
        headers = response.split(b"\r\n\r\n", 1)[0].decode("ascii").split("\r\n")
        expected = base64.b64encode(hashlib.sha1((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").encode()).digest()).decode()
        fields = {name.lower(): value.strip() for line in headers[1:] if ":" in line
                  for name, value in [line.split(":", 1)]}
        if " 101 " not in headers[0] or fields.get("sec-websocket-accept") != expected:
            raise SystemExit("WebSocket upgrade failed: " + headers[0])
print("Local TLS WebSocket upgrade verified")
