"""Run a console command inside the disposable test container using its local RCON."""
import socket
import struct
import sys
from pathlib import Path

if not Path("/.dockerenv").exists() or len(sys.argv) != 2:
    raise SystemExit("Use inside the disposable test container with one command.")
props = dict(line.split("=", 1) for line in Path("/srv/modded/server.properties").read_text().splitlines()
             if "=" in line and not line.startswith("#"))


def packet(req, kind, body):
    data = struct.pack("<ii", req, kind) + body.encode() + b"\0\0"
    return struct.pack("<i", len(data)) + data


def read_exact(sock, n):
    result = b""
    while len(result) < n:
        part = sock.recv(n - len(result))
        if not part:
            raise EOFError("RCON closed")
        result += part
    return result


def response(sock):
    length, = struct.unpack("<i", read_exact(sock, 4))
    data = read_exact(sock, length)
    req, kind = struct.unpack("<ii", data[:8])
    return req, kind, data[8:-2].decode(errors="replace")


with socket.create_connection(("127.0.0.1", int(props.get("rcon.port", "25575"))), timeout=10) as sock:
    sock.sendall(packet(1, 3, props["rcon.password"]))
    req, _, _ = response(sock)
    if req == -1:
        raise SystemExit("RCON authentication failed")
    sock.sendall(packet(2, 2, sys.argv[1]))
    print(response(sock)[2])
