#!/usr/bin/env python3
"""Download and convert upstream PC GameSub packs into Android-ready base packs.

Sources raw GameSub data from liusihang/Veyra-LocalizationPlus (or a local/mirror
directory/archive) and converts `radio`, `music`, `npc` into:
  resources/apk_assets/packs/{radio,music,npc}/
without tracking any binary pack files in Git.
"""
from __future__ import annotations

import argparse
import json
import os
import shutil
import subprocess
import sys
import tempfile
import urllib.error
import urllib.request
import zipfile
from pathlib import Path

ROOT_DIR = Path(__file__).resolve().parent.parent
DEFAULT_OUT_DIR = ROOT_DIR / "resources" / "apk_assets" / "packs"
CACHE_DIR = ROOT_DIR / "resources" / "upstream_cache"
DEFAULT_REPOS = [
    "liusihang/Veyra-LocalizationPlus",
    "Likely7/Veyra-NRVideo",
]
BASE_KINDS = ("radio", "music", "npc")
REQUIRED_FILES = ("fp_index.bin", "subtitles.sqlite", "manifest.json")


def is_base_ready(out_dir: Path) -> bool:
    for kind in BASE_KINDS:
        d = out_dir / kind
        if not all((d / f).is_file() and (d / f).stat().st_size > 0 for f in REQUIRED_FILES):
            return False
    return True


def find_gamesub_root(root: Path) -> Path | None:
    if all((root / k / "unified.postings.index.json").is_file() for k in BASE_KINDS):
        return root
    for candidate in root.rglob("unified.postings.index.json"):
        parent = candidate.parent.parent
        if all((parent / k / "unified.postings.index.json").is_file() for k in BASE_KINDS):
            return parent
    return None


def http_json(url: str) -> dict | list:
    req = urllib.request.Request(
        url,
        headers={
            "Accept": "application/vnd.github+json",
            "User-Agent": "EchoSub-PackSync/1.0",
        },
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return json.loads(resp.read().decode("utf-8"))


def download_file(url: str, dest: Path) -> None:
    dest.parent.mkdir(parents=True, exist_ok=True)
    tmp = dest.with_suffix(dest.suffix + ".part")
    req = urllib.request.Request(url, headers={"User-Agent": "EchoSub-PackSync/1.0"})
    with urllib.request.urlopen(req, timeout=120) as resp, tmp.open("wb") as out:
        total = int(resp.headers.get("Content-Length") or 0)
        downloaded = 0
        last_pct = -1
        while True:
            chunk = resp.read(1024 * 256)
            if not chunk:
                break
            out.write(chunk)
            downloaded += len(chunk)
            if total > 0:
                pct = int(downloaded * 100 / total)
                if pct >= last_pct + 5:
                    last_pct = pct
                    print(f"Downloading {dest.name}: {pct}% ({downloaded // (1024 * 1024)} MB)", flush=True)
    tmp.replace(dest)


def pick_upstream_asset(repos: list[str]) -> tuple[str, str] | None:
    for repo in repos:
        try:
            releases = http_json(f"https://api.github.com/repos/{repo}/releases?per_page=5")
        except (urllib.error.URLError, TimeoutError) as exc:
            print(f"[sync] Failed to query {repo} releases: {exc}", file=sys.stderr)
            continue
        if not isinstance(releases, list):
            continue
        for rel in releases:
            assets = rel.get("assets") or []
            # Prefer GameSub / RadioSub / Full archives
            ranked = sorted(
                (a for a in assets if a.get("name", "").lower().endswith((".zip", ".7z"))),
                key=lambda a: (
                    0 if "gamesub" in a["name"].lower() else 1,
                    0 if "radio" in a["name"].lower() else 1,
                    a.get("size", 0),
                ),
            )
            if ranked:
                return ranked[0]["browser_download_url"], ranked[0]["name"]
    return None


def extract_archive(archive: Path, dest: Path) -> None:
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)
    if archive.suffix.lower() == ".zip":
        with zipfile.ZipFile(archive, "r") as zf:
            zf.extractall(dest)
        return
    # Fallback to 7z if available on Windows/Linux
    seven_zip = shutil.which("7z") or r"C:\Program Files\7-Zip\7z.exe"
    if Path(seven_zip).exists() or shutil.which("7z"):
        subprocess.run([str(seven_zip), "x", str(archive), f"-o{dest}", "-y"], check=True)
        return
    raise RuntimeError(f"Unsupported archive format without 7z installed: {archive.name}")


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--source-dir", type=Path, default=None, help="Local GameSub directory (skip download)")
    ap.add_argument("--archive-url", type=str, default=None, help="Direct URL to upstream GameSub archive")
    ap.add_argument("--out-dir", type=Path, default=DEFAULT_OUT_DIR)
    ap.add_argument("--with-police", action="store_true", help="Also build resources/police_pack.zip")
    ap.add_argument("--force", action="store_true", help="Re-download/re-convert even if packs exist")
    args = ap.parse_args()

    if not args.force and not args.with_police and is_base_ready(args.out_dir):
        print(f"[sync] Base packs already present at {args.out_dir}")
        return 0

    gamesub_dir: Path | None = None
    if args.source_dir is not None:
        gamesub_dir = find_gamesub_root(args.source_dir)
        if gamesub_dir is None:
            raise FileNotFoundError(f"Could not find GameSub radio/music/npc under {args.source_dir}")
    else:
        cached_root = CACHE_DIR / "extracted"
        gamesub_dir = find_gamesub_root(cached_root) if cached_root.exists() and not args.force else None
        if gamesub_dir is None:
            if args.archive_url:
                url, name = args.archive_url, Path(args.archive_url).name or "upstream.zip"
            else:
                picked = pick_upstream_asset(DEFAULT_REPOS)
                if picked is None:
                    raise RuntimeError(
                        "Unable to locate an upstream GameSub archive from GitHub releases. "
                        "Pass --source-dir <GameSub_dir> or --archive-url <url>."
                    )
                url, name = picked
            archive_path = CACHE_DIR / name
            if args.force or not archive_path.exists():
                print(f"[sync] Downloading upstream pack from {url}")
                download_file(url, archive_path)
            print(f"[sync] Extracting {archive_path.name}...")
            extract_archive(archive_path, cached_root)
            gamesub_dir = find_gamesub_root(cached_root)
            if gamesub_dir is None:
                raise FileNotFoundError(f"Downloaded archive {name} does not contain GameSub packs")

    print(f"[sync] Converting base packs from {gamesub_dir} -> {args.out_dir}")
    args.out_dir.mkdir(parents=True, exist_ok=True)
    subprocess.run(
        [sys.executable, str(ROOT_DIR / "tools" / "import_gamesub_pack.py"), str(gamesub_dir), str(args.out_dir)],
        check=True,
    )

    if args.with_police:
        police_out = ROOT_DIR / "resources"
        print(f"[sync] Building police_pack.zip in {police_out}")
        subprocess.run(
            [sys.executable, str(ROOT_DIR / "tools" / "build_police_pack.py"), str(gamesub_dir), str(police_out)],
            check=True,
        )
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
