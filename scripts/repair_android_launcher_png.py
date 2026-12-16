#!/usr/bin/env python3
"""Validate and repair the repository's Android launcher PNG resources.

The existing launcher PNGs were truncated at the final IDAT CRC/IEND boundary.
Pixel data is preserved: only the missing PNG checksum/terminator is rebuilt.
"""
from pathlib import Path
import struct
import zlib

ROOT = Path(__file__).resolve().parents[1]
PNG_SIGNATURE = b"\x89PNG\r\n\x1a\n"
IEND = b"\x00\x00\x00\x00IEND\xaeB\x60\x82"
ASSETS = (
    ROOT / "android-native/app/src/main/res/mipmap-nodpi/ic_launcher.png",
    ROOT / "android-native/app/src/main/res/mipmap-nodpi/ic_launcher_round.png",
)


def repair_png(path: Path) -> bool:
    raw = path.read_bytes()
    if not raw.startswith(PNG_SIGNATURE):
        raise ValueError(f"{path}: invalid PNG signature")

    output = bytearray(PNG_SIGNATURE)
    offset = len(PNG_SIGNATURE)
    idat_parts = []
    saw_iend = False
    repaired = False

    while offset < len(raw):
        if len(raw) - offset < 8:
            raise ValueError(f"{path}: truncated PNG chunk header")
        length = struct.unpack(">I", raw[offset:offset + 4])[0]
        chunk_type = raw[offset + 4:offset + 8]
        data_start = offset + 8
        data_end = data_start + length
        crc_end = data_end + 4
        if data_end > len(raw):
            raise ValueError(f"{path}: truncated {chunk_type!r} data")

        data = raw[data_start:data_end]
        expected_crc = zlib.crc32(chunk_type + data) & 0xFFFFFFFF
        if crc_end <= len(raw):
            stored_crc = struct.unpack(">I", raw[data_end:crc_end])[0]
            if stored_crc != expected_crc:
                raise ValueError(f"{path}: invalid CRC in {chunk_type!r}")
            output.extend(raw[offset:crc_end])
        else:
            # Recover only a final chunk whose complete payload exists and
            # whose available CRC prefix matches the calculated checksum.
            available_crc = raw[data_end:]
            expected_bytes = struct.pack(">I", expected_crc)
            if chunk_type != b"IDAT" or len(available_crc) != 3 or available_crc != expected_bytes[:3]:
                raise ValueError(f"{path}: cannot safely recover truncated {chunk_type!r} CRC")
            output.extend(raw[offset:data_end])
            output.extend(expected_bytes)
            repaired = True

        if chunk_type == b"IDAT":
            idat_parts.append(data)
        if chunk_type == b"IEND":
            if length != 0:
                raise ValueError(f"{path}: invalid IEND chunk")
            saw_iend = True
            offset = crc_end
            break
        offset = crc_end if crc_end <= len(raw) else len(raw)

    if not idat_parts:
        raise ValueError(f"{path}: missing image data")
    # Ensure the compressed image stream is complete before writing a repair.
    zlib.decompress(b"".join(idat_parts))

    if not saw_iend:
        output.extend(IEND)
        repaired = True
    if offset < len(raw):
        raise ValueError(f"{path}: unexpected trailing bytes after IEND")

    if repaired:
        path.write_bytes(output)
    return repaired


def main() -> None:
    for asset in ASSETS:
        changed = repair_png(asset)
        print(f"{'Repaired' if changed else 'Validated'} {asset.relative_to(ROOT)}")


if __name__ == "__main__":
    main()
