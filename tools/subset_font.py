#!/usr/bin/env python3
"""Subset NotoSansSC.ttf for EchoSub TV while preserving the variable `wght` axis.

Collects:
  - Every character from bundled SQLite subtitle databases (radio, music, npc, police if present)
  - Every character from app/src/tv sources and assets (UI labels, station names, JSON maps)
  - Full ASCII, Latin-1 Supplement (accented Spanish/French/Portuguese lyrics), common punctuation,
    CJK symbols, fullwidth forms, and all 6,763 GB2312 simplified Chinese characters.
"""

from __future__ import annotations

import argparse
import sqlite3
from pathlib import Path

from fontTools.subset import Options, Subsetter, load_font, save_font


def collect_gb2312_chars() -> set[str]:
    chars: set[str] = set()
    # GB2312 zones 0xA1..0xF7, positions 0xA1..0xFE
    for lead in range(0xA1, 0xF8):
        for trail in range(0xA1, 0xFF):
            try:
                ch = bytes([lead, trail]).decode("gb2312")
                if len(ch) == 1:
                    chars.add(ch)
            except UnicodeDecodeError:
                pass
    return chars


def collect_sqlite_chars(packs_dir: Path) -> set[str]:
    chars: set[str] = set()
    if not packs_dir.is_dir():
        return chars
    for db_path in packs_dir.rglob("subtitles.sqlite"):
        conn = sqlite3.connect(str(db_path))
        try:
            cur = conn.cursor()
            tables = {row[0] for row in cur.execute("SELECT name FROM sqlite_master WHERE type='table'")}
            if "cue" in tables:
                for row in cur.execute("SELECT src, zh, speaker FROM cue"):
                    for col in row:
                        if col:
                            chars.update(col)
            if "tracks" in tables:
                cols = [r[1] for r in cur.execute("PRAGMA table_info(tracks)")]
                text_cols = [c for c in ("title", "station_zh", "station_en") if c in cols]
                if text_cols:
                    for row in cur.execute(f"SELECT {', '.join(text_cols)} FROM tracks"):
                        for col in row:
                            if col:
                                chars.update(col)
        finally:
            conn.close()
    return chars


def collect_source_chars(tv_src_dir: Path) -> set[str]:
    chars: set[str] = set()
    if not tv_src_dir.is_dir():
        return chars
    exts = {".kt", ".java", ".xml", ".json"}
    for path in tv_src_dir.rglob("*"):
        if path.is_file() and path.suffix.lower() in exts:
            try:
                chars.update(path.read_text(encoding="utf-8", errors="ignore"))
            except OSError:
                pass
    return chars


def collect_base_ranges() -> set[str]:
    chars: set[str] = set()
    ranges = [
        (0x0020, 0x007E),  # ASCII printable
        (0x00A0, 0x00FF),  # Latin-1 Supplement
        (0x0100, 0x017F),  # Latin Extended-A
        (0x2000, 0x206F),  # General Punctuation
        (0x3000, 0x303F),  # CJK Symbols & Punctuation
        (0xFF00, 0xFFEF),  # Halfwidth & Fullwidth Forms
    ]
    for lo, hi in ranges:
        for cp in range(lo, hi + 1):
            chars.add(chr(cp))
    chars.update("♪♫★☆●○■□▲△◆◇█░·—–…‘’“”•")
    return chars


def subset_font(input_ttf: Path, output_ttf: Path, repo_root: Path) -> None:
    chars = set()
    chars.update(collect_base_ranges())
    chars.update(collect_gb2312_chars())
    chars.update(collect_sqlite_chars(repo_root / "resources" / "apk_assets" / "packs"))
    chars.update(collect_source_chars(repo_root / "app" / "src" / "tv"))
    unicodes = sorted({ord(c) for c in chars if ord(c) >= 0x20})

    orig_size = input_ttf.stat().st_size
    options = Options()
    options.layout_features = ["*"]
    options.name_IDs = ["*"]
    options.name_legacy = True
    options.name_languages = ["*"]
    options.hinting = False
    options.desubroutinize = False

    font = load_font(str(input_ttf), options)
    subsetter = Subsetter(options=options)
    subsetter.populate(unicodes=unicodes)
    subsetter.subset(font)

    has_fvar = "fvar" in font
    glyph_count = len(font.getGlyphOrder())
    tmp_out = output_ttf.with_suffix(".subset.tmp.ttf")
    save_font(font, str(tmp_out), options)
    font.close()

    new_size = tmp_out.stat().st_size
    tmp_out.replace(output_ttf)
    print(
        f"Subset complete: {orig_size / 1_048_576:.2f} MB -> {new_size / 1_048_576:.2f} MB "
        f"({(1.0 - new_size / orig_size) * 100:.1f}% smaller), "
        f"unicodes={len(unicodes)}, glyphs={glyph_count}, fvar={has_fvar}"
    )


def main() -> None:
    repo_root = Path(__file__).resolve().parent.parent
    default_font = repo_root / "app" / "src" / "tv" / "assets" / "fonts" / "NotoSansSC.ttf"
    parser = argparse.ArgumentParser(description="Subset NotoSansSC.ttf for EchoSub TV")
    parser.add_argument("--input", type=Path, default=default_font)
    parser.add_argument("--output", type=Path, default=default_font)
    args = parser.parse_args()
    subset_font(args.input, args.output, repo_root)


if __name__ == "__main__":
    main()
