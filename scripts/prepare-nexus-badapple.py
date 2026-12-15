#!/usr/bin/env python3
"""Extract a compact set of exact Bad Apple frames as Nexus terrain masks."""

import argparse
import hashlib
import struct
from pathlib import Path

SOURCE_SHA256 = "e53daa853cc81ae7356e09f9757401ecefe9c5efb2c39b86448ca01281de23cb"
SOURCE_HEADER = struct.Struct(">4I")
OUTPUT_HEADER = struct.Struct(">4I")
SOURCE_MAGIC = 0x42414632
OUTPUT_MAGIC = 0x4E584241
SOURCE_WIDTH, SOURCE_HEIGHT, SOURCE_FRAMES = 228, 171, 2191
OUTPUT_WIDTH, OUTPUT_HEIGHT, OUTPUT_FRAMES = 76, 57, 48
SOURCE_PATH = Path(r"E:\servers_mew\skywars2_last\luckywars-mod\src\main\resources\skywars2\badapple.baf2")
OUTPUT_PATH = Path(__file__).resolve().parents[1] / "src/main/resources/govnoshevanie2/nexus_badapple.bin"


def read_source(path: Path):
    raw = path.read_bytes()
    if hashlib.sha256(raw).hexdigest() != SOURCE_SHA256:
        raise ValueError(f"Unexpected source SHA-256: {path}")
    if len(raw) < SOURCE_HEADER.size:
        raise ValueError("Truncated BAF2 header")
    magic, width, height, count = SOURCE_HEADER.unpack_from(raw)
    stride = (width * height + 7) // 8
    if (magic, width, height, count) != (SOURCE_MAGIC, SOURCE_WIDTH, SOURCE_HEIGHT, SOURCE_FRAMES):
        raise ValueError("Unexpected BAF2 header")
    if len(raw) != SOURCE_HEADER.size + stride * count:
        raise ValueError("Unexpected BAF2 payload length")
    return raw, stride


def selected_frames(raw: bytes, stride: int) -> tuple[list[int], list[bytes]]:
    candidates = []
    absolute = bytearray(stride)
    pixel_count = SOURCE_WIDTH * SOURCE_HEIGHT
    for frame_index in range(SOURCE_FRAMES):
        start = SOURCE_HEADER.size + frame_index * stride
        delta = raw[start:start + stride]
        if frame_index == 0:
            absolute[:] = delta
        else:
            for byte_index, value in enumerate(delta):
                absolute[byte_index] ^= value
        white_count = sum(value.bit_count() for value in absolute)
        white_count -= absolute[-1].bit_count() - (absolute[-1] & 0x0F).bit_count()
        occupancy = white_count / pixel_count
        if 0.08 <= occupancy <= 0.92:
            candidates.append((frame_index, bytes(absolute)))
    if len(candidates) < OUTPUT_FRAMES:
        raise ValueError(f"Only {len(candidates)} usable source frames")
    positions = [round(i * (len(candidates) - 1) / (OUTPUT_FRAMES - 1))
                 for i in range(OUTPUT_FRAMES)]
    chosen = [candidates[position] for position in positions]
    if len({index for index, _ in chosen}) != OUTPUT_FRAMES:
        raise ValueError("Even frame selection produced duplicate indices")
    return [index for index, _ in chosen], [frame for _, frame in chosen]


def downsample(frame: bytes) -> bytes:
    result = bytearray((OUTPUT_WIDTH * OUTPUT_HEIGHT + 7) // 8)
    for out_y in range(OUTPUT_HEIGHT):
        for out_x in range(OUTPUT_WIDTH):
            white = 0
            for dy in range(3):
                for dx in range(3):
                    pixel = (out_y * 3 + dy) * SOURCE_WIDTH + out_x * 3 + dx
                    white += (frame[pixel >> 3] >> (pixel & 7)) & 1
            if white >= 5:
                pixel = out_y * OUTPUT_WIDTH + out_x
                result[pixel >> 3] |= 1 << (pixel & 7)
    return bytes(result)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("source", nargs="?", type=Path, default=SOURCE_PATH)
    parser.add_argument("output", nargs="?", type=Path, default=OUTPUT_PATH)
    args = parser.parse_args()
    raw, stride = read_source(args.source)
    indices, frames = selected_frames(raw, stride)
    packed = b"".join(downsample(frame) for frame in frames)
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_bytes(OUTPUT_HEADER.pack(OUTPUT_MAGIC, OUTPUT_WIDTH, OUTPUT_HEIGHT, OUTPUT_FRAMES) + packed)
    print("source indices: " + ", ".join(map(str, indices)))
    print(f"wrote {args.output} ({len(packed) + OUTPUT_HEADER.size} bytes)")


if __name__ == "__main__":
    main()
