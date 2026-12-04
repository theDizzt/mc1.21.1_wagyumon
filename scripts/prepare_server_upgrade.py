"""Stage the installed client's server-capable mods without touching the live world."""
import hashlib
import json
import shutil
import zipfile
from pathlib import Path
from audit_server_mods import CLIENT, ROOT, scan

SERVER = ROOT / 'Cobblemon_1211'
STAGE = ROOT / 'build/server-upgrade-1.8.4'
LIBS = CLIENT.parents[3] / 'libraries'

def library_path(coordinate):
    group, name, version = coordinate.split(':')
    return Path(group.replace('.', '/')) / name / version / f'{name}-{version}.jar'

def main():
    STAGE.mkdir(parents=True, exist_ok=True)
    mods = STAGE / 'mods'
    if mods.exists():
        raise RuntimeError('Stage already exists; inspect it before repeating preparation.')
    mods.mkdir()
    selected = {}
    for mod in scan(CLIENT):
        # Extras embeds an old Kotlin runtime which fails with Kotlin reflect 2.5.0.
        if mod['environment'] == 'client' or mod['id'] == 'cobblemonextras':
            continue
        if mod['id'] in selected:
            old = CLIENT / selected[mod['id']]['file']
            new = CLIENT / mod['file']
            if hashlib.sha256(old.read_bytes()).digest() != hashlib.sha256(new.read_bytes()).digest():
                raise RuntimeError(f'Different duplicate mod: {mod["id"]}')
            continue
        selected[mod['id']] = mod
        shutil.copy2(CLIENT / mod['file'], mods)
    for mod in scan(SERVER / 'mods'):
        if mod['id'] in {'wagyumon', 'mc2discord', 'cobblemonraiddens', 'cobblemon-ui-tweaks'} and mod['id'] not in selected:
            shutil.copy2(SERVER / 'mods' / mod['file'], mods)
    shutil.copy2(SERVER / 'server.jar', STAGE)
    shutil.copytree(SERVER / 'libraries', STAGE / 'libraries', dirs_exist_ok=True)
    if (SERVER / 'versions').exists():
        shutil.copytree(SERVER / 'versions', STAGE / 'versions', dirs_exist_ok=True)
    loader = library_path('net.fabricmc:fabric-loader:0.20.1')
    with zipfile.ZipFile(LIBS / loader) as jar:
        installer = json.loads(jar.read('fabric-installer.json'))
    dependencies = installer['libraries']['common'] + installer['libraries']['server']
    classpath = []
    for item in dependencies + [{'name': 'net.fabricmc:fabric-loader:0.20.1'}, {'name': 'net.fabricmc:intermediary:1.21.1'}]:
        rel = library_path(item['name'])
        source = LIBS / rel
        if not source.exists():
            source = SERVER / 'libraries' / rel
        if item.get('sha256') and hashlib.sha256(source.read_bytes()).hexdigest() != item['sha256']:
            raise RuntimeError(f'Checksum mismatch: {source}')
        target = STAGE / 'libraries' / rel
        target.parent.mkdir(parents=True, exist_ok=True)
        shutil.copy2(source, target)
        classpath.append('libraries/' + rel.as_posix())
    lines = ['Manifest-Version: 1.0', 'Main-Class: net.fabricmc.loader.impl.launch.server.FabricServerLauncher', 'Class-Path: ' + ' '.join(classpath)]
    folded = []
    for line in lines:
        while len(line) > 70:
            folded.append(line[:70])
            line = ' ' + line[70:]
        folded.append(line)
    with zipfile.ZipFile(STAGE / 'fabric-server-launch.jar', 'w', zipfile.ZIP_DEFLATED) as jar:
        jar.writestr('META-INF/MANIFEST.MF', '\r\n'.join(folded) + '\r\n\r\n')
        jar.writestr('fabric-server-launch.properties', 'launch.mainClass=net.fabricmc.loader.impl.launch.knot.KnotServer\n')
    (STAGE / 'fabric-server-launcher.properties').write_text('serverJar=server.jar\n')
    # Use the existing acceptance; no production world/config or Discord credentials are copied.
    shutil.copy2(SERVER / 'eula.txt', STAGE)
    (STAGE / 'server.properties').write_text('server-ip=127.0.0.1\nserver-port=25585\nlevel-name=validation-world\nonline-mode=true\nview-distance=2\nsimulation-distance=2\n')
    print(f'Staged {len(list(mods.glob("*.jar")))} mods in {STAGE}')

if __name__ == '__main__':
    main()
