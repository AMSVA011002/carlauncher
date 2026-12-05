"""Verify that the four bundled JPEGs are the exact supplied photos, in their assigned slots."""
from hashlib import sha256
from pathlib import Path

SHARED = Path(__file__).resolve().parents[1] / 'shared'
FRAMES = {
    'day-off.jpg': ('D L Off.jpg', '663615c399123b0c1b05e41f9ec540180d9c8989681ca5f400a64ff3d636ed49'),
    'day-on.jpg': ('D L On.jpg', 'ca80a7eed4cbb16bae7ae859c3794d76674007b4406476ed14219b8b33b94d7d'),
    'night-off.jpg': ('N L Off.jpg', '04b8f6dc40f193cf2e6114817b3537f231c664ce70715b30d0fccde64ab52244'),
    'night-on.jpg': ('N L On.jpg', '08b3ec555088be8515d4a174d7bc48203343f71a77fdfa8717b576f1a3756730'),
}

size = 0
for asset, (original, expected) in FRAMES.items():
    contents = (SHARED / 'vehicle' / asset).read_bytes()
    assert sha256(contents).hexdigest() == expected, f'{asset} must match the original {original}'
    size += len(contents)
assert size < 2_500_000, 'Keep the four offline photo assets lightweight'
assert {p.name for p in (SHARED / 'vehicle').iterdir() if p.is_file()} == FRAMES.keys()
assert not list(SHARED.glob('vezel-photo*.webp')), 'Do not bundle the superseded photo set'
assert not list(SHARED.rglob('registration.txt')), 'The default build must not include a personal registration'
assert not list(SHARED.rglob('*.mesh')), 'Photo edition does not need a 3D asset'
print('All four day/night and lights on/off photos match the original JPEG bytes.')
