"""Requirement model for the Serpulo and Erekir campaigns.

Every location needs a fixed set of "atoms": all of them must be held. An atom is either a real
Archipelago item (a block, unit or sector unlock) or an event item:

* "<Sector> Captured": the sector can be captured.
* "<Resource> Available" (Serpulo) / "<Resource> Available (Erekir)": the resource or liquid can be produced.
* "Power Available" / "Power Available (Erekir)": the player can generate electricity on that planet.
* "Heat Available (Erekir)": the player can run an Erekir heater.

Resource, power and heat events are the only place with alternatives (OR); everything else is a plain AND,
which keeps the rules easy to check. All game facts (tree shape, research costs, objectives, power use,
what is on each sector map, and for Erekir what every production block consumes and makes) come from
data/game_data.json, which is extracted from the game itself.

On both planets a sector's resources count once the sector can be played: the first sector from the start, any other
one with its item once the first sector is captured (launching needs a captured sector), and on Erekir also the
resources its map's landing loadout asks for. Sector captures add the map's visible tutorial objectives (Ground
Zero's copper walls and scatter, The Onset's breach and stell...). Serpulo production uses hand-written recipes;
Erekir production comes straight from the dumped block data.
"""
from typing import Dict, FrozenSet, Iterable, List, Set, Tuple

from .data import (EREKIR, FIRST_SECTOR, ITEM_BY_CONTENT, MAP_OBJECTIVES, NODE_BY_NAME, NODES, SECTOR_RESOURCES,
                   STARTING_ITEM_NAMES, planet_key)

POWER = "Power Available"
EREKIR_POWER = "Power Available (Erekir)"
EREKIR_HEAT = "Heat Available (Erekir)"
GROUND_ZERO = "groundZero"
POWER_EVENTS = {"serpulo": POWER, "erekir": EREKIR_POWER}

# ---------------------------------------------------------------------------------------------------------------
# Serpulo (hand-written tables, checked against build 160.8)

# Drill tiers in build 160.8: mechanical 2, pneumatic 3, laser 4 (laser drill uses power).
# Item hardness: copper 1, lead 1, scrap 0, sand 0, coal 2, titanium 3, thorium 4.
EXTRACTION: Dict[str, Set[str]] = {
    "copper": {"mechanical-drill"},
    "lead": {"mechanical-drill"},
    "scrap": {"mechanical-drill"},
    "sand": {"mechanical-drill"},
    "coal": {"mechanical-drill"},
    "titanium": {"pneumatic-drill"},
    "thorium": {"laser-drill", POWER},
    "water": {"mechanical-pump"},
    "oil": {"mechanical-pump"},
}

# Factory recipes (inputs and power use match the game's consumers in build 160.8).
RECIPES: Dict[str, List[Set[str]]] = {
    "sand": [{"pulverizer", "scrap", POWER}],
    "water": [{"water-extractor", POWER}],
    "graphite": [{"graphite-press", "coal"}],
    "silicon": [{"silicon-smelter", "coal", "sand", POWER}],
    "metaglass": [{"kiln", "lead", "sand", POWER}],
    "spore-pod": [{"cultivator", "water", POWER}],
    "oil": [{"spore-press", "spore-pod", POWER}, {"oil-extractor", "sand", "water", POWER}],
    "plastanium": [{"plastanium-compressor", "titanium", "oil", POWER}],
    "pyratite": [{"pyratite-mixer", "coal", "lead", "sand", POWER}],
    "blast-compound": [{"blast-mixer", "pyratite", "spore-pod", POWER}],
    "cryofluid": [{"cryofluid-mixer", "titanium", "water", POWER}],
    "slag": [{"melter", "scrap", POWER}],
    "phase-fabric": [{"phase-weaver", "thorium", "sand", POWER}],
    "surge-alloy": [{"surge-smelter", "copper", "lead", "titanium", "silicon", POWER}],
}

# Power node to connect things, plus a generator and its fuel.
POWER_SOURCES: List[Set[str]] = [
    {"power-node", "combustion-generator", "coal"},
    {"power-node", "solar-panel"},
]

