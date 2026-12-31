#!/usr/bin/env python3
"""Generate synthetic CBZ fixtures for InkCurl reader performance baselines.

Pages are generated locally (numbered colour fields). No published manga,
comic, or magazine art is downloaded or copied.
"""

from __future__ import annotations

import argparse
import struct
import zipfile
import zlib
from pathlib import Path

PAGED_TITLE = "InkCurlPerf Paged Sample"
WEBTOON_TITLE = "InkCurlPerf Webtoon Sample"
CHAPTER = "Chapter 01"


def png_rgb(width: int, height: int, rgb: tuple[int, int, int], label: str) -> bytes:
    r, g, b = rgb
    raw = bytearray()
    # Draw a simple numbered band so pages are visually distinct without fonts.
    band_top = height // 3
    band_bottom = band_top + max(24, height // 20)
    marker = sum(ord(ch) for ch in label) % 200 + 20
    for y in range(height):
        raw.append(0)  # filter type None
        in_band = band_top <= y < band_bottom
        for x in range(width):
            if in_band and (x // 16) % 2 == 0:
                raw.extend((marker, 255 - marker, 80))
            else:
                raw.extend((r, g, b))
    compressed = zlib.compress(bytes(raw), 9)

    def chunk(tag: bytes, data: bytes) -> bytes:
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    ihdr = struct.pack(">IIBBBBB", width, height, 8, 2, 0, 0, 0)
    return b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", ihdr) + chunk(b"IDAT", compressed) + chunk(b"IEND", b"")


def write_cbz(path: Path, pages: list[tuple[str, bytes]], comicinfo: str) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with zipfile.ZipFile(path, "w", compression=zipfile.ZIP_DEFLATED) as archive:
        archive.writestr("ComicInfo.xml", comicinfo)
        for name, data in pages:
            archive.writestr(name, data)


def comicinfo(title: str, pages: int) -> str:
    return (
        '<?xml version="1.0"?>\n'
        "<ComicInfo>\n"
        f"  <Title>{title}</Title>\n"
        f"  <Series>{title}</Series>\n"
        "  <Number>1</Number>\n"
        f"  <PageCount>{pages}</PageCount>\n"
        "  <Notes>Synthetic InkCurl reader-perf fixture. Not a published work.</Notes>\n"
        "</ComicInfo>\n"
    )


def generate(out_dir: Path) -> None:
    local = out_dir / "local"
    paged_pages = []
    for index in range(1, 25):
        colour = (40 + (index * 7) % 180, 50, 90 + (index * 5) % 140)
        paged_pages.append((f"{index:03d}.png", png_rgb(800, 1200, colour, f"P{index}")))
    write_cbz(
        local / PAGED_TITLE / f"{CHAPTER}.cbz",
        paged_pages,
        comicinfo(PAGED_TITLE, 24),
    )
    (local / PAGED_TITLE / "cover.png").write_bytes(png_rgb(400, 600, (90, 40, 40), "cover-paged"))

    webtoon_pages = []
    for index in range(1, 13):
        colour = (30, 80 + (index * 9) % 140, 70 + (index * 11) % 140)
        webtoon_pages.append((f"{index:03d}.png", png_rgb(800, 2400, colour, f"W{index}")))
    write_cbz(
        local / WEBTOON_TITLE / f"{CHAPTER}.cbz",
        webtoon_pages,
        comicinfo(WEBTOON_TITLE, 12),
    )
    (local / WEBTOON_TITLE / "cover.png").write_bytes(png_rgb(400, 600, (40, 70, 90), "cover-webtoon"))

    readme = out_dir / "README.txt"
    readme.write_text(
        "Synthetic InkCurl reader-perf fixtures.\n"
        "Copy the local/ folder into the app storage directory chosen at onboarding.\n"
        "Titles: InkCurlPerf Paged Sample, InkCurlPerf Webtoon Sample.\n",
        encoding="utf-8",
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--out",
        default="tools/reader-perf/fixtures",
        help="Output directory (gitignored generated content)",
    )
    args = parser.parse_args()
    out_dir = Path(args.out)
    generate(out_dir)
    print(f"Wrote synthetic fixtures under {out_dir.resolve()}")


if __name__ == "__main__":
    main()
