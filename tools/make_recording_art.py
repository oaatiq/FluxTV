#!/usr/bin/env python3
"""Split the supplied poster/channel boards into the exact recording-server artwork assets."""

from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
SOURCE = ROOT / "play" / "trailer" / "reference"
OUTPUT = ROOT / "play" / "trailer" / "art"


def split_strip(source: Path, names: list[str]) -> None:
    with Image.open(source) as image:
        image = image.convert("RGB")
        width, height = image.size
        OUTPUT.mkdir(parents=True, exist_ok=True)
        for index, name in enumerate(names):
            left = round(index * width / len(names))
            right = round((index + 1) * width / len(names))
            image.crop((left, 0, right, height)).save(OUTPUT / name, format="PNG", optimize=True)


def main() -> None:
    split_strip(SOURCE / "poster-board.png", [
        "poster-big-buck-bunny.png",
        "poster-llamigos.png",
        "poster-gran-dillama.png",
        "poster-llama-drama.png",
        "poster-elephants-dream.png",
        "poster-caminandes.png",
    ])
    split_strip(SOURCE / "channel-board.png", [
        "channel-bunny.png",
        "channel-llama.png",
        "channel-peaks.png",
        "channel-desert.png",
        "channel-dream.png",
    ])
    print("Wrote 6 poster frames and 5 channel badges to %s" % OUTPUT)


if __name__ == "__main__":
    main()