# ---------------------------------------------------------------------------------------------------------------
# Erekir

# What it takes to fight on Erekir, where most sectors are won by destroying enemy bases:
# the first turret and the first unit, which the game asks for before anything else.
EREKIR_COMBAT = ["breach", "stell"]


def planet_nodes(planet: str, types: Iterable[str]) -> List[str]:
    types = set(types)
    return [node["key"] for node in NODES if node["planet"] == planet and node["type"] in types]


RESOURCES: List[str] = planet_nodes("serpulo", ("item", "liquid"))
SECTORS: List[str] = planet_nodes("serpulo", ("sector",))
EREKIR_RESOURCES: List[str] = planet_nodes("erekir", ("item", "liquid"))
EREKIR_SECTORS: List[str] = planet_nodes("erekir", ("sector",))
ALL_RESOURCES: List[str] = RESOURCES + EREKIR_RESOURCES
ALL_SECTORS: List[str] = SECTORS + EREKIR_SECTORS


def resource_event(resource: str) -> str:
    node = NODE_BY_NAME[resource]
    suffix = "" if node["planet"] == "serpulo" else f" ({node['planet'].capitalize()})"
    return f"{node['display']} Available{suffix}"


def captured_event(sector: str) -> str:
    return f"{NODE_BY_NAME[sector]['display']} Captured"


def _atom(name: str) -> str:
    """Translate a node key or an event name into the item/event name the rules check for."""
    if name in (POWER, EREKIR_POWER, EREKIR_HEAT):
        return name
    node = NODE_BY_NAME[name]
    if node["type"] in ("item", "liquid"):
        return resource_event(name)
    if node["type"] == "sector":
        return captured_event(name)
    return ITEM_BY_CONTENT[name]["name"]


def _atoms(names) -> FrozenSet[str]:
    return frozenset(_atom(name) for name in names)


_build_cache: Dict[str, FrozenSet[str]] = {}


def build_atoms(content: str) -> FrozenSet[str]:
    """What it takes to actually build (and run) a block, or produce a unit."""
    if content in _build_cache:
        return _build_cache[content]
    node = NODE_BY_NAME[content]
    planet = node["planet"]
    atoms: Set[str] = set()
    if content in ITEM_BY_CONTENT:
        atoms.add(ITEM_BY_CONTENT[content]["name"])
    starting = content in ITEM_BY_CONTENT and ITEM_BY_CONTENT[content]["name"] in STARTING_ITEM_NAMES[planet]
    for objective in ([] if starting and planet == "erekir" else node["objectives"]):
        if objective[0] == "research":
            if objective[2] in ("item", "liquid"):
                atoms.add(resource_event(objective[1]))
            elif node["type"] == "unit" and objective[2] in ("block", "unit"):
                # units need their reconstructors
                atoms |= build_atoms(objective[1])
    if node["type"] == "block" and node["consumes_power"]:
        atoms.add(POWER_EVENTS[planet])
    if planet == "erekir" and not starting:
        # Erekir: the materials to build it (blocks), or to produce it (units, by their research cost).
        # Starting blocks are paid for from the resources the landing core comes with, so the first beryllium
        # can be mined (the plasma bore needs power, and every power block costs beryllium).
        costs = node.get("build", []) if node["type"] == "block" else node["research"]
        for item, _amount in costs:
            atoms.add(resource_event(planet_key(planet, item)))
    if node["type"] == "unit":
        parent = NODE_BY_NAME[node["parent"]]
        if parent["type"] in ("block", "unit"):
            # the factory, or the unit that gets upgraded into this one
            atoms |= build_atoms(parent["key"])
    result = frozenset(atoms)
    _build_cache[content] = result
    return result


def first_sector(planet: str) -> str:
    return planet_key(planet, FIRST_SECTOR[planet])


