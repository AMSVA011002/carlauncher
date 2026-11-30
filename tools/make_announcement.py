#!/usr/bin/env python3
"""Bookend the English and Sinhala recordings with a soft, original cabin chime."""
import argparse
import math
import struct
import wave
from pathlib import Path

RATE = 24_000
OUT = Path(__file__).resolve().parents[1] / 'shared' / 'audio' / 'startup-announcement.wav'


def silence(seconds):
    return [0] * round(seconds * RATE)


def voice(path):
    with wave.open(str(path), 'rb') as wav:
        if (wav.getnchannels(), wav.getsampwidth(), wav.getframerate()) != (1, 2, RATE):
            raise ValueError(f'{path}: expected 24 kHz mono 16-bit PCM WAV')
        raw = wav.readframes(wav.getnframes())
    samples = [sample for (sample,) in struct.iter_unpack('<h', raw)]
    active = [i for i, sample in enumerate(samples) if abs(sample) > 150]
    if not active:
        raise ValueError(f'{path}: silent recording')
    # Tighten the gap, but leave a pad around the speech to preserve soft consonants.
    pad = round(.10 * RATE)
    samples = samples[max(0, active[0] - pad):min(len(samples), active[-1] + pad + 1)]
    rms = math.sqrt(sum(sample * sample for sample in samples) / len(samples))
    gain = min(32767 * 10 ** (-21 / 20) / rms, .63 * 32767 / max(map(abs, samples)))
    edge = round(.015 * RATE)
    return [round(sample * gain * min(1, i / edge, (len(samples) - 1 - i) / edge))
            for i, sample in enumerate(samples)]


def cabin_chime():
    samples = [0.] * round(.98 * RATE)
    for hz, start, level in ((659.25, .00, 1.), (523.25, .32, .90)):
        offset = round(start * RATE)
        for i in range(offset, len(samples)):
            t = (i - offset) / RATE
            phase = math.tau * hz * t
            envelope = (1 - math.exp(-88 * t)) * math.exp(-6.5 * t)
            samples[i] += level * envelope * (math.sin(phase) + .09 * math.sin(phase * 2.003))
    peak = max(map(abs, samples))
    tail = round(.12 * RATE)
    return [round(.24 * 32767 * sample / peak * min(1, (len(samples) - 1 - i) / tail))
            for i, sample in enumerate(samples)]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('english', type=Path)
    parser.add_argument('sinhala', type=Path)
    args = parser.parse_args()
    chime = cabin_chime()
    samples = (silence(.06) + chime + silence(.22) + voice(args.english) + silence(.50)
               + voice(args.sinhala) + silence(.28) + chime + silence(.14))
    with wave.open(str(OUT), 'wb') as out:
        out.setparams((1, 2, RATE, 0, 'NONE', 'not compressed'))
        out.writeframes(struct.pack(f'<{len(samples)}h', *samples))
    print(f'{OUT}: {len(samples) / RATE:.2f} seconds')


if __name__ == '__main__':
    main()
