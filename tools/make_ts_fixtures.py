#!/usr/bin/env python3
"""Makes the MPEG-TS files in app/src/test/resources/ts, which TsFixtureTest runs through Media3's
own TsExtractor: five seconds of a test picture (H.264) and a tone (AAC), muxed by ffmpeg as an IPTV
panel sends a channel.

    in_step.ts                  sound and picture stamped together, as a working channel
    sound_78s_behind.ts         the same, each sound PES stamped 78.16 s earlier, as M24 Maroc sent
                                its sound on 2026-12-11, next to the picture it goes with
    in_step_later.ts            the two above on a time base 1000 s on: the same channel after the
    sound_78s_behind_later.ts   provider restarted its encoder

ffmpeg muxes by timestamp, so it cannot itself write sound stamped 78 s early next to its picture:
the sound's PTS (and DTS) are moved here after muxing, in place in each PES header, the way the
provider's stream had them. The PCR stays with the picture, as in M24's stream.

    python3 tools/make_ts_fixtures.py

Needs ffmpeg on the PATH; otherwise only the Python standard library.
"""

import os
import subprocess
import sys
import tempfile

OUT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "app", "src", "test", "resources", "ts")
PACKET = 188
WRAP = 1 << 33
BEHIND = -round(78.16 * 90_000)
START_S = 100
LATER_S = 1100
SOUND_STREAM_TYPES = {0x03, 0x04, 0x0F, 0x11, 0x81, 0x87}


def mux(path, offset_s):
    subprocess.run(
        [
            "ffmpeg", "-v", "error", "-y",
            "-f", "lavfi", "-i", "testsrc2=size=160x90:rate=25:duration=5",
            "-f", "lavfi", "-i", "sine=frequency=1000:sample_rate=48000:duration=5",
            "-c:v", "libx264", "-preset", "veryfast", "-crf", "40", "-g", "25", "-threads", "1",
            "-pix_fmt", "yuv420p",
            "-c:a", "aac", "-b:a", "32k", "-ac", "1",
            "-output_ts_offset", str(offset_s),
            "-f", "mpegts", path,
        ],
        check=True,
    )
    with open(path, "rb") as f:
        return f.read()


def payload_start(ts, i):
    """Where the payload of the TS packet at [i] starts."""
    control = (ts[i + 3] >> 4) & 3
    return i + 5 + ts[i + 4] if control in (2, 3) else i + 4


def pid_of(ts, i):
    return ((ts[i + 1] & 0x1F) << 8) | ts[i + 2]


def starts_unit(ts, i):
    return ts[i + 1] & 0x40 != 0


def section(ts, i):
    """The PSI section that starts in the packet at [i]: its start and end (CRC left out)."""
    s = payload_start(ts, i)
    s += 1 + ts[s]  # pointer field
    length = ((ts[s + 1] & 0x0F) << 8) | ts[s + 2]
    return s, s + 3 + length - 4


def stream_types(ts):
    """The elementary streams of the first program, PID to stream type, from the PAT and PMT."""
    pmt = None
    for i in range(0, len(ts), PACKET):
        if not starts_unit(ts, i):
            continue
        pid = pid_of(ts, i)
        if pid == 0 and pmt is None:
            s, end = section(ts, i)
            for j in range(s + 8, end, 4):
                if (ts[j] << 8) | ts[j + 1] != 0:
                    pmt = ((ts[j + 2] & 0x1F) << 8) | ts[j + 3]
                    break
        elif pid == pmt:
            s, end = section(ts, i)
            j = s + 12 + (((ts[s + 10] & 0x0F) << 8) | ts[s + 11])
            streams = {}
            while j < end:
                streams[((ts[j + 1] & 0x1F) << 8) | ts[j + 2]] = ts[j]
                j += 5 + (((ts[j + 3] & 0x0F) << 8) | ts[j + 4])
            return streams
    raise SystemExit("no PMT found")


def read_time(b, at):
    return (((b[at] >> 1) & 0x07) << 30) | (b[at + 1] << 22) | ((b[at + 2] >> 1) << 15) | (b[at + 3] << 7) | (b[at + 4] >> 1)


def write_time(b, at, t):
    t %= WRAP
    b[at] = (b[at] & 0xF0) | (((t >> 30) & 0x07) << 1) | 1
    b[at + 1] = (t >> 22) & 0xFF
    b[at + 2] = (((t >> 15) & 0x7F) << 1) | 1
    b[at + 3] = (t >> 7) & 0xFF
    b[at + 4] = ((t & 0x7F) << 1) | 1


def move_sound(ts, ticks):
    out = bytearray(ts)
    sound = {pid for pid, kind in stream_types(ts).items() if kind in SOUND_STREAM_TYPES}
    moved = 0
    for i in range(0, len(out), PACKET):
        if pid_of(out, i) not in sound or not starts_unit(out, i):
            continue
        p = payload_start(out, i)
        if out[p:p + 3] != b"\x00\x00\x01":
            raise SystemExit(f"no PES start at packet {i // PACKET}")
        flags = out[p + 7]
        if flags & 0x80:
            write_time(out, p + 9, read_time(out, p + 9) + ticks)
            moved += 1
        if flags & 0x40:
            write_time(out, p + 14, read_time(out, p + 14) + ticks)
    if moved == 0:
        raise SystemExit("no sound PES found")
    return bytes(out)


def main():
    os.makedirs(OUT, exist_ok=True)
    with tempfile.TemporaryDirectory() as work:
        for name, offset in (("", START_S), ("_later", LATER_S)):
            ts = mux(os.path.join(work, f"in_step{name}.ts"), offset)
            for out_name, data in ((f"in_step{name}.ts", ts), (f"sound_78s_behind{name}.ts", move_sound(ts, BEHIND))):
                path = os.path.join(OUT, out_name)
                with open(path, "wb") as f:
                    f.write(data)
                print(f"{os.path.relpath(path)}: {len(data)} bytes")


if __name__ == "__main__":
    sys.exit(main())
