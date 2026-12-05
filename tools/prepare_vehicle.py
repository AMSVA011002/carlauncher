#!/usr/bin/env python3
"""Install the four supplied dashboard JPEGs without resizing or re-encoding them."""
import argparse
from io import BytesIO
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[1]
FRAMES = {
    'D L Off.jpg': 'day-off.jpg',
    'D L On.jpg': 'day-on.jpg',
    'N L Off.jpg': 'night-off.jpg',
    'N L On.jpg': 'night-on.jpg',
}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('source', type=Path, help='Directory containing the four named JPEGs')
    args = parser.parse_args()
    files = {}
    # Check all inputs before replacing any asset. Android and the browser both use the normal orientation.
    for original, target in FRAMES.items():
        try:
            data = (args.source / original).read_bytes()
            with Image.open(BytesIO(data)) as frame:
                if (frame.format != 'JPEG' or frame.mode != 'RGB' or frame.getexif().get(274, 1) != 1
                        or 34853 in frame.getexif()):
                    parser.error(f'{original}: expected an upright RGB JPEG without embedded GPS coordinates')
                frame.load()
        except OSError as error:
            parser.error(f'{original}: {error}')
        files[target] = data
    if len(set(files.values())) != len(FRAMES):
        parser.error('expected four distinct photos')
    destination = ROOT / 'shared' / 'vehicle'
    destination.mkdir(parents=True, exist_ok=True)
    for target, data in files.items():
        (destination / target).write_bytes(data)


if __name__ == '__main__':
    main()
