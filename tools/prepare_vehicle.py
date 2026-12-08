#!/usr/bin/env python3
"""Install the four dashboard PNGs, retaining their pixels and transparency."""
import argparse
from io import BytesIO
from pathlib import Path
from struct import unpack_from

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
FRAMES = {
    'D L Off.png': 'day-off.png',
    'D L On.png': 'day-on.png',
    'N L Off.png': 'night-off.png',
    'N L On.png': 'night-on.png',
}
PNG_SIGNATURE = b'\x89PNG\r\n\x1a\n'
PRIVATE_CHUNKS = {b'eXIf', b'iTXt', b'tEXt', b'zTXt'}


def without_private_metadata(data):
    """Drop EXIF and text (including XMP), without re-encoding image or color data."""
    parts = [PNG_SIGNATURE]
    offset = len(PNG_SIGNATURE)
    while offset + 12 <= len(data):
        length, tag = unpack_from('>I4s', data, offset)
        end = offset + 12 + length
        if end > len(data):
            break
        if tag not in PRIVATE_CHUNKS:
            parts.append(data[offset:end])
        if tag == b'IEND':
            return b''.join(parts)
        offset = end
    raise ValueError('incomplete PNG')


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Directory containing the four named PNGs')
    args = parser.parse_args()
    files = {}
    # Check all inputs before replacing any asset. Android and the browser use the normal orientation.
    for original, target in FRAMES.items():
        try:
            data = (args.source / original).read_bytes()
            with Image.open(BytesIO(data)) as frame:
                if (frame.format != 'PNG' or frame.mode not in ('RGB', 'RGBA')
                        or frame.getexif().get(274, 1) != 1 or getattr(frame, 'is_animated', False)):
                    parser.error(f'{original}: expected one upright RGB or RGBA PNG frame')
                frame.load()
            files[target] = without_private_metadata(data)
        except (OSError, ValueError) as error:
            parser.error(f'{original}: {error}')
    if len(set(files.values())) != len(FRAMES):
        parser.error('expected four distinct photos')
    destination = ROOT / 'shared' / 'vehicle'
    destination.mkdir(parents=True, exist_ok=True)
    for target, data in files.items():
        (destination / target).write_bytes(data)


if __name__ == '__main__':
    main()
