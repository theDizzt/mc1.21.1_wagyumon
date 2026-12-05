"""Complete Cobblemon Collection(CCC) 용 pack.mcmeta filter 생성기.

CCC 는 미구현 포켓몬 12종(회화 도감)을 채우려고 쓰지만, 이미 Cobblemon/Mega Showdown 등이 구현한 종에도
zzz_ccc_* species_additions 를 덮어 forms/riding 등을 바꾸고, 회화 도감 밖 포켓몬의 야생 스폰도 넣는다.
파일 경로가 CCC 에만 있는 것들은 팩 순서(ModPackOrder)로 막을 수 없으므로 여기서 만든 filter 로 숨긴다.

숨기는 것 (모두 CCC 에만 있는 경로일 때만):
  - 다른 모드/Cobblemon 이 이미 구현한 종을 대상으로 하는 species_additions
  - KEEP_SPAWNS 를 뺀 모든 야생 스폰 파일
다른 모드에도 같은 경로가 있는 파일은 숨기지 않는다 (filter 는 아래 팩 전부에 적용되므로).
그런 파일은 ModPackOrder 가 CCC 를 맨 아래로 내려 다른 모드 것이 이긴다.

사용법 (CCC 나 다른 포켓몬 모드를 바꾼 뒤 다시 실행):
  python -I scripts/gen_ccc_filter.py <modccc.jar> <cobblemon.jar> <mods 폴더> [<mods 폴더> ...]
결과는 src/main/resources/pack.mcmeta 에 쓴다.
"""
import glob
import json
import os
import re
import sys
import zipfile

KEEP_SPAWNS = {
    "0921_pawmi.json", "0922_pawmo.json", "0923_pawmot.json",
    "0797_celesteela_ccc.json", "0798_kartana_ccc.json",
}
OUT = os.path.join(os.path.dirname(__file__), "..", "src", "main", "resources", "pack.mcmeta")


def target_of(z, name):
    try:
        data = json.loads(z.read(name).decode("utf-8-sig"))
    except Exception:
        return None, None
    target = str(data.get("target") or name.rsplit("/", 1)[1][:-5]).split(":")[-1]
    return target, data


def main(ccc_path, cobblemon_jar, *mod_dirs):
    ccc = zipfile.ZipFile(ccc_path)
    ccc_ids = {json.loads(ccc.read("fabric.mod.json"))["id"]}
    others, implemented = set(), set()
    jars = [cobblemon_jar] + [j for d in mod_dirs for j in glob.glob(os.path.join(d, "*.jar"))]
    for jar in jars:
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

    hide = {}
    for n in ccc.namelist():
        if not n.startswith("data/") or not n.endswith(".json") or n in others:
            continue
        _, ns, path = n.split("/", 2)
        if path.startswith("species_additions/"):
            target, _ = target_of(ccc, n)
            if target in implemented:
                hide.setdefault(ns, []).append(path)
        elif path.startswith("spawn_pool_world/") and path.rsplit("/", 1)[1] not in KEEP_SPAWNS:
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
