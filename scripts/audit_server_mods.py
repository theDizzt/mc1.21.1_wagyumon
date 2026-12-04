import json
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
CLIENT = Path(r'C:\Users\eorhk\AppData\Roaming\PrismLauncher\instances\1.21.1\minecraft\mods')

def scan(folder):
    result = []
    for path in sorted(folder.glob('*.jar')):
        with zipfile.ZipFile(path) as jar:
            meta = json.loads(jar.read('fabric.mod.json'), strict=False) if 'fabric.mod.json' in jar.namelist() else {}
        result.append(dict(file=path.name, id=meta.get('id'), name=meta.get('name'), version=meta.get('version'), environment=meta.get('environment', '*'), depends=meta.get('depends', {})))
    return result

if __name__ == '__main__':
    data = dict(client=scan(CLIENT), server=scan(ROOT / 'Cobblemon_1211/mods'))
    output = ROOT / 'build/mod-audit.json'
    output.parent.mkdir(exist_ok=True)
    output.write_text(json.dumps(data, ensure_ascii=False, indent=2), encoding='utf-8')
    print(json.dumps(data, ensure_ascii=False))
