"""Static regression checks for the settings protocol and build version.
Not a substitute for Android instrumentation or device tests."""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
src = root / 'app/src/main/java/com/s23hype/iosvolume'
s = (src / 'VolumeSettings.kt').read_text()
fields = re.search(r'data class VolumeSettings\((.*?)\) \{', s).group(1)
names = re.findall(r'\bval\s+(\w+)\s*:', fields)
columns = re.search(r'MatrixCursor\(arrayOf\((.*?)\)\)', s).group(1)
columns = re.findall(r'"([^"]+)"', columns)
assert len(names) == len(set(names)) == len(columns), (names, columns)
assert names == columns, (names, columns)
for name in names:
    assert re.search(r'\.put(?:Boolean|Float|Int|StringSet)\("' + name + r'",s\.' + name + r'\)', s), name
    assert re.search(r'p\.get(?:Boolean|Float|Int|StringSet)\("' + name + r'",', s), name
row = re.search(r'addRow\(arrayOf\((.*?)\)\)', s).group(1)
# The joinToString call contains a comma inside quotes; match field names instead.
assert re.findall(r'\bs\.(\w+)', row) == names, row
for i in range(len(names)):
    assert re.search(r'it\.get(?:Int|Float|String)\(' + str(i) + r'\)', s), i
build = (root / 'app/build.gradle.kts').read_text()
version = re.search(r'versionName = "([0-9.]+)-beta"', build).group(1)
for file in ['MainActivity.kt','WelcomeFlow.kt']:
    assert version in (src / file).read_text(), file
assert version + ' Public Beta' in (root / 'README.md').read_text()
print(f'PASS: {len(names)} settings fields, cursor order, read/write mappings and version {version}')
