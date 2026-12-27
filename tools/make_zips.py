#!/usr/bin/env python3
"""Zips as other tools make them, to try Kamiro with: tools/make_zips.py folder. Needs 7zz (Homebrew) for the locked one.

Trip: names in UTF-8, folders, a picture, a zip inside. Old: names in code page 850, as Windows made them.
Locked: AES, password "kamiro". Broken: one good file and one damaged. Trap: a file that would land outside. Many: 10,000 files.
"""
import os
import struct
import subprocess
import sys
import tempfile
import zipfile
import zlib


class Dos(zipfile.ZipInfo):
    """A name written the old way, without saying in which alphabet."""

    def _encodeFilenameFlags(self):
        return self.filename.encode("cp850"), self.flag_bits & ~0x800


def png(wide, high):
    rows = b"".join(b"\0" + bytes(v for x in range(wide) for v in (90 + x * 120 // wide, 80, 200 - y * 100 // high)) for y in range(high))
    part = lambda kind, data: struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    return b"\x89PNG\r\n\x1a\n" + part(b"IHDR", struct.pack(">IIBBBBB", wide, high, 8, 2, 0, 0, 0)) + part(b"IDAT", zlib.compress(rows)) + part(b"IEND", b"")


def make(folder):
    folder = os.path.abspath(folder)
    at = lambda name: os.path.join(folder, name)
    day = (2026, 7, 14, 10, 30, 0)
    entry = lambda name, kind=zipfile.ZipInfo: kind(name, day)

    with zipfile.ZipFile(at("inner.tmp"), "w") as inner:
        inner.writestr(entry("Deep.txt"), "deep\n")
    with zipfile.ZipFile(at("Trip.zip"), "w", zipfile.ZIP_DEFLATED) as trip:
        trip.writestr(entry("Été à Québec/"), "")
        for n in range(1, 5):
            trip.writestr(entry(f"Été à Québec/Photo {n}.png"), png(600 + 60 * n, 500))
        trip.writestr(entry("Été à Québec/Plans/Route.txt"), "Montréal, Québec, Tadoussac\n")
        trip.write(at("inner.tmp"), "Inner.zip")
        trip.writestr(entry("Read me.txt"), "Hello from the zip\n")
        trip.writestr(entry("__MACOSX/._Read me.txt"), "a note only macOS reads")
    os.remove(at("inner.tmp"))
    with zipfile.ZipFile(at("Old.zip"), "w") as old:
        old.writestr(entry("Été.txt", Dos), "old\n")
    with zipfile.ZipFile(at("Broken.zip"), "w") as broken:
        broken.writestr(entry("Good.txt"), "good\n")
        broken.writestr(entry("Bad.txt"), "these bytes change\n")
    with open(at("Broken.zip"), "r+b") as file:
        data = file.read()
        file.seek(data.index(b"these bytes"))
        file.write(b"THESE")
    with zipfile.ZipFile(at("Trap.zip"), "w") as trap:
        trap.writestr(entry("Fine.txt"), "fine\n")
        trap.writestr(entry("../Outside.txt"), "outside\n")
    with zipfile.ZipFile(at("Many.zip"), "w") as many:
        for n in range(10000):
            many.writestr(entry(f"File {n:05}.txt"), "x")
    with tempfile.TemporaryDirectory() as inside:
        with open(os.path.join(inside, "Secret.txt"), "w") as file:
            file.write("secret\n")
        subprocess.run(["7zz", "a", "-tzip", "-mem=AES256", "-pkamiro", at("Locked.zip"), "Secret.txt"], cwd=inside, check=True, capture_output=True)


if __name__ == "__main__":
    os.makedirs(sys.argv[1], exist_ok=True)
    make(sys.argv[1])
