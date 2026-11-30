#!/usr/bin/env python3
"""Check the startup asset is soft, portable PCM with both chime bookends."""
import struct
import wave
from pathlib import Path

asset = Path(__file__).resolve().parents[1] / 'shared' / 'audio' / 'startup-announcement.wav'
with wave.open(str(asset), 'rb') as cue:
    rate = cue.getframerate()
    n = cue.getnframes()
    assert (cue.getnchannels(), cue.getsampwidth(), rate) == (1, 2, 24_000), 'Portable mono PCM'
    assert 28 < n / rate < 38, 'Room for both narrations and chimes'
    samples = struct.unpack(f'<{n}h', cue.readframes(n))

lead, length, tail = (round(x * rate) for x in (.06, .98, .14))
opening = samples[lead:lead + length]
closing = samples[-(length + tail):-tail]
assert opening == closing and max(map(abs, opening)) > 2_000, 'Matching audible opening and closing chimes'
assert max(map(abs, samples)) < 22_000, 'Leave ample headroom for comfortable playback'
assert max(map(abs, samples[2 * rate:12 * rate])) > 3_000, 'Audible first voice section'
assert max(map(abs, samples[15 * rate:29 * rate])) > 3_000, 'Audible second voice section'
print(f'Bilingual startup asset: {n / rate:.2f}s of mono PCM with matching ding-dong bookends.')
