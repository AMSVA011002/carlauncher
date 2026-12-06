"""Keep the default dashboard geometry small, local and distinct from the installed pack."""
import json
from pathlib import Path

root = Path(__file__).resolve().parents[1]
asset = root / 'shared/navigation/katubedda-demo.json'
raw = asset.read_bytes()
assert len(raw) <= 65_536, 'Home must be able to read the shared road sample within its size cap'
sample = json.loads(raw)
assert sample['area'] == 'Katubedda, Moratuwa'
assert len(sample['roads']) > 100 and len(sample['routes']) == 3
for kind, name, points in sample['roads']:
    assert 0 <= kind <= 6 and isinstance(name, str) and 2 <= len(points) <= 128
    for lat, lon in points:
        assert 6_750_000 <= lat <= 6_850_000 and 79_840_000 <= lon <= 79_960_000
assert not list(root.joinpath('shared').rglob('*.vlk')), 'Never bundle a routing pack with the dashboard'
print('The shared Katubedda road sample fits the dashboard budget without bundling a Sri Lanka routing pack.')