def _landed(sector: str) -> Set[str]:
    """Being able to play on a sector.

    The first sector of a planet can always be played. Any other sector needs its item, and the game only lets you
    launch there from a sector of yours that has a core and is no longer under attack, which means a captured one;
    the first capture is always the first sector, so it must be captured. On Erekir the sector launched from must
    also hold the resources the destination's map asks for (PlanetGenerator.findLaunchCandidate)."""
    node = NODE_BY_NAME[sector]
    planet = node["planet"]
    if node["name"] == FIRST_SECTOR[planet]:
        return set()
    atoms = {ITEM_BY_CONTENT[sector]["name"], captured_event(first_sector(planet))}
    if planet == "erekir":
        for item, _amount in EREKIR["sector_loadouts"].get(node["name"], []):
            atoms.add(resource_event(planet_key(planet, item)))
    return atoms


def _serpulo_resource_alternatives() -> Dict[str, List[FrozenSet[str]]]:
    alternatives: Dict[str, List[FrozenSet[str]]] = {resource: [] for resource in RESOURCES}
    for sector in SECTORS:
        # ores are mined while playing the sector, and research draws from every core on the planet
        where = _landed(sector)
        for resource in SECTOR_RESOURCES.get(sector, []):
            if resource in EXTRACTION and resource in alternatives:
                alternatives[resource].append(_atoms(EXTRACTION[resource]) | where)
    for resource, recipes in RECIPES.items():
        for recipe in recipes:
            alternatives[resource].append(_atoms(recipe))
    return alternatives


def _erekir_alternatives() -> Dict[str, List[FrozenSet[str]]]:
    """Ways to make each Erekir resource, power and heat, derived from the dumped production blocks."""
    hardness: Dict[str, int] = EREKIR["hardness"]
    features: Dict[str, List[str]] = EREKIR["sector_features"]

    def key(name: str) -> str:
        return planet_key("erekir", name)

    outputs: Dict[str, List[FrozenSet[str]]] = {r: [] for r in EREKIR_RESOURCES}
    outputs[EREKIR_POWER] = []
    outputs[EREKIR_HEAT] = []
    node_atoms = build_atoms(key("beam-node"))

    def add(target: str, atoms: Set[str]) -> None:
        if target not in (EREKIR_POWER, EREKIR_HEAT):
            target = key(target)
            if target not in outputs:
                return  # a byproduct that is not in the tree
            atoms = atoms - {resource_event(target)}
        else:
            atoms = atoms - {target}
        option = frozenset(atoms)
        if option not in outputs[target]:
            outputs[target].append(option)

    def sectors_with(feature: str) -> List[str]:
        return [s for s in EREKIR_SECTORS if feature in features.get(NODE_BY_NAME[s]["name"], [])]

    for block, info in EREKIR["blocks"].items():
        kind = info["kind"]
        if kind == "power_node":
            continue
        base: Set[str] = set(build_atoms(key(block)))
        base |= {resource_event(key(i)) for i in info["inputs"]}
        if info["power"]:
            base.add(EREKIR_POWER)
        if info.get("heat", 0) > 0:
            base.add(EREKIR_HEAT)
        bases = [base | {resource_event(key(i))} for i in info["any_input"]] or [base]
        for atoms in bases:
            if kind in ("floor_drill", "wall_drill"):
                layer = "floor" if kind == "floor_drill" else "wall"
                for resource, hard in hardness.items():
                    if hard > info["tier"] or resource in info["blocked"]:
                        continue
                    for sector in sectors_with(f"{layer}:{resource}"):
                        add(resource, atoms | _landed(sector))
            elif kind == "wall_crafter":
                for sector in sectors_with(f"wall_attr:{info['attribute']}"):
                    add(info["output"], atoms | _landed(sector))
            elif kind == "pump":
                for liquid in EREKIR_RESOURCES:
                    name = NODE_BY_NAME[liquid]["name"]
                    for sector in sectors_with(f"liquid:{name}"):
                        add(name, atoms | _landed(sector))
            elif kind == "solid_pump":
                where = sectors_with(f"floor_attr:{info['attribute']}") if info["attribute"] else [None]
                for sector in where:
                    add(info["output"], atoms | (_landed(sector) if sector else set()))
            elif kind == "thermal":
                for sector in sectors_with(f"floor_attr:{info['attribute']}"):
                    here = atoms | _landed(sector)
                    add(EREKIR_POWER, here | node_atoms)
                    for out in info["outputs"]:
                        add(out, here)
            elif kind in ("crafter", "heat_producer", "generator"):
                if info.get("attribute") and info.get("base_efficiency", 1) <= 0:
                    where = [atoms | _landed(s) for s in sectors_with(f"floor_attr:{info['attribute']}")]
                else:
                    where = [atoms]
                for here in where:
                    for out in info["outputs"]:
                        add(out, here)
                    if kind == "heat_producer":
                        add(EREKIR_HEAT, here)
                    if kind == "generator":
                        add(EREKIR_POWER, here | node_atoms)
            else:
                raise ValueError(f"Unknown Erekir block kind {kind} for {block}")
    return outputs


