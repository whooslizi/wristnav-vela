#!/usr/bin/env python3
"""Generate the band's arrow PNGs and app icon (stdlib only). Run: python3 band/tools/gen_icons.py"""
import math
import os
import struct
import zlib

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "src", "common")
W = 0.13  # stroke width, unit box
SS = 3    # supersampling per axis


def seg_dist(p, a, b):
    ax, ay = a
    bx, by = b
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((p[0] - ax) * dx + (p[1] - ay) * dy) / (dx * dx + dy * dy)))
    return math.hypot(p[0] - ax - t * dx, p[1] - ay - t * dy)


def in_tri(p, a, b, c):
    def s(p1, p2, p3):
        return (p1[0] - p3[0]) * (p2[1] - p3[1]) - (p2[0] - p3[0]) * (p1[1] - p3[1])
    d1, d2, d3 = s(p, a, b), s(p, b, c), s(p, c, a)
    return not ((d1 < 0 or d2 < 0 or d3 < 0) and (d1 > 0 or d2 > 0 or d3 > 0))


def arrow(points):
    """Polyline ending in an arrow head; returns shape list."""
    (x0, y0), (x1, y1) = points[-2], points[-1]
    L = math.hypot(x1 - x0, y1 - y0)
    dx, dy = (x1 - x0) / L, (y1 - y0) / L
    tip = (x1 + dx * 0.2, y1 + dy * 0.2)
    b1 = (x1 - dy * 0.17, y1 + dx * 0.17)
    b2 = (x1 + dy * 0.17, y1 - dx * 0.17)
    return [("line", points), ("tri", (tip, b1, b2))]


def arc(cx, cy, r, a0, a1, n=24):
    return [(cx + r * math.cos(math.radians(a0 + (a1 - a0) * i / n)),
             cy - r * math.sin(math.radians(a0 + (a1 - a0) * i / n))) for i in range(n + 1)]


def mirror(shapes):
    out = []
    for kind, data in shapes:
        if kind == "ring":
            cx, cy, r = data
            out.append((kind, (1 - cx, cy, r)))
        else:
            out.append((kind, [(1 - x, y) for x, y in data]))
    return out


RIGHT = {
    "right": arrow([(0.36, 0.92), (0.36, 0.48), (0.62, 0.48)]),
    "slight_right": arrow([(0.4, 0.92), (0.4, 0.56), (0.6, 0.36)]),
    "sharp_right": arrow([(0.36, 0.92), (0.36, 0.28), (0.58, 0.52)]),
    "uturn_left": arrow([(0.66, 0.92)] + arc(0.48, 0.42, 0.18, 0, 180) + [(0.30, 0.6)]),
}
ICONS = {
    "straight": arrow([(0.5, 0.92), (0.5, 0.3)]),
    "merge": [("line", [(0.22, 0.92), (0.5, 0.6)])] + arrow([(0.5, 0.92), (0.5, 0.3)]),
    "roundabout": [("ring", (0.5, 0.62, 0.19)), ("line", [(0.5, 0.95), (0.5, 0.81)])]
    + arrow([(0.5, 0.43), (0.5, 0.26)]),
    "arrive": [("line", [(0.34, 0.92), (0.34, 0.1)]), ("tri", ((0.34, 0.1), (0.78, 0.24), (0.34, 0.38)))],
}
for name, shapes in RIGHT.items():
    ICONS[name] = shapes
    flipped = name.replace("right", "LEFT").replace("left", "right").replace("LEFT", "left")
    ICONS[flipped] = mirror(shapes)


def covered(p, shapes):
    for kind, data in shapes:
        if kind == "line" and any(seg_dist(p, data[i], data[i + 1]) <= W / 2 for i in range(len(data) - 1)):
            return True
        if kind == "tri" and in_tri(p, *data):
            return True
        if kind == "ring" and abs(math.hypot(p[0] - data[0], p[1] - data[1]) - data[2]) <= W / 2:
            return True
    return False


def render(shapes, size, bg=None, scale=1.0):
    rows = []
    for y in range(size):
        row = bytearray([0])
        for x in range(size):
            hits = 0
            for sy in range(SS):
                for sx in range(SS):
                    u = ((x + (sx + 0.5) / SS) / size - 0.5) / scale + 0.5
                    v = ((y + (sy + 0.5) / SS) / size - 0.5) / scale + 0.5
                    hits += covered((u, v), shapes)
            a = hits / (SS * SS)
            if bg is None:
                row += bytes([255, 255, 255, round(a * 255)])
            else:
                inside = math.hypot((x + 0.5) / size - 0.5, (y + 0.5) / size - 0.5) <= 0.5
                r, g, b = (round(c + (255 - c) * a) for c in bg)
                row += bytes([r, g, b, 255 if inside else 0])
        rows.append(bytes(row))
    return rows


def write_png(path, rows, size):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)
    png = b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", size, size, 8, 6, 0, 0, 0))
    png += chunk(b"IDAT", zlib.compress(b"".join(rows), 9)) + chunk(b"IEND", b"")
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "wb") as f:
        f.write(png)


if __name__ == "__main__":
    for name, shapes in ICONS.items():
        write_png(os.path.join(OUT, "arrows", name + ".png"), render(shapes, 120), 120)
    write_png(os.path.join(OUT, "logo.png"), render(ICONS["right"], 192, bg=(26, 115, 232), scale=0.62), 192)
    print("wrote", len(ICONS), "arrows + logo to", os.path.normpath(OUT))
