"""Verify the four original PNG frames with private metadata removed, in their assigned slots."""
from hashlib import sha256
from pathlib import Path
from struct import unpack_from

SHARED = Path(__file__).resolve().parents[1] / 'shared'
FRAMES = {
    'day-off.png': ('D L Off.png', 'b3a46830019440a450d36fdf35e0d23c6ecf280f2736ea1aee4812db53c30014'),
    'day-on.png': ('D L On.png', '91108346e1ca7340e7e3b4010fdfe5e773257f68aedeef566c16ecd13d134cb4'),
    'night-off.png': ('N L Off.png', 'a2f67389e9e56932360bf161fa3c0e025b6b81e1c0207cb9c8aa83e5ee50fcba'),
    'night-on.png': ('N L On.png', 'd78f1949c31310c77cfc047abc983f98a3372155c3ae08ea5dbf16f2e744fba3'),
}

size = 0
for asset, (original, expected) in FRAMES.items():
    contents = (SHARED / 'vehicle' / asset).read_bytes()
    assert sha256(contents).hexdigest() == expected, f'{asset} must match the metadata-cleaned {original}'
    assert contents[:8] == b'\x89PNG\r\n\x1a\n' and unpack_from('>IIBB', contents, 16) == (1600, 894, 8, 6), \
        f'{asset} must keep the original full-size RGBA frame'
    size += len(contents)
assert size < 3_000_000, 'Keep the four offline PNG assets lightweight'
assert {p.name for p in (SHARED / 'vehicle').iterdir() if p.is_file()} == FRAMES.keys()
assert not list(SHARED.glob('vezel-photo*.webp')), 'Do not bundle the superseded photo set'
assert not list(SHARED.rglob('registration.txt')), 'The default build must not include a personal registration'
assert not list(SHARED.rglob('*.mesh')), 'Photo edition does not need a 3D asset'
print('All four original transparent PNG frames are packaged in their matching day/night and light slots.')
