"""Writes the largest PNG image stored inside an .ico file (usage: ico_to_png.py in.ico out.png)."""
import struct
import sys

PNG_MAGIC = bytes([0x89]) + b"PNG\r\n" + bytes([0x1A, 0x0A])

data = open(sys.argv[1], "rb").read()
count = struct.unpack("<H", data[4:6])[0]
entries = [data[6 + 16 * i:22 + 16 * i] for i in range(count)]
best = max(entries, key=lambda e: e[0] or 256)
size, offset = struct.unpack("<II", best[8:16])
png = data[offset:offset + size]
assert png[:8] == PNG_MAGIC, "icon image is not a PNG"
open(sys.argv[2], "wb").write(png)
