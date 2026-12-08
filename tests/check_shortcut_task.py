"""Guard the manifest contract for a private shortcut task below an external app."""
import xml.etree.ElementTree as ET
from pathlib import Path

root = Path(__file__).resolve().parents[1]
manifest = ET.parse(root / 'app/src/main/AndroidManifest.xml').getroot()
android = '{http://schemas.android.com/apk/res/android}'
app = manifest.find('application')
activities = {activity.get(android + 'name'): activity for activity in app.findall('activity')}
home = activities['.DashboardActivity']
shortcut = activities['.ShortcutTaskActivity']

assert any(category.get(android + 'name') == 'android.intent.category.HOME'
           for category in home.findall('intent-filter/category'))
assert home.get(android + 'launchMode') == 'singleTask'
assert shortcut.get(android + 'exported') == 'false' and not shortcut.findall('intent-filter')
assert shortcut.get(android + 'taskAffinity') not in (None, '', app.get(android + 'taskAffinity'), home.get(android + 'taskAffinity'))
assert shortcut.get(android + 'launchMode', 'standard') == 'standard', 'Independent tasks must not share a single instance'
assert shortcut.get(android + 'noHistory', 'false') == 'false', 'Keep the return activity below the external screens'
assert shortcut.get(android + 'alwaysRetainTaskState') == shortcut.get(android + 'autoRemoveFromRecents') == 'true'
print('The private shortcut task can retain its own stack, exit cleanly, and stay separate from Android Home.')
