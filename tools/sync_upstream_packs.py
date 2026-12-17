#!/usr/bin/env python3
"""Download and convert upstream PC GameSub packs into Android-ready base packs.

Sources raw GameSub data from liusihang/Veyra-LocalizationPlus (or a local/mirror
directory/archive) and converts `radio`, `music`, `npc` into:
  resources/apk_assets/packs/{radio,music,npc}/
without tracking any binary pack files in Git.
"""
from __future__ import annotations

import argparse
import re
import shutil
import subprocess
import sys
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


def is_gamesub_root(root: Path) -> bool:
    return (
        (root / "radio" / "postings.index.json").is_file()
        and (root / "music" / "postings.index.json").is_file()
        and (root / "npc" / "npc.postings.index.json").is_file()
    )


def find_gamesub_root(root: Path) -> Path | None:
    if is_gamesub_root(root):
        return root
    for candidate in root.rglob("postings.index.json"):
        parent = candidate.parent.parent
        if is_gamesub_root(parent):
            return parent
    return None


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
                if pct >= last_pct + 10:
                    last_pct = pct
                    print(f"[sync] Downloading {dest.name}: {pct}% ({downloaded // (1024 * 1024)} MB)", flush=True)
    tmp.replace(dest)


def list_release_assets_web(repo: str) -> list[str]:
    req = urllib.request.Request(
        f"https://github.com/{repo}/releases/latest",
        headers={"User-Agent": "Mozilla/5.0"},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        final_url = resp.url
    tag = final_url.rstrip("/").split("/")[-1]
    ea_url = f"https://github.com/{repo}/releases/expanded_assets/{tag}"
    ea_req = urllib.request.Request(ea_url, headers={"User-Agent": "Mozilla/5.0"})
    with urllib.request.urlopen(ea_req, timeout=30) as ea_resp:
        html = ea_resp.read().decode("utf-8", "ignore")
    links = re.findall(r'href="([^"]*/releases/download/[^"]+)"', html)
    urls: list[str] = []
    for href in links:
        full = href if href.startswith("http") else f"https://github.com{href}"
        if full not in urls:
            urls.append(full)
    return urls


def pick_upstream_urls(repos: list[str]) -> list[str]:
    for repo in repos:
        try:
            urls = list_release_assets_web(repo)
        except (urllib.error.URLError, TimeoutError) as exc:
            print(f"[sync] Failed to query {repo} releases: {exc}", file=sys.stderr)
            continue
        if not urls:
            continue
        # 1. Prefer Full-Subtitles split zip (.zip.001, .zip.002, ...) or single .zip
        full_split = sorted(u for u in urls if re.search(r"Full-Subtitles\.zip\.\d+$", u, re.IGNORECASE))
        if full_split:
            return full_split
        full_single = [u for u in urls if re.search(r"Full-Subtitles\.zip$", u, re.IGNORECASE)]
        if full_single:
            return [full_single[0]]
        # 2. Fallback to RadioSub portable split/single zip
        radio_split = sorted(u for u in urls if re.search(r"RadioSub\.zip\.\d+$", u, re.IGNORECASE))
        if radio_split:
            return radio_split
        radio_single = [u for u in urls if re.search(r"RadioSub.*\.zip$", u, re.IGNORECASE)]
        if radio_single:
            return [radio_single[0]]
    return []


def extract_archive(archive: Path, dest: Path) -> None:
    if dest.exists():
        shutil.rmtree(dest)
    dest.mkdir(parents=True, exist_ok=True)
    if archive.suffix.lower() == ".zip":
        with zipfile.ZipFile(archive, "r") as zf:
            zf.extractall(dest)
        return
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
    ap.add_argument("--keep-cache", action="store_true", help="Keep downloaded archive cache after conversion")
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
            urls = [args.archive_url] if args.archive_url else pick_upstream_urls(DEFAULT_REPOS)
            if not urls:
                raise RuntimeError(
                    "Unable to locate an upstream GameSub archive from GitHub releases. "
                    "Pass --source-dir <GameSub_dir> or --archive-url <url>."
                )
            downloaded_parts: list[Path] = []
            for url in urls:
                name = Path(url).name or "upstream.zip"
                part_path = CACHE_DIR / name
                if args.force or not part_path.exists():
                    print(f"[sync] Downloading {url}")
                    download_file(url, part_path)
                downloaded_parts.append(part_path)

            if len(downloaded_parts) == 1 and not re.search(r"\.\d+$", downloaded_parts[0].name):
                archive_path = downloaded_parts[0]
            else:
                merged_name = re.sub(r"\.\d+$", "", downloaded_parts[0].name)
                if not merged_name.lower().endswith(".zip"):
                    merged_name += ".zip"
                archive_path = CACHE_DIR / merged_name
                if args.force or not archive_path.exists():
                    print(f"[sync] Joining {len(downloaded_parts)} parts -> {archive_path.name}")
                    tmp_merged = archive_path.with_suffix(".zip.part")
                    with tmp_merged.open("wb") as out:
                        for part in downloaded_parts:
                            with part.open("rb") as inp:
                                shutil.copyfileobj(inp, out, 1024 * 1024)
                    tmp_merged.replace(archive_path)

            print(f"[sync] Extracting {archive_path.name}...")
            extract_archive(archive_path, cached_root)
            gamesub_dir = find_gamesub_root(cached_root)
            if gamesub_dir is None:
                raise FileNotFoundError(f"Downloaded archive {archive_path.name} does not contain GameSub packs")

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
    if args.source_dir is None and not args.keep_cache and CACHE_DIR.exists():
        print(f"[sync] Cleaning temporary cache {CACHE_DIR}")
        shutil.rmtree(CACHE_DIR, ignore_errors=True)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