_EREKIR = _erekir_alternatives()

RESOURCE_ALTERNATIVES: Dict[str, List[FrozenSet[str]]] = _serpulo_resource_alternatives()
RESOURCE_ALTERNATIVES.update({r: _EREKIR[r] for r in EREKIR_RESOURCES})
for _resource, _options in RESOURCE_ALTERNATIVES.items():
    if not _options:
        raise ValueError(f"No way to obtain {_resource}")

POWER_ALTERNATIVES: Dict[str, List[FrozenSet[str]]] = {
    POWER: [_atoms(source) for source in POWER_SOURCES],
    EREKIR_POWER: _EREKIR[EREKIR_POWER],
    EREKIR_HEAT: _EREKIR[EREKIR_HEAT],
}
"""Power and heat events and their alternatives."""
PLANET_EVENTS: Dict[str, List[str]] = {"serpulo": [POWER], "erekir": [EREKIR_POWER, EREKIR_HEAT]}


def _map_objective_atoms(planet: str, kind: str, name: str) -> Set[str]:
    """One visible tutorial objective of a sector map (they gate waves or the enemy base, e.g. Ground Zero's
    "build 6 copper walls" and "build a scatter" come before waves are allowed)."""
    key = planet_key(planet, name)
    node = NODE_BY_NAME[key]
    if kind == "item":
        return {resource_event(key)}
    if kind == "research":
        if node["always_unlocked"] or node["parent"] is None:
            return set()
        if node["type"] in ("item", "liquid"):
            return {resource_event(key)}
        return {ITEM_BY_CONTENT[key]["name"]}
    if kind in ("build", "unit"):
        atoms = set(build_atoms(key))
        costs = node.get("build", []) if node["type"] == "block" else node["research"]
        for item, _amount in costs:
            atoms.add(resource_event(planet_key(planet, item)))
        return atoms
    raise ValueError(f"Unknown map objective {kind} {name}")


def _capture_atoms(sector: str) -> FrozenSet[str]:
    """The sector's unlock item, plus everything the game lists as preparation for it and the map's own
    tutorial objectives."""
    node = NODE_BY_NAME[sector]
    planet = node["planet"]
    atoms: Set[str] = set(STARTING_ITEM_NAMES[planet])
    atoms |= _landed(sector)
    if planet == "erekir":
        for content in EREKIR_COMBAT:
            atoms |= build_atoms(planet_key(planet, content))
    for kind, content in MAP_OBJECTIVES.get(node["name"], []):
        atoms |= _map_objective_atoms(planet, kind, content)
    for objective in node["objectives"]:
        kind, target = objective[0], objective[1]
        if kind == "on_planet":
            continue
        if kind in ("capture", "on_sector"):
            atoms.add(captured_event(target))
        elif kind == "produce" or (kind == "research" and objective[2] in ("item", "liquid")):
            atoms.add(resource_event(target))
        elif kind == "research":
            atoms |= build_atoms(target)
        else:
            raise ValueError(f"Unknown objective {objective} on {sector}")
    atoms.discard(captured_event(sector))
    return frozenset(atoms)


