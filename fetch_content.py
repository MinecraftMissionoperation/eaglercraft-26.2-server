#!/usr/bin/env python3
"""Download the third-party files pinned in content.lock.json and verify their hashes.

They are fetched instead of committed: several datapacks are All Rights Reserved or
forbid redistribution, and this repository is public.
"""

import hashlib
import json
import sys
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parent
LOCK = ROOT / "content.lock.json"


def digest_ok(path, entry):
    algo = "sha512" if "sha512" in entry else "sha256"
    h = hashlib.new(algo)
    with path.open("rb") as f:
        for block in iter(lambda: f.read(1 << 20), b""):
            h.update(block)
    return h.hexdigest() == entry[algo]


def ensure():
    """Return True when every pinned file is present and matches its hash."""
    ok = True
    for entry in json.loads(LOCK.read_text(encoding="utf-8")):
        path = ROOT / entry["path"]
        if path.is_file() and digest_ok(path, entry):
            continue
        print(f"Downloading {entry['path']} ({entry['version']})", flush=True)
        path.parent.mkdir(parents=True, exist_ok=True)
        tmp = path.with_suffix(path.suffix + ".part")
        try:
            request = urllib.request.Request(entry["url"], headers={"User-Agent": "eaglercraft-server-setup"})
            with urllib.request.urlopen(request, timeout=60) as response, tmp.open("wb") as out:
                while block := response.read(1 << 20):
                    out.write(block)
            if not digest_ok(tmp, entry):
                raise ValueError("hash mismatch")
            tmp.replace(path)
        except (OSError, ValueError) as error:
            tmp.unlink(missing_ok=True)
            print(f"Error: could not fetch {entry['path']}: {error}", file=sys.stderr)
            ok = False
    return ok


if __name__ == "__main__":
    raise SystemExit(0 if ensure() else 1)
