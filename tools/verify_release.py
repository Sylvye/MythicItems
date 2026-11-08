"""Verify the curated release against its manifest and editable sources."""
from pathlib import Path
import hashlib
import json
import zipfile

root = Path(__file__).resolve().parents[1]
dist = root / 'dist'
manifest = json.loads((dist / 'manifest.json').read_text(encoding='utf-8'))
plugin_version = manifest['versions']['MythicItems']
plugin_jar = f'MythicItems-{plugin_version}.jar'
for name, expected in manifest['files'].items():
    assert hashlib.sha256((dist / name).read_bytes()).hexdigest() == expected, name
pack = dist / 'MythicItems-ResourcePack-26.2.zip'
assert hashlib.sha1(pack.read_bytes()).hexdigest() == (dist / 'MythicItems-ResourcePack-26.2.sha1').read_text().strip()
assert all(result['tests'] > 0 and result['failures'] == 0 and result['skipped'] == 0 for result in manifest['tests'].values())
with zipfile.ZipFile(dist / 'MythicItems-release.zip') as release:
    jars = sorted(name for name in release.namelist() if name.endswith('.jar'))
    assert jars == ['ConfigurableCrafts-0.2.3.jar', 'ItemLock-0.2.0.jar', plugin_jar], jars
    for name in manifest['files']:
        assert release.read(name) == (dist / name).read_bytes(), name
    for sprite in (root / 'sprites').glob('*.png'):
        assert release.read('sprites/' + sprite.name) == sprite.read_bytes(), sprite
with zipfile.ZipFile(dist / plugin_jar) as plugin:
    names = plugin.namelist()
    assert 'com/mythicitems/NativePaper.class' in names
    assert 'com/mythicitems/AngelHearts.class' in names
    assert 'com/mythicitems/PaleBarrage.class' in names
    assert 'com/mythicitems/ZephyrSoul.class' in names
    assert 'com/mythicitems/MythicBars.class' in names
    assert f"version: '{plugin_version}'" in plugin.read('plugin.yml').decode('utf-8')
    assert "resetdimension" in plugin.read('plugin.yml').decode('utf-8')
    assert not any('/testing/' in name or name.startswith('net/minecraft/') for name in names)
with zipfile.ZipFile(dist / 'ConfigurableCrafts-0.2.3.jar') as plugin:
    assert 'version: 0.2.3' in plugin.read('plugin.yml').decode('utf-8')
    assert b'enabledChanged' in plugin.read('com/bountysmp/configurablecrafts/api/OwnedRecipe.class')
    assert b'setEnabled' in plugin.read('com/bountysmp/configurablecrafts/crafting/ManagedRecipeRegistry.class')
with zipfile.ZipFile(dist / 'MythicItems-source.zip') as source:
    names = source.namelist()
    assert all('/test-server/' not in name and '/build/' not in name and '/.gradle/' not in name for name in names)
    assert 'MythicItems/src/main/java/com/mythicitems/NativePaper.java' in names
    assert 'MythicItems/src/test/java/com/mythicitems/PocketResetTest.java' in names
    assert 'MythicItems/src/main/java/com/mythicitems/AngelHearts.java' in names
    assert 'MythicItems/src/test/java/com/mythicitems/AngelHeartsTest.java' in names
    assert 'MythicItems/src/main/java/com/mythicitems/PaleBarrage.java' in names
    assert 'MythicItems/src/test/java/com/mythicitems/PaleBarrageTest.java' in names
    assert 'MythicItems/src/main/java/com/mythicitems/ZephyrSoul.java' in names
    assert 'MythicItems/src/test/java/com/mythicitems/ZephyrSoulTest.java' in names
    for name in ['seraph', 'nephilim', 'withered', 'zephyr']:
        assert source.read(f'MythicItems/sprites/{name}.png') == (root / 'sprites' / f'{name}.png').read_bytes()
    for project in ['ConfigurableCrafts', 'ItemLock']:
        assert f'BountySMP/{project}/build.gradle.kts' in names
print('Release hashes, three JARs, pack SHA-1, sprites, bundled adapter, and source archive verified.')
