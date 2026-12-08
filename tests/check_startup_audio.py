#!/usr/bin/env python3
"""Check the bundled startup recording and private Android playback components."""
import struct
import wave
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
asset = root / 'shared/audio/startup-announcement.wav'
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

manifest = ET.parse(root / 'app/src/main/AndroidManifest.xml').getroot()
android = '{http://schemas.android.com/apk/res/android}'
permissions = {p.get(android + 'name') for p in manifest.findall('uses-permission')}
app = manifest.find('application')
# The voice is not a broadcast receiver or an ignition cue. Only the temporary playback service is registered.
assert 'android.permission.RECEIVE_BOOT_COMPLETED' not in permissions
assert not any(a.get(android + 'name') == 'android.intent.action.BOOT_COMPLETED'
               for a in app.findall('receiver/intent-filter/action'))
voice = (root / 'app/src/main/java/lk/vezel/console/StartupVoice.java').read_text()
assert 'SystemClock.elapsedRealtime()' in voice and 'SystemClock.uptimeMillis()' in voice
assert 'registerReceiver(' not in voice and 'DashboardPower' not in voice
service = next(s for s in app.findall('service') if s.get(android + 'name') == '.StartupAnnouncementService')
assert service.get(android + 'exported') == 'false' and service.find('intent-filter') is None
assert service.get(android + 'foregroundServiceType') == 'mediaPlayback'
assert {'android.permission.FOREGROUND_SERVICE', 'android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK'} <= permissions
print('Startup uses Android clocks, no boot/ignition broadcasts, and a private media-playback service.')
