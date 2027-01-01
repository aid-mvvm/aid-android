#!/usr/bin/env python3
"""Write a demo media manifest for Android captures."""

import argparse
import hashlib
import json
import re
import struct
import subprocess
import sys
from pathlib import Path

COMMIT_RE = re.compile(r"^[0-9a-f]{40}$")


def _fail(message: str) -> None:
    raise SystemExit(f"error: {message}")


def _sha256(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def _png_dimensions(path: Path) -> tuple[int, int]:
    with path.open("rb") as handle:
        header = handle.read(24)
    if len(header) < 24 or header[:8] != b"\x89PNG\r\n\x1a\n" or header[12:16] != b"IHDR":
        _fail(f"invalid PNG header: {path}")
    width, height = struct.unpack(">II", header[16:24])
    if width <= 0 or height <= 0:
        _fail(f"invalid PNG dimensions: {path}")
    return width, height


def _check_commit(value: str, where: str) -> str:
    if not COMMIT_RE.match(value):
        _fail(f"{where} must be 40 lowercase hex characters")
    return value


def _default_framework_commit() -> str:
    candidates = [
        Path(".generated/sample-bindings/framework-commit"),
        Path(__file__).resolve().parents[1] / ".generated" / "sample-bindings" / "framework-commit",
    ]
    for candidate in candidates:
        if candidate.is_file():
            return candidate.read_text(encoding="utf-8").strip()
    _fail("framework commit not provided and .generated/sample-bindings/framework-commit not found")


def _default_capturing_commit() -> str:
    try:
        result = subprocess.run(
            ["git", "rev-parse", "HEAD"],
            check=True,
            capture_output=True,
            text=True,
        )
    except (OSError, subprocess.CalledProcessError) as exc:
        _fail(f"cannot determine capturing commit: {exc}")
    return result.stdout.strip()


def main(argv: list[str] | None = None) -> int:
    parser = argparse.ArgumentParser(description="Write a demo media manifest.")
    parser.add_argument("--tour", required=True)
    parser.add_argument("--media-dir", required=True)
    parser.add_argument("--framework-commit", default=None)
    parser.add_argument("--capturing-commit", default=None)
    parser.add_argument("--platform", default="android")
    parser.add_argument("--video-duration", type=float, required=True)
    parser.add_argument("--video-width", type=int, required=True)
    parser.add_argument("--video-height", type=int, required=True)
    args = parser.parse_args(argv)

    if args.platform != "android":
        _fail("--platform must be android")

    tour_path = Path(args.tour)
    media_dir = Path(args.media_dir)
    if not tour_path.is_file():
        _fail(f"tour not found: {tour_path}")
    if not media_dir.is_dir():
        _fail(f"media directory not found: {media_dir}")

    try:
        tour = json.loads(tour_path.read_text(encoding="utf-8"))
    except json.JSONDecodeError as exc:
        _fail(f"invalid tour JSON: {exc}")

    framework_commit = _check_commit(
        args.framework_commit or _default_framework_commit(), "framework_commit"
    )
    capturing_commit = _check_commit(
        args.capturing_commit or _default_capturing_commit(), "capturing_repository_commit"
    )
    if not 20 <= args.video_duration <= 40:
        _fail("video duration must be between 20 and 40 seconds inclusive")
    if args.video_width <= 0 or args.video_height <= 0:
        _fail("video width and height must be positive integers")

    screenshots: list[dict[str, object]] = []
    for scene in tour.get("scenes", []):
        if "android" not in scene.get("platforms", []):
            continue
        for checkpoint in scene.get("checkpoints", []):
            checkpoint_id = checkpoint["id"]
            caption = checkpoint.get("caption", "")
            entry: dict[str, object] = {
                "platform": "android",
                "scene_id": scene["id"],
                "checkpoint_id": checkpoint_id,
            }
            for theme in ("light", "dark"):
                filename = f"android-{scene['id']}-{checkpoint_id}-{theme}.png"
                path = media_dir / filename
                if not path.is_file():
                    _fail(f"missing screenshot: {filename}")
                width, height = _png_dimensions(path)
                entry[theme] = {
                    "theme": theme,
                    "filename": filename,
                    "alt_text": caption,
                    "width": width,
                    "height": height,
                    "sha256": _sha256(path),
                }
            screenshots.append(entry)

    video_path = media_dir / "android-demo-tour.mp4"
    if not video_path.is_file():
        _fail("missing video: android-demo-tour.mp4")

    manifest: dict[str, object] = {
        "manifest_version": 1,
        "tour_version": tour["tour_version"],
        "framework_commit": framework_commit,
        "capturing_repository_commit": capturing_commit,
        "screenshots": screenshots,
        "videos": [
            {
                "platform": "android",
                "theme": "light",
                "filename": "android-demo-tour.mp4",
                "caption": "Demo tour on Android.",
                "width": args.video_width,
                "height": args.video_height,
                "duration_seconds": args.video_duration,
                "sha256": _sha256(video_path),
            }
        ],
    }

    (media_dir / "manifest.json").write_text(
        json.dumps(manifest, indent=2) + "\n", encoding="utf-8"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
