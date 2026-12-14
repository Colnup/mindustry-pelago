#!/usr/bin/env python3
"""Build the shared game_data.json used by both the Archipelago world and the Mindustry mod.

Input: the JSON written by tools/dump/DumpGameData.java and the game's desktop.jar (for English names).
Output: apworld/mindustry/data/game_data.json and mod/assets/archipelago/game_data.json (identical files).

Item and location ids are assigned in tech tree order and must never be reused for something else
once a release is out; bump DATA_VERSION whenever the tables change. Serpulo comes first (its ids are those of
data version 1), Erekir after it.

Every node has a "key", unique across planets: the content name on Serpulo, "erekir:<name>" on Erekir (both trees
contain graphite, silicon, water and so on). Parents and objectives refer to keys of the same planet.
"""
import argparse
import json
import sys
import zipfile
from pathlib import Path

DATA_VERSION = 3
ITEM_ID_BASE = 0x6D696E0000       # "min" followed by 16 bits
LOCATION_ID_BASE = 0x6D696E0000

# Blocks the player starts with, per planet. Without them nothing can be built on the first sector:
# on Erekir the plasma bore needs power, from a turbine condenser on a vent carried by beam nodes.
STARTING_CONTENT = {
    "serpulo": ["conveyor", "mechanical-drill", "duo"],
    "erekir": ["duct", "plasma-bore", "turbine-condenser", "beam-node"],
}
FIRST_SECTOR = {"serpulo": "groundZero", "erekir": "onset"}
ROOT_CONTENT = {"serpulo": "core-shard", "erekir": "core-bastion"}

# Filler: resources delivered to the core of the sector being played, on whichever planet uses that resource.
# (resource, amount, weight, planets whose multiworlds include it)
FILLER = [
    ("copper", 1000, 30),
    ("lead", 1000, 25),
    ("graphite", 500, 15),
    ("silicon", 500, 12),
    ("metaglass", 400, 8),
    ("titanium", 400, 6),
    ("thorium", 250, 2),
    ("plastanium", 150, 1),
    ("phase-fabric", 100, 1),
]
FILLER_PLANETS = {
    "copper": ["serpulo"], "lead": ["serpulo"], "metaglass": ["serpulo"], "titanium": ["serpulo"],
    "plastanium": ["serpulo"],
    "graphite": ["serpulo", "erekir"], "silicon": ["serpulo", "erekir"], "thorium": ["serpulo", "erekir"],
    "phase-fabric": ["serpulo", "erekir"],
}
# Added after the Serpulo tables, so the ids above never move.
EREKIR_FILLER = [
    ("beryllium", 1000, 30),
    ("tungsten", 400, 10),
    ("oxide", 200, 4),
    ("carbide", 100, 2),
    ("surge-alloy", 150, 1),
]

# Progressive items: each copy unlocks the next tier. (name, planet, option that turns it on or None for always, tiers)
# The tier blocks and units stop being items of their own while their progressive item is in use.
PROGRESSIVE = [
    ("Progressive Ground Units", "serpulo", None, ["dagger", "mace", "fortress", "scepter", "reign"]),
    ("Progressive Support Mechs", "serpulo", None, ["nova", "pulsar", "quasar", "vela", "corvus"]),
    ("Progressive Insectoids", "serpulo", None, ["crawler", "atrax", "spiroct", "arkyid", "toxopid"]),
    ("Progressive Air Units", "serpulo", None, ["flare", "horizon", "zenith", "antumbra", "eclipse"]),
    ("Progressive Support Air Units", "serpulo", None, ["mono", "poly", "mega", "quad", "oct"]),
    ("Progressive Naval Units", "serpulo", None, ["risso", "minke", "bryde", "sei", "omura"]),
    ("Progressive Support Naval Units", "serpulo", None, ["retusa", "oxynoe", "cyerce", "aegires", "navanax"]),
    ("Progressive Reconstructors", "serpulo", None,
     ["additive-reconstructor", "multiplicative-reconstructor", "exponential-reconstructor", "tetrative-reconstructor"]),
    ("Progressive Drills", "serpulo", "progressive_drills", ["pneumatic-drill", "laser-drill", "blast-drill"]),
    ("Progressive Generators", "serpulo", "progressive_generators",
     ["combustion-generator", "steam-generator", "thermal-generator", "differential-generator", "thorium-reactor",
      "impact-reactor", "rtg-generator"]),
    ("Progressive Pumps", "serpulo", "progressive_pumps", ["mechanical-pump", "rotary-pump", "impulse-pump"]),
    ("Progressive Tanks", "erekir", None, ["locus", "precept", "vanquish", "conquer"]),
    ("Progressive Ships", "erekir", None, ["elude", "avert", "obviate", "quell", "disrupt"]),
    ("Progressive Mechs", "erekir", None, ["merui", "cleroi", "anthicus", "tecta", "collaris"]),
    ("Progressive Drills (Erekir)", "erekir", "progressive_drills", ["impact-drill", "large-plasma-bore", "eruption-drill"]),
    ("Progressive Generators (Erekir)", "erekir", "progressive_generators",
     ["chemical-combustion-chamber", "pyrolysis-generator", "flux-reactor", "neoplasia-reactor"]),
]