CAPTURE_ATOMS: Dict[str, FrozenSet[str]] = {sector: _capture_atoms(sector) for sector in ALL_SECTORS}


def _node_atoms(sector_checks: bool = True) -> Dict[str, FrozenSet[str]]:
    """Requirements of each check in the Archipelago research trees, including all of its parents.

    In game a check can be researched once its parent check is done, its research cost can be paid
    from the cores of the planet's sectors, and every objective the game lists for the original node is met.
    Objectives on content the game always treats as unlocked are met from the start.
    Sector checks also need that sector captured, unless sectors are not checks (sector_checks False): then
    researching a sector's entry unlocks the sector, as in the normal game.
    """
    result: Dict[str, FrozenSet[str]] = {}
    for node in NODES:
        if node["parent"] is None:
            continue
        planet = node["planet"]
        atoms: Set[str] = set()
        if NODE_BY_NAME[node["parent"]]["parent"] is not None:
            atoms |= result[node["parent"]]  # parents always come first in tree order
        for item, _amount in node["research"]:
            atoms.add(resource_event(planet_key(planet, item)))
        for objective in node["objectives"]:
            kind, target = objective[0], objective[1]
            if kind == "on_planet":
                continue  # researching from that planet's tree is enough
            if kind in ("capture", "on_sector"):
                atoms.add(captured_event(target))
            elif kind in ("research", "produce"):
                if NODE_BY_NAME.get(target, {}).get("always_unlocked"):
                    continue  # the game counts these as done from the start (copper, sand, water)
                atoms.add(_atom(target))
            else:
                raise ValueError(f"Unknown objective {objective} on {node['key']}")
        if node["type"] == "sector" and sector_checks:
            atoms.add(captured_event(node["key"]))
        result[node["key"]] = frozenset(atoms)
    return result


NODE_ATOMS: Dict[str, FrozenSet[str]] = _node_atoms()
NODE_ATOMS_VANILLA_SECTORS: Dict[str, FrozenSet[str]] = _node_atoms(sector_checks=False)
"""Requirements of each tree entry when sectors are not checks (sectors_as_locations off)."""


def sector_unlocked_event(sector: str) -> str:
    return f"{NODE_BY_NAME[sector]['display']} Unlocked"


SECTOR_UNLOCK_ATOMS: Dict[str, FrozenSet[str]] = {
    sector: NODE_ATOMS_VANILLA_SECTORS[sector] for sector in ALL_SECTORS
    if NODE_BY_NAME[sector]["name"] != FIRST_SECTOR[NODE_BY_NAME[sector]["planet"]]
}
"""Without sector items, a sector is unlocked by researching its tree entry: these are that entry's requirements.
Rules swap each sector item for the "<Sector> Unlocked" event."""

# ---------------------------------------------------------------------------------------------------------------
# Military level (military_level_tracking): turrets, walls, support blocks and units are worth points once they
# can be built and run, and the harder sectors need a minimum score. Points and thresholds follow the original
# Mindustry Archipelago randomizer.

MILITARY_POINTS: Dict[str, Dict[str, int]] = {
    "serpulo": {
        "hail": 1, "arc": 1, "scorch": 1, "parallax": 1, "wave": 1, "lancer": 3, "salvo": 3, "swarmer": 5,
        "ripple": 4, "tsunami": 4, "fuse": 4, "meltdown": 10, "foreshadow": 10, "cyclone": 4, "spectre": 10,
        "segment": 10, "mender": 2, "mend-projector": 3, "shock-mine": 2,
    },
    "erekir_defense": {
        "diffuse": 1, "sublimate": 2, "disperse": 3, "afflict": 4, "scathe": 4, "titan": 4, "malign": 8, "lustre": 8,
        "smite": 10, "tungsten-wall": 1, "reinforced-surge-wall": 3, "carbide-wall": 5, "shielded-wall": 10,
        "regen-projector": 3, "build-tower": 4, "shockwave-tower": 8,
    },
    "erekir_units": {
        "elude": 1, "avert": 2, "obviate": 3, "quell": 4, "disrupt": 5, "merui": 1, "cleroi": 2, "anthicus": 3,
        "tecta": 4, "collaris": 5, "locus": 2, "precept": 3, "vanquish": 4, "conquer": 5,
    },
}
_MILITARY_PLANET = {"serpulo": "serpulo", "erekir_defense": "erekir", "erekir_units": "erekir"}

