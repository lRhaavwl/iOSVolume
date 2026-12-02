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

# Optional HUD refinements must default off and be wired into both app UI and runtime.
options = ['compactSize', 'bodyRefraction', 'fluidMotion', 'holdExpand', 'volumeTitle', 'pressDepth', 'darkRim']
activity = (src / 'MainActivity.kt').read_text()
renderer = ''.join((src / f).read_text() for f in ['CapsuleView.kt','GlassMaterial.kt','ClassicLandscapeGeometry.kt'])
for option in options:
    assert re.search(r'val '+option+r':Boolean=false', fields), option
    assert 'settings.copy('+option+'=checked)' in activity, option
    assert option in renderer, option
assert 'expansion<.20f || !liquidMaterial.draw' not in renderer
print('PASS: optional HUD refinements default off and are wired; compact glass cutoff remains removed')

# Guard source-level regressions in the HUD interaction and material paths.
capsule = (src / 'CapsuleView.kt').read_text()
module = (src / 'ModuleMain.kt').read_text()
mixer = (src / 'GlassMixerView.kt').read_text()
assert 'if(!longFired)onAdjustmentFinished?.invoke()' in capsule
assert 'else capsule?.syncActualVolume(lastObserved.toFloat()/maxVolume)' in module
assert 'if(pageBlend<.95f)return' in mixer
assert 'compactLight' in (src / 'VolumeOptics.kt').read_text()
print('PASS: gesture recovery, volume readback, page input and rail optical guards present')

# Touch readback must not jump the visual spring; orientation must use the raw preference.
assert 'target=actual;level=actual' not in capsule
assert 'target=next; level=target; velocity=0f' not in capsule
assert 'settings=landscapeSettings(sessionPreferences)' in module
assert 'settings=landscapeSettings(settings)' not in module
print('PASS: vsync touch readback and raw landscape preference guards present')