# Items that do something in game instead of unlocking content. (name, effect, classification, planets)
EFFECTS = [
    ("Nothing", "nothing", "filler", ["serpulo", "erekir"]),
    ("Construction Speed Buff", "construction_speed", "useful", ["serpulo", "erekir"]),
    ("Research Discount Buff", "research_discount", "useful", ["serpulo", "erekir"]),
    ("Factory Malfunction Trap", "factory_malfunction", "trap", ["serpulo", "erekir"]),
    ("Launch Wave Trap", "launch_wave", "trap", ["serpulo"]),
]

ROOT = Path(__file__).resolve().parent.parent


def read_bundle(jar: Path) -> dict:
    with zipfile.ZipFile(jar) as z:
        text = z.read("bundles/bundle.properties").decode("utf-8")
    out = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, value = line.split("=", 1)
        out[key.strip()] = value.strip()
    return out


def display_name(bundle: dict, ctype: str, name: str) -> str:
    key = {"block": "block", "unit": "unit", "item": "item", "liquid": "liquid", "sector": "sector"}[ctype]
    value = bundle.get(f"{key}.{name}.name")
    if not value:
        sys.exit(f"No English name for {ctype} {name}")
    return value


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("dump", type=Path)
    parser.add_argument("jar", type=Path)
    args = parser.parse_args()

    dump = json.loads(args.dump.read_text())
    bundle = read_bundle(args.jar)
    trees = {"serpulo": dump["nodes"], "erekir": dump["erekir"]["nodes"]}

    nodes = []
    for planet, tree in trees.items():
        prefix = "" if planet == "serpulo" else f"{planet}:"
        names = {n["name"] for n in tree}
        root = tree[0]
        assert root["parent"] is None and root["name"] == ROOT_CONTENT[planet], f"{planet} tree root must be {ROOT_CONTENT[planet]}"
        for n in tree:
            n["planet"] = planet
            n["key"] = prefix + n["name"]
            n["display"] = display_name(bundle, n["type"], n["name"])
            if n["parent"] is not None:
                if n["parent"] not in names:
                    sys.exit(f"{n['name']} has unknown parent {n['parent']}")
                n["parent"] = prefix + n["parent"]
            for objective in n["objectives"]:
                if objective[0] == "on_planet":
                    continue
                if objective[1] not in names:
                    sys.exit(f"{n['name']} on {planet} has an objective on {objective[1]}, which is not in that tree")
                objective[1] = prefix + objective[1]
            nodes.append(n)
    by_key = {n["key"]: n for n in nodes}
    assert len(by_key) == len(nodes), "duplicate node keys"

    items = []
    locations = []
    item_names = set()
    location_names = set()

    def add_item(name, kind, content, **extra):
        if name in item_names:
            sys.exit(f"duplicate item name {name}")
        item_names.add(name)
        items.append({"id": ITEM_ID_BASE + len(items), "name": name, "kind": kind, "content": content, **extra})

    def add_content_items(planet):
        for n in nodes:
            if n["planet"] != planet or n["parent"] is None:
                continue
            if n["type"] in ("block", "unit"):
                add_item(n["display"], n["type"], n["name"], node=n["key"], planet=planet)
            elif n["type"] == "sector" and n["name"] != FIRST_SECTOR[planet]:
                add_item(n["display"], "sector", n["name"], node=n["key"], planet=planet)

    def add_filler(table, planets_of):
        for content, amount, weight in table:
            add_item(f"{display_name(bundle, 'item', content)} Shipment", "filler", content,
                     amount=amount, weight=weight, planets=planets_of(content))

    def add_locations(planet):
        prefix = {"block": "Research", "unit": "Research", "sector": "Capture", "item": "Produce", "liquid": "Produce"}
        for n in nodes:
            if n["planet"] != planet or n["parent"] is None:
                continue
            name = f"{prefix[n['type']]} {n['display']}"
            if name in location_names:
                name = f"{name} ({planet.capitalize()})"  # graphite, silicon, water... exist on both planets
            if name in location_names:
                sys.exit(f"duplicate location name {name}")
            location_names.add(name)
            n["location"] = LOCATION_ID_BASE + len(locations)
            locations.append({"id": n["location"], "name": name, "node": n["key"], "planet": planet})

    add_content_items("serpulo")
    add_filler(FILLER, lambda content: FILLER_PLANETS[content])
    add_locations("serpulo")
    add_content_items("erekir")
    add_filler(EREKIR_FILLER, lambda content: ["erekir"])
    add_locations("erekir")

    # data version 3: progressive and effect items, after everything above so those ids never move
    for name, planet, option, tiers in PROGRESSIVE:
        keys = [t if planet == "serpulo" else f"{planet}:{t}" for t in tiers]
        for key in keys:
            if key not in by_key or by_key[key]["type"] not in ("block", "unit"):
                sys.exit(f"{name}: {key} is not a block or unit of the {planet} tree")
        starts = STARTING_CONTENT[planet]
        if any(t in starts for t in tiers):
            sys.exit(f"{name} contains a starting block")
        add_item(name, "progressive", "", planet=planet, option=option, tiers=keys)
    tier_owner = {}
    for item in items:
        for key in item.get("tiers", []):
            if key in tier_owner:
                sys.exit(f"{key} is in two progressive items")
            tier_owner[key] = item["name"]
    for name, effect, classification, planets in EFFECTS:
        add_item(name, "effect", effect, classification=classification, planets=planets)

    # tutorial objectives of the preset maps: their content must be in the same planet's tree
    sector_planet = {n["name"]: n["planet"] for n in nodes if n["type"] == "sector"}
    map_objectives = {}
    for sector, objectives in dump["map_objectives"].items():
        if sector not in sector_planet:
            continue  # presets outside the Archipelago trees
        planet = sector_planet[sector]
        for _kind, content in objectives:
            key = content if planet == "serpulo" else f"{planet}:{content}"
            if key not in by_key:
                sys.exit(f"map objective on {sector} needs {content}, which is not in the {planet} tree")
        map_objectives[sector] = objectives

    for planet, starts in STARTING_CONTENT.items():
        for start in starts:
            assert by_key[start if planet == "serpulo" else f"{planet}:{start}"]["type"] == "block", start

    data = {
        "data_version": DATA_VERSION,
        "game_build": dump["game_build"],
        "starting_content": STARTING_CONTENT,
        "first_sector": FIRST_SECTOR,
        "items": items,
        "locations": locations,
        "nodes": nodes,
        "sector_resources": dump["sector_resources"],
        "map_objectives": map_objectives,
        "erekir": {
            "hardness": dump["erekir"]["hardness"],
            "blocks": dump["erekir"]["blocks"],
            "sector_features": dump["erekir"]["sector_features"],
            "sector_loadouts": dump["erekir"]["sector_loadouts"],
        },
    }
    text = json.dumps(data, indent=1, sort_keys=False) + "\n"
    for target in (ROOT / "apworld/mindustry/data/game_data.json", ROOT / "mod/assets/archipelago/game_data.json"):
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(text)
        print(f"wrote {target.relative_to(ROOT)}: {len(items)} items, {len(locations)} locations")


if __name__ == "__main__":
    main()
