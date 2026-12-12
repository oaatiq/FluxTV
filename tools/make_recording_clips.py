#!/usr/bin/env python3
"""Create short local HLS loops from the five CC-licensed films used in a trailer capture."""

from __future__ import annotations

import argparse
import shutil
import subprocess
from pathlib import Path

import recording_server as fixture

ROOT = Path(__file__).resolve().parents[1]
DEFAULT_OUTPUT = ROOT / "play" / "trailer" / "cache" / "hls"
START_AT = {
    "big-buck-bunny": 65,
    "llamigos": 40,
    "gran-dillama": 30,
    "llama-drama": 20,
    "elephants-dream": 240,
}


def make_clip(
    ffmpeg: str,
    output: Path,
    slug: str,
    source: str,
    seconds: int,
    segment_seconds: float,
    rebuild: bool,
) -> None:
    destination = output / slug
    manifest = destination / "index.m3u8"
    if manifest.exists() and not rebuild and len(list(destination.glob("*.ts"))) >= 3:
        print("Using existing local clip: %s" % slug)
        return
    destination.mkdir(parents=True, exist_ok=True)
    for old in destination.glob("*.ts"):
        old.unlink()
    start = START_AT[slug]
    command = [
        ffmpeg, "-hide_banner", "-loglevel", "warning", "-y",
        "-ss", str(start), "-i", source, "-t", str(seconds),
        "-map", "0:v:0", "-an", "-sn", "-dn",
        "-vf", "scale=960:540:force_original_aspect_ratio=decrease,pad=960:540:(ow-iw)/2:(oh-ih)/2,fps=30",
        "-c:v", "libx264", "-preset", "veryfast", "-crf", "23", "-pix_fmt", "yuv420p",
        "-g", str(round(30 * segment_seconds)),
        "-keyint_min", str(round(30 * segment_seconds)), "-sc_threshold", "0",
        "-f", "hls", "-hls_time", str(segment_seconds), "-hls_playlist_type", "vod",
        "-hls_flags", "independent_segments+temp_file",
        "-hls_segment_filename", str(destination / "segment_%03d.ts"),
        str(manifest),
    ]
    print("Preparing %s from the licensed source (seek %ss, keep %ss)" % (slug, start, seconds))
    subprocess.run(command, check=True)


def main() -> None:
    parser = argparse.ArgumentParser(description="Build the small, local HLS loops used by the recording fixture.")
    parser.add_argument("--ffmpeg", default="ffmpeg", help="FFmpeg executable")
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--clip-seconds", type=int, default=16,
                        help="duration to keep per source film (default: 16 seconds)")
    parser.add_argument("--segment-seconds", type=float, default=1.0,
                        help="HLS segment duration for responsive local channel changes (default: 1 second)")
    parser.add_argument("--rebuild", action="store_true", help="replace clips that already exist")
    args = parser.parse_args()
    ffmpeg = shutil.which(args.ffmpeg)
    if not ffmpeg:
        raise SystemExit("FFmpeg was not found: install it or pass --ffmpeg with its path")
    if args.clip_seconds < 8:
        raise SystemExit("--clip-seconds must be at least 8 so the HLS fixture has several segments")
    if not 0.5 <= args.segment_seconds <= 4:
        raise SystemExit("--segment-seconds must be between 0.5 and 4")
    output = args.output.resolve()
    for slug, source in fixture.MOVIE_SOURCES.items():
        make_clip(ffmpeg, output, slug, source, args.clip_seconds,
                  args.segment_seconds, args.rebuild)
    print("Local HLS clips are ready: %s" % output)


if __name__ == "__main__":
    main()
