"""Complete Cobblemon Collection(CCC) 용 pack.mcmeta filter 생성기.

CCC 는 미구현 포켓몬 12종(회화 도감)을 채우려고 쓰지만, 이미 Cobblemon/Mega Showdown 등이 구현한 종에도
zzz_ccc_* species_additions 를 덮어 forms/riding 등을 바꾸고, 회화 도감 밖 포켓몬의 야생 스폰도 넣는다.
파일 경로가 CCC 에만 있는 것들은 팩 순서(ModPackOrder)로 막을 수 없으므로 여기서 만든 filter 로 숨긴다.

숨기는 것 (모두 CCC 에만 있는 경로일 때만):
  - 다른 모드/Cobblemon 이 이미 구현한 종을 대상으로 하는 species_additions 와 resolver
  - 다른 모드에 같은 파일 이름이 있는 모델/애니메이션/포저 (Cobblemon 은 파일 이름으로 식별)
  - 회화 도감(A/B) 종이 아닌 포켓몬의 야생 스폰 파일. 리전폼 등 속성이 붙은 스폰(예: 'growlithe hisuian')은
    도감 종과 같은 종인지 확실하지 않으므로 숨긴다.
다른 모드에도 같은 경로가 있는 파일은 숨기지 않는다 (filter 는 아래 팩 전부에 적용되므로).
그런 파일은 ModPackOrder 가 CCC 를 맨 아래로 내려 다른 모드 것이 이긴다.

사용법 (CCC 나 다른 포켓몬 모드를 바꾼 뒤 다시 실행):
  python -I scripts/gen_ccc_filter.py <modccc.jar> <cobblemon.jar> <mods 폴더> [<mods 폴더> ...] [--exclude=<jar 이름 일부>]
  --exclude 는 곧 뺄 모드(아직 mods 폴더에 있는 jar)를 계산에서 제외할 때 쓴다.
결과는 src/main/resources/pack.mcmeta 에 쓴다.
"""
import glob
import json
import os
import re
import sys
import zipfile

ROOT = os.path.join(os.path.dirname(__file__), "..")
OUT = os.path.join(ROOT, "src", "main", "resources", "pack.mcmeta")
DEXES = [os.path.join(ROOT, "src", "main", "resources", "data", "wagyumon", "dexes", f) for f in ("hoehwa_a.json", "hoehwa_b.json")]


def dex_species():
    """회화 도감 A/B 에 있는 종 (폼 없는 항목만. 'slowpoke-galar' 같은 폼 항목은 스폰 판정에 쓰지 않는다)."""
    species = set()
    for path in DEXES:
        with open(path, encoding="utf-8") as f:
            for entry in json.load(f)["entries"]:
                name = entry.split(":")[-1]
                if "-" not in name:
                    species.add(name)
    return species


def keeps_spawn(z, name, dex):
    """스폰 파일의 모든 스폰이 속성 없는 회화 도감 종일 때만 남긴다."""
    try:
        spawns = json.loads(z.read(name).decode("utf-8-sig")).get("spawns", [])
    except Exception:
        return False
    pokemon = [str(s.get("pokemon") or "").split() for s in spawns]
    return bool(pokemon) and all(len(p) == 1 and p[0].split(":")[-1] in dex for p in pokemon)


def target_of(z, name):
    try:
        data = json.loads(z.read(name).decode("utf-8-sig"))
    except Exception:
        return None, None
    target = str(data.get("target") or name.rsplit("/", 1)[1][:-5]).split(":")[-1]
    return target, data


def main(ccc_path, cobblemon_jar, *args):
    excludes = [a.split("=", 1)[1] for a in args if a.startswith("--exclude=")]
    mod_dirs = [a for a in args if not a.startswith("--exclude=")]
    ccc = zipfile.ZipFile(ccc_path)
    dex = dex_species()
    ccc_ids = {json.loads(ccc.read("fabric.mod.json"))["id"]}
    others, implemented = set(), set()
    jars = [cobblemon_jar] + [j for d in mod_dirs for j in glob.glob(os.path.join(d, "*.jar"))]
    for jar in jars:
        if any(e in os.path.basename(jar) for e in excludes):
            continue
        try:
            z = zipfile.ZipFile(jar)
        except Exception:
            continue
        try:
            # fabric.mod.json 에 BOM·주석이 있는 모드가 있어 실패해도 그 jar 는 계속 검사한다.
            if json.loads(z.read("fabric.mod.json").decode("utf-8-sig")).get("id") in ccc_ids:
                continue
        except Exception:
            pass
        others.update(z.namelist())
        for n in z.namelist():
            if re.search(r"/species(_additions)?/.*\.json$", n):
                target, data = target_of(z, n)
                if data is not None and str(data.get("implemented")).lower() == "true":
                    implemented.add(target)

    # Cobblemon 은 모델/애니메이션/포저를 폴더가 아니라 파일 이름으로 식별한다. 그래서 CCC 가 다른 폴더
    # (예: 1016_fezandipiti/ 와 1016_ferandipiti/)에 같은 이름의 파일을 두면 팩 순서와 상관없이 덮어쓴다.
    bedrock = re.compile(r"assets/cobblemon/bedrock/pokemon/(models|animations|posers)/(?:.+/)?([^/]+)$")
    other_names = {m.groups() for m in map(bedrock.match, others) if m}

    hide = {}
    for n in ccc.namelist():
        if not n.endswith(".json") or n in others:
            continue
        if n.startswith("assets/cobblemon/bedrock/pokemon/"):
            path = n[len("assets/cobblemon/"):]
            m = bedrock.match(n)
            if m and m.groups() in other_names:
                hide.setdefault("cobblemon", []).append(path)
            elif "/resolvers/" in n:
                # 다른 모드가 이미 구현한 종에 CCC 가 다른 이름(1_x_base)의 resolver 를 얹으면 order 가 높아
                # 그쪽이 쓰여 모델·크기가 섞인다. CCC 는 아무도 구현하지 않은 종만 채우게 한다.
                try:
                    species = str(json.loads(ccc.read(n).decode("utf-8-sig")).get("species", "")).split(":")[-1]
                except Exception:
                    continue
                if species in implemented:
                    hide.setdefault("cobblemon", []).append(path)
            continue
        if not n.startswith("data/"):
            continue
        _, ns, path = n.split("/", 2)
        if path.startswith("species_additions/"):
            target, _ = target_of(ccc, n)
            if target in implemented:
                hide.setdefault(ns, []).append(path)
        elif path.startswith("spawn_pool_world/") and not keeps_spawn(ccc, n, dex):
            hide.setdefault(ns, []).append(path)

    block = [
        {"namespace": ns, "path": "^(?:" + "|".join(re.escape(p) for p in sorted(paths)) + ")$"}
        for ns, paths in sorted(hide.items())
    ]
    meta = {
        "pack": {
            "description": "Wagyumon",
            "pack_format": 34,
            "supported_formats": [34, 48],
        },
        "filter": {"block": block},
    }
    with open(OUT, "w", encoding="utf-8", newline="\n") as f:
        json.dump(meta, f, ensure_ascii=False, indent=2)
        f.write("\n")
    for ns, paths in sorted(hide.items()):
        print(f"{ns}: {len(paths)}")
    print(f"total {sum(map(len, hide.values()))} -> {os.path.normpath(OUT)}")


if __name__ == "__main__":
    if len(sys.argv) < 4:
        sys.exit(__doc__)
    main(*sys.argv[1:])
