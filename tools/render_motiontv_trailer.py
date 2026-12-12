#!/usr/bin/env python3
"""Edit a verified MotionTV emulator capture into a 16:9 Play Store preview."""

from __future__ import annotations

import argparse
import shutil
import subprocess
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
TRAILER = ROOT / "play" / "trailer"
CACHE = TRAILER / "cache"
DEFAULT_INPUT = CACHE / "take5.mp4"
DEFAULT_OUTPUT = TRAILER / "MotionTV-Play-Store-Trailer-16x9.mp4"
ICON = ROOT / "play" / "graphics" / "icon-512.png"
WIDTH, HEIGHT = 1920, 1080


def font(size: int, bold: bool = False) -> ImageFont.FreeTypeFont:
    candidates = (
        [r"C:\Windows\Fonts\seguisb.ttf", r"C:\Windows\Fonts\arialbd.ttf"]
        if bold else
        [r"C:\Windows\Fonts\segoeui.ttf", r"C:\Windows\Fonts\arial.ttf"]
    )
    for candidate in candidates:
        if Path(candidate).exists():
            return ImageFont.truetype(candidate, size=size)
    return ImageFont.load_default()


def save_overlay(path: Path, headline: str) -> None:
    layer = Image.new("RGBA", (WIDTH, HEIGHT), (0, 0, 0, 0))
    draw = ImageDraw.Draw(layer)
    x, y, w, h = 86, 78, 790, 150
    draw.rounded_rectangle((x, y, x + w, y + h), radius=26,
                           fill=(4, 13, 31, 220), outline=(66, 198, 240, 235), width=2)
    with Image.open(ICON) as source:
        logo = source.convert("RGBA").resize((90, 90), Image.Resampling.LANCZOS)
        layer.alpha_composite(logo, (x + 22, y + 30))
    draw.text((x + 132, y + 25), "MOTIONTV", font=font(26, True), fill=(64, 203, 245, 255))
    draw.text((x + 132, y + 63), headline, font=font(40, True), fill=(255, 255, 255, 255))
    layer.save(path)


def save_endcard(path: Path) -> None:
    image = Image.new("RGB", (WIDTH, HEIGHT))
    pixels = image.load()
    # Deep navy base with a restrained cyan glow behind the mark.
    for yy in range(HEIGHT):
        for xx in range(WIDTH):
            glow = max(0.0, 1.0 - (((xx - 430) / 830) ** 2 + ((yy - 520) / 680) ** 2) ** 0.5)
            pixels[xx, yy] = (5 + int(2 * glow), 10 + int(34 * glow), 25 + int(54 * glow))

    draw = ImageDraw.Draw(image)
    draw.rounded_rectangle((154, 346, 474, 666), radius=64,
                           fill=(8, 20, 42), outline=(50, 184, 235), width=3)
    with Image.open(ICON) as source:
        logo = source.convert("RGB").resize((270, 270), Image.Resampling.LANCZOS)
        image.paste(logo, (179, 371))

    draw.text((555, 325), "MOTIONTV", font=font(34, True), fill=(57, 199, 244))
    draw.text((550, 384), "Your IPTV. Your screen.", font=font(78, True), fill=(255, 255, 255))
    draw.text((555, 504), "Quick channel changes. Smooth playback.",
              font=font(38), fill=(205, 218, 237))

    bx, by, bw, bh = 555, 646, 870, 110
    draw.rounded_rectangle((bx, by, bx + bw, by + bh), radius=28,
                           fill=(53, 197, 239), outline=(133, 231, 255), width=2)
    label = "GET MOTIONTV ON GOOGLE PLAY"
    box = draw.textbbox((0, 0), label, font=font(37, True))
    draw.text((bx + (bw - (box[2] - box[0])) / 2, by + 28), label,
              font=font(37, True), fill=(3, 17, 36))
    draw.text((559, 803), "Add your own IPTV playlist to get started.",
              font=font(30), fill=(188, 203, 222))

    # The sample films are open-license demo streams, not content bundled with the app.
    note = "Open-film demo footage shown. MotionTV does not provide channels or playlists."
    draw.text((156, 1000), note, font=font(22), fill=(137, 155, 178))
    image.save(path, quality=95)


def main() -> None:
    parser = argparse.ArgumentParser(description="Render the MotionTV Play Store trailer.")
    parser.add_argument("--input", type=Path, default=DEFAULT_INPUT)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT)
    parser.add_argument("--ffmpeg", default="ffmpeg")
    parser.add_argument("--app-seconds", type=float, default=18.0,
                        help="verified app capture to use before the CTA card (default: 18)")
    parser.add_argument("--cta-seconds", type=float, default=4.5)
    args = parser.parse_args()

    ffmpeg = shutil.which(args.ffmpeg)
    if not ffmpeg:
        raise SystemExit("FFmpeg was not found; install it or pass --ffmpeg with its path")
    if not args.input.is_file():
        raise SystemExit("Capture not found: %s" % args.input)
    if not ICON.is_file():
        raise SystemExit("MotionTV Play icon not found: %s" % ICON)

    CACHE.mkdir(parents=True, exist_ok=True)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    overlays = [
        CACHE / "caption-intro.png",
        CACHE / "caption-switch.png",
        CACHE / "caption-guide.png",
    ]
    save_overlay(overlays[0], "Your IPTV. Your TV.")
    save_overlay(overlays[1], "Quick channel changes.")
    save_overlay(overlays[2], "See what's on now & next.")
    endcard = CACHE / "motiontv-end-card.png"
    save_endcard(endcard)

    # Captions sit in the clear upper-left area; the actual channel and EPG overlays remain visible.
    filters = (
        f"[0:v]fps=30,scale={WIDTH}:{HEIGHT}:flags=lanczos,setsar=1,"
        f"trim=duration={args.app_seconds},setpts=PTS-STARTPTS,format=yuv420p[base];"
        "[base][1:v]overlay=0:0:enable='between(t,0.25,2.55)'[v1];"
        "[v1][2:v]overlay=0:0:enable='between(t,2.65,7.35)'[v2];"
        "[v2][3:v]overlay=0:0:enable='between(t,7.45,12.20)'[v3];"
        f"[v3]fade=t=out:st={max(0, args.app_seconds - 0.3)}:d=0.3[app];"
        f"[4:v]scale={WIDTH}:{HEIGHT},fps=30,format=yuv420p,"
        f"trim=duration={args.cta_seconds},setpts=PTS-STARTPTS,fade=t=in:st=0:d=0.35[card];"
        "[app][card]concat=n=2:v=1:a=0[outv]"
    )
    command = [
        ffmpeg, "-hide_banner", "-loglevel", "warning", "-y",
        "-i", str(args.input),
        "-loop", "1", "-framerate", "30", "-t", str(args.app_seconds), "-i", str(overlays[0]),
        "-loop", "1", "-framerate", "30", "-t", str(args.app_seconds), "-i", str(overlays[1]),
        "-loop", "1", "-framerate", "30", "-t", str(args.app_seconds), "-i", str(overlays[2]),
        "-loop", "1", "-framerate", "30", "-t", str(args.cta_seconds), "-i", str(endcard),
        "-filter_complex", filters, "-map", "[outv]", "-an",
        "-c:v", "libx264", "-preset", "medium", "-crf", "18", "-profile:v", "high",
        "-pix_fmt", "yuv420p", "-movflags", "+faststart", str(args.output),
    ]
    subprocess.run(command, check=True)
    print("Rendered %s" % args.output)


if __name__ == "__main__":
    main()
