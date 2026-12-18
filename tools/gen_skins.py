"""Generate the original Sakura Village character skins (64x64, standard layout).

Every pixel comes from the palettes below, so the skins are original work and
can be shipped with the plugin. Run: python tools/gen_skins.py
Output: survival-plus/src/main/resources/skins/<name>.png
"""
import struct
import zlib
from pathlib import Path

OUT = Path(__file__).resolve().parent.parent / "survival-plus" / "src" / "main" / "resources" / "skins"
CLEAR = (0, 0, 0, 0)


def rgb(h):
    return ((h >> 16) & 255, (h >> 8) & 255, h & 255, 255)


def shade(c, f):
    return tuple(min(255, max(0, int(v * f))) for v in c[:3]) + (c[3],)


def png(path, pixels):
    raw = b"".join(b"\x00" + bytes(v for px in row for v in px) for row in pixels)

    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data) & 0xFFFFFFFF)

    data = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 6, 0, 0, 0))
    data += chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b"")
    path.write_bytes(data)


def box(img, x, y, w, h, d, paint):
    """Paint one cuboid net. paint(face, u, v, fw, fh) returns a colour or None to keep."""
    faces = {
        "top": (x + d, y, w, d), "bottom": (x + d + w, y, w, d),
        "right": (x, y + d, d, h), "front": (x + d, y + d, w, h),
        "left": (x + d + w, y + d, d, h), "back": (x + 2 * d + w, y + d, w, h),
    }
    for face, (fx, fy, fw, fh) in faces.items():
        for v in range(fh):
            for u in range(fw):
                c = paint(face, u, v, fw, fh)
                if c is not None:
                    img[fy + v][fx + u] = c


def character(p):
    img = [[CLEAR] * 64 for _ in range(64)]
    skin, hair, eyes = rgb(p["skin"]), rgb(p["hair"]), rgb(p["eyes"])
    top, top2, bottom, shoes = rgb(p["top"]), rgb(p["trim"]), rgb(p["bottom"]), rgb(p["shoes"])
    legwear = rgb(p.get("legs", p["skin"]))
    long_hair = p["long"]
    hair_dark = shade(hair, 0.8)

    def head(face, u, v, w, h):
        if face == "top":
            return hair if (u + v) % 5 else hair_dark
        if face == "bottom":
            return skin
        if face == "back":
            return hair if v % 3 else hair_dark
        if face in ("left", "right"):
            return hair if v < 5 or (long_hair and u >= 4) or (face == "right" and u == 0 and v < 7) or (face == "left" and u == 7 and v < 7) else skin
        # front: bangs, big eyes with highlight, blush, small mouth
        if v < 2 or (v == 2 and u not in (2, 5)) or (v == 3 and u in (0, 7)):
            return hair_dark if (u + v) % 3 == 0 else hair
        if v == 4 and u in (1, 2, 5, 6):
            return shade(eyes, 0.6)
        if v == 5 and u in (1, 6):
            return eyes
        if v == 5 and u in (2, 5):
            return (255, 255, 255, 255)
        if v == 6 and u in (0, 7):
            return shade((245, 160, 170, 255), 1.0)
        if v == 7 and u in (3, 4):
            return shade(skin, 0.78)
        return skin

    def hat(face, u, v, w, h):
        if face == "top":
            return None
        if face == "front":
            if p.get("accessory") and v == 0 and u in (5, 6):
                return rgb(p["accessory"])
            return hair if v == 0 else None
        if face == "bottom":
            return None
        if face == "back":
            return hair_dark if long_hair and v >= 4 and u % 2 == 0 else (hair if long_hair and v >= 4 else None)
        return hair if long_hair and v >= 5 and (u >= 3 if face == "right" else u <= 4) else None

    def body(face, u, v, w, h):
        if face in ("top", "bottom"):
            return top
        if v >= 10:
            return bottom
        if face == "front":
            if v == 0 and u in (3, 4):
                return skin
            if v <= 1 and u in (2, 5):
                return top2
            if v == 7:
                return top2
            if u in (3, 4) and v > 1 and v % 2 == 0:
                return shade(top2, 0.9)
        return top if v % 4 else shade(top, 0.92)

    def jacket(face, u, v, w, h):
        if face == "back" and long_hair and v < 5:
            return hair if u % 3 else hair_dark
        if p.get("skirt") and v >= 9 and face not in ("top", "bottom"):
            return bottom if v < 11 else shade(bottom, 0.85)
        if p.get("cape") and face == "back":
            return rgb(p["cape"])
        return None

    def arm(face, u, v, w, h):
        sleeve = p.get("sleeve", 12)
        if face == "top":
            return top
        if face == "bottom" or v >= sleeve:
            return skin
        if v == sleeve - 1:
            return top2
        return top

    def leg(face, u, v, w, h):
        if face == "top":
            return bottom
        if v >= 10 or face == "bottom":
            return shoes if v < 11 or face == "bottom" else shade(shoes, 0.8)
        if p.get("skirt"):
            return legwear if v >= 3 else bottom
        return bottom if v % 5 else shade(bottom, 0.9)

    box(img, 0, 0, 8, 8, 8, head)
    box(img, 32, 0, 8, 8, 8, hat)
    box(img, 16, 16, 8, 12, 4, body)
    box(img, 16, 32, 8, 12, 4, jacket)
    box(img, 40, 16, 4, 12, 4, arm)
    box(img, 32, 48, 4, 12, 4, arm)
    box(img, 0, 16, 4, 12, 4, leg)
    box(img, 16, 48, 4, 12, 4, leg)
    return img


