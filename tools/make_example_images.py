#!/usr/bin/env python3
"""Generates the placeholder PNGs of examples/project/images with the standard library only (no Pillow).

Usage: python3 tools/make_example_images.py [output-dir]
The output is deterministic: same script, same bytes.
"""
import struct
import sys
import zlib
from pathlib import Path


def png(width, height, pixels):
    """pixels: list of rows, each a list of (r, g, b, a)."""
    raw = bytearray()
    for row in pixels:
        raw.append(0)  # filter type none
        for r, g, b, a in row:
            raw += bytes((r, g, b, a))

    def chunk(tag, data):
        body = tag + data
        return struct.pack(">I", len(data)) + body + struct.pack(">I", zlib.crc32(body) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 6, 0, 0, 0)
    compressor = zlib.compressobj(9, zlib.DEFLATED, 15, 9, zlib.Z_DEFAULT_STRATEGY)
    idat = compressor.compress(bytes(raw)) + compressor.flush()
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", idat) + chunk(b"IEND", b"")


def solid(width, height, color):
    return [[color] * width for _ in range(height)]


def bordered(width, height, fill, border, radius=1):
    rows = solid(width, height, fill)
    for y in range(height):
        for x in range(width):
            edge = x < radius or y < radius or x >= width - radius or y >= height - radius
            corner = (x in (0, width - 1)) and (y in (0, height - 1))
            if corner:
                rows[y][x] = (0, 0, 0, 0)
            elif edge:
                rows[y][x] = border
    return rows


def spinner(size, frames):
    rows = []
    cx = cy = (size - 1) / 2
    for f in range(frames):
        for y in range(size):
            row = []
            for x in range(size):
                dx, dy = x - cx, y - cy
                d2 = dx * dx + dy * dy
                ring = (size * 0.22) ** 2 <= d2 <= (size * 0.42) ** 2
                if not ring:
                    row.append((0, 0, 0, 0))
                    continue
                import math
                angle = (math.atan2(dy, dx) + math.pi) / (2 * math.pi)
                phase = (angle - f / frames) % 1.0
                alpha = int(255 * (1.0 - phase))
                row.append((120, 170, 255, max(40, alpha)))
            rows.append(row)
    return rows


def cursor(size):
    rows = solid(size, size, (0, 0, 0, 0))
    for y in range(size):
        for x in range(size):
            if x <= y and x + y < size + 1 and y < size - 1:
                rows[y][x] = (255, 255, 255, 255)
            if (x == y or x == 0 or (x + y == size)) and x <= y:
                rows[y][x] = (20, 20, 20, 255)
    return rows


def logo(width, height):
    rows = solid(width, height, (0, 0, 0, 0))
    for y in range(height):
        for x in range(width):
            bar = (x // 8) % 2 == 0 and 4 <= y < height - 4
            if bar:
                shade = 200 + (x // 8) * 6
                rows[y][x] = (min(255, shade), 120 + (y * 4) % 100, 90, 255)
    return rows


def main(out):
    out.mkdir(parents=True, exist_ok=True)
    files = {
        "panel_bg.png": png(160, 90, bordered(160, 90, (30, 34, 44, 255), (70, 78, 96, 255), 2)),
        "logo.png": png(64, 24, logo(64, 24)),
        "btn_normal.png": png(96, 20, bordered(96, 20, (190, 196, 210, 255), (90, 96, 112, 255))),
        "btn_hover.png": png(96, 20, bordered(96, 20, (220, 226, 240, 255), (60, 110, 230, 255))),
        "btn_pressed.png": png(96, 20, bordered(96, 20, (140, 146, 160, 255), (40, 44, 56, 255))),
        "cursor.png": png(8, 8, cursor(8)),
        "spinner.png": png(16, 128, spinner(16, 8)),
        "dot.png": png(1, 1, solid(1, 1, (255, 255, 255, 255))),
    }
    for name, data in files.items():
        (out / name).write_bytes(data)
        print(f"{name}: {len(data)} bytes")


if __name__ == "__main__":
    target = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent / "examples/project/images"
    main(target)