MILITARY_SECTOR_SCORES: Dict[str, Dict[str, int]] = {
    "ruinousShores": {"serpulo": 5},
    "windsweptIslands": {"serpulo": 6},
    "tarFields": {"serpulo": 10},
    "impact0078": {"serpulo": 12},
    "desolateRift": {"serpulo": 30},
    "planetaryTerminal": {"serpulo": 55},
    "extractionOutpost": {"serpulo": 10},
    "saltFlats": {"serpulo": 10},
    "coastline": {"serpulo": 10},
    "navalFortress": {"serpulo": 30},
    "overgrowth": {"serpulo": 10},
    "biomassFacility": {"serpulo": 6},
    "stainedMountains": {"serpulo": 7},
    "fungalPass": {"serpulo": 8},
    "nuclearComplex": {"serpulo": 12},
    "erekir:ravine": {"erekir_defense": 3},
    "erekir:caldera-erekir": {"erekir_defense": 3, "erekir_units": 4},
    "erekir:stronghold": {"erekir_defense": 6, "erekir_units": 8},
    "erekir:crevice": {"erekir_defense": 10, "erekir_units": 8},
    "erekir:siege": {"erekir_defense": 10, "erekir_units": 15},
    "erekir:crossroads": {"erekir_defense": 15, "erekir_units": 20},
    "erekir:karst": {"erekir_defense": 40, "erekir_units": 25},
    "erekir:origin": {"erekir_defense": 50, "erekir_units": 35},
}


def _usable_atoms(content: str) -> FrozenSet[str]:
    """Building (and running) a block or producing a unit, with the resources it is built from."""
    node = NODE_BY_NAME[content]
    atoms = set(build_atoms(content))
    if node["type"] == "block":
        for item, _amount in node.get("build", []):
            atoms.add(resource_event(planet_key(node["planet"], item)))
    return frozenset(atoms)


MILITARY_ATOMS: Dict[str, List[Tuple[int, FrozenSet[str]]]] = {
    pool: [(points, _usable_atoms(planet_key(_MILITARY_PLANET[pool], name))) for name, points in table.items()]
    for pool, table in MILITARY_POINTS.items()
}
"""Per score pool: (points, what it takes to use that block or unit)."""

# ---------------------------------------------------------------------------------------------------------------
# Goals

PLANET_ITEM_RESOURCES: Dict[str, List[str]] = {
    planet: planet_nodes(planet, ("item",)) for planet in ("serpulo", "erekir")
}
"""The resources (not liquids) of each planet's tree: what the resources goal asks for."""
PLANET_SECTORS: Dict[str, List[str]] = {"serpulo": SECTORS, "erekir": EREKIR_SECTORS}


def progression_item_names() -> Set[str]:
    """Every real item any rule checks for."""
    real_items = {item["name"] for item in ITEM_BY_CONTENT.values()}
    referenced: Set[str] = set()
    for atoms in (list(NODE_ATOMS.values()) + list(NODE_ATOMS_VANILLA_SECTORS.values()) +
                  list(CAPTURE_ATOMS.values())):
        referenced |= atoms
    for entries in MILITARY_ATOMS.values():
        for _points, atoms in entries:
            referenced |= atoms
    for options in list(RESOURCE_ALTERNATIVES.values()) + list(POWER_ALTERNATIVES.values()):
        for atoms in options:
            referenced |= atoms
    return referenced & real_items


PROGRESSION_ITEMS: Set[str] = progression_item_names()
