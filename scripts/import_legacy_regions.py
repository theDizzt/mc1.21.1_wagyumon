"""Convert the existing bgm datapack to shared music + region config; never edits the server input.

python scripts/import_legacy_regions.py --server Cobblemon_1211 --output <new-directory>
Existing output files are refused so hand-entered song/game titles cannot be overwritten.
"""
import argparse
import json
import re
from pathlib import Path


def convert(server: Path) -> tuple[dict, dict]:
    functions = server / "world/datapacks/bgm/data/bgm/function"
    tick = (functions / "tick.mcfunction").read_text(encoding="utf-8-sig")
    switch = (functions / "switch.mcfunction").read_text(encoding="utf-8-sig")
    names, descriptions, sounds = {}, {}, {}
    for line in switch.splitlines():
        zone_match = re.search(r"bgmZone matches (\d+) run (.*)", line)
        if not zone_match:
            continue
        zone, command = int(zone_match[1]), zone_match[2]
        title = re.fullmatch(r"title @s (title|subtitle) (.+)", command)
        sound = re.match(r"playsound minecraft:custom\.(bgm\d+) music", command)
        if title:
            value = json.loads(title[2])["text"]
            (names if title[1] == "title" else descriptions)[zone] = "" if value == "장소 설명" else value
        if sound:
            sounds[zone] = sound[1]

    regions = {}
    comment = ""
    order = 0
    for line in tick.splitlines():
        if line.startswith("# "):
            comment = line[2:]
        match = re.fullmatch(r"execute as @a\[([^]]+)\] run scoreboard players set @s bgmZone (\d+)", line)
        if not match:
            continue
        coordinates = {key: int(value) for key, value in (pair.split("=") for pair in match[1].split(","))}
        if set(coordinates) != {"x", "y", "z", "dx", "dy", "dz"}:
            raise ValueError(f"Unsupported selector: {line}")
        order += 1
        zone = int(match[2])
        region = regions.setdefault(zone, {
            "id": f"zone{zone:02}", "name": names.get(zone, comment),
            "description": descriptions.get(zone, ""), "dimension": "minecraft:overworld",
            "priority": order, "music": sounds.get(zone, ""), "announce": zone in names,
            "shapes": [], "properties": {"legacyZone": zone},
        })
        region["priority"] = order
        # Minecraft selectors add one block to the positive side, including negative deltas.
        region["shapes"].append({
            "type": "cuboid",
            "min": [coordinates[axis] + min(0, coordinates[f"d{axis}"]) for axis in "xyz"],
            "max": [coordinates[axis] + max(0, coordinates[f"d{axis}"]) + 1 for axis in "xyz"],
            "intersectPlayer": True,
        })
    if not regions:
        raise ValueError("No legacy regions found")
    music_ids = sorted({r["music"] for r in regions.values() if r["music"]})
    region_config = {
        "schemaVersion": 1, "enabled": False, "checkIntervalTicks": 5,
        "showTitles": True, "showMusicInSubtitle": True, "musicEnabled": True,
        "regions": list(regions.values()),
    }
    music_config = {"schemaVersion": 1, "tracks": [
        {"id": music_id, "title": "", "gameTitle": "", "file": f"{music_id}.ogg",
         "introFile": "", "volume": 0.3, "fadeTicks": 10, "loop": True,
         "loopStartSeconds": 0, "loopEndSeconds": 0}
        for music_id in music_ids
    ]}
    return region_config, music_config


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--server", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    destination = args.output.resolve()
    outputs = [destination / "regions.json", destination / "music.json"]
    if any(path.exists() for path in outputs):
        parser.error("Output already exists; choose a new directory to preserve edits")
    regions, music = convert(args.server.resolve())
    destination.mkdir(parents=True, exist_ok=True)
    for path, data in zip(outputs, (regions, music)):
        with path.open("x", encoding="utf-8", newline="\n") as stream:
            json.dump(data, stream, ensure_ascii=False, indent=2)
            stream.write("\n")
    print(f"Imported {len(regions['regions'])} regions / {sum(len(r['shapes']) for r in regions['regions'])} boxes / {len(music['tracks'])} shared tracks -> {destination}")


if __name__ == "__main__":
    main()