# Original palettes. "festival" variants wear yukata-style colours with a sash.
CHARACTERS = {
    "hana": dict(skin=0xF6D7C3, hair=0xF29CC0, eyes=0x3FA35B, top=0xFFFFFF, trim=0xE86A9A, bottom=0xE86A9A,
                 shoes=0x6B3A2A, legs=0xFFFFFF, long=True, skirt=True, accessory=0xFFE066, sleeve=6),
    "rin": dict(skin=0xF0C8A8, hair=0xD9542B, eyes=0x8A4B1F, top=0x7A4A2A, trim=0x3A3A3A, bottom=0x4A4A4A,
                shoes=0x2A2A2A, long=False, sleeve=4),
    "yuki": dict(skin=0xFBE6DA, hair=0xDDEBFF, eyes=0x3D7DE0, top=0x3456A8, trim=0xF2D16B, bottom=0x3456A8,
                 shoes=0x1E2E5A, legs=0x1E2E5A, long=True, skirt=True, cape=0x24407E, accessory=0x9FD8FF),
    "mika": dict(skin=0xF3D2B6, hair=0x8B5A2B, eyes=0x2E8B57, top=0xFFF4D6, trim=0x7CC26A, bottom=0xF0A35E,
                 shoes=0x8B5A2B, legs=0xFFFFFF, long=True, skirt=True, sleeve=5, accessory=0xFF7A7A),
    "sora": dict(skin=0xEFC39F, hair=0xF2CF4A, eyes=0x2F80C2, top=0x5E7D3A, trim=0xC9A36A, bottom=0x7B5B3A,
                 shoes=0x4A3020, long=False, sleeve=8),
    "akari": dict(skin=0xF2CDB2, hair=0x1E1A22, eyes=0xC0302E, top=0xFFFFFF, trim=0xC0302E, bottom=0xA82222,
                  shoes=0x2A1A1A, legs=0x222222, long=True, skirt=True),
    "kaito": dict(skin=0xE8BE9A, hair=0x23355E, eyes=0x2A9D8F, top=0x2A6F77, trim=0xE0C080, bottom=0x3B4A5A,
                  shoes=0x3A2A1A, long=False, sleeve=10),
}
FESTIVAL = {
    "hana": dict(top=0xF7B5D0, trim=0xC2185B, bottom=0xF7B5D0),
    "rin": dict(top=0xF08A4B, trim=0x5A2A10, bottom=0xF08A4B),
    "yuki": dict(top=0xBFD9FF, trim=0x3D7DE0, bottom=0xBFD9FF, cape=None),
    "mika": dict(top=0xB7E4A6, trim=0xF0A35E, bottom=0xB7E4A6),
    "sora": dict(top=0xFFE59A, trim=0x2F80C2, bottom=0xFFE59A),
    "akari": dict(top=0x2A2A3A, trim=0xC0302E, bottom=0x2A2A3A),
    "kaito": dict(top=0x2A4A7A, trim=0xFFFFFF, bottom=0x2A4A7A),
}


def main():
    OUT.mkdir(parents=True, exist_ok=True)
    for name, palette in CHARACTERS.items():
        png(OUT / f"{name}.png", character(palette))
        festival = {**palette, **{k: v for k, v in FESTIVAL[name].items() if v is not None},
                    "skirt": True, "sleeve": 12, "legs": palette.get("legs", palette["skin"])}
        if FESTIVAL[name].get("cape", 0) is None:
            festival.pop("cape", None)
        png(OUT / f"{name}_festival.png", character(festival))
    files = sorted(OUT.glob("*.png"))
    assert len(files) == 2 * len(CHARACTERS), files
    for f in files:
        b = f.read_bytes()
        assert b[:8] == b"\x89PNG\r\n\x1a\n" and struct.unpack(">II", b[16:24]) == (64, 64), f
    print(f"wrote {len(files)} skins to {OUT}")


if __name__ == "__main__":
    main()
