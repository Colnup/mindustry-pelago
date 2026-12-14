"""Archipelago world for Mindustry's Serpulo and Erekir campaigns.

Each included planet's tech tree is replaced by a tree of checks with the same shape, costs and objectives. Researching
a check sends a location; the real blocks, units and sectors arrive as items from the multiworld.
"""
from typing import Any, Callable, ClassVar, Dict, FrozenSet, Iterable, List, Tuple

from BaseClasses import CollectionState, Item, ItemClassification, Location, Region, Tutorial
from Options import OptionError
from worlds.AutoWorld import WebWorld, World

from .data import (DATA_VERSION, EFFECT_ITEMS, FILLER_ITEMS, GAME_DATA, ITEM_BY_CONTENT, ITEMS, LOCATIONS,
                   NODE_BY_NAME, PROGRESSIVE_ITEMS, planet_key)
from .logic import (CAPTURE_ATOMS, MILITARY_ATOMS, MILITARY_SECTOR_SCORES, NODE_ATOMS, NODE_ATOMS_VANILLA_SECTORS,
                    PLANET_EVENTS, PLANET_ITEM_RESOURCES, PLANET_SECTORS, POWER_ALTERNATIVES, PROGRESSION_ITEMS,
                    RESOURCE_ALTERNATIVES, SECTOR_UNLOCK_ATOMS, captured_event, resource_event,
                    sector_unlocked_event)
from .options import (CAMPAIGN_PLANETS, EREKIR_GOAL_SECTORS, GOAL_SECTORS, OPTION_GROUPS, GoalType,
                      LogisticDistribution, MindustryOptions)

GAME = "Mindustry"

# Content the tutorial skip option starts you with, per planet.
TUTORIAL_CONTENT = {
    "serpulo": ["conveyor", "duo", "scatter", "mechanical-drill", "copper-wall", "frozenForest"],
    "erekir": ["duct", "plasma-bore", "turbine-condenser", "beam-node", "cliff-crusher", "silicon-arc-furnace", "breach",
               "beryllium-wall", "tank-fabricator", "stell", "aegis"],
}
# Basic logistics, for the logistic distribution option.
LOGISTICS = {
    "serpulo": ["conduit", "liquid-junction", "liquid-router", "bridge-conduit", "junction", "router", "bridge-conveyor",
                "power-node"],
    "erekir": ["duct-router", "duct-bridge", "reinforced-conduit", "reinforced-liquid-junction",
               "reinforced-liquid-router", "reinforced-bridge-conduit"],
}
# Early roadblocks, for the make early roadblocks local option.
ROADBLOCKS = {
    "serpulo": ["graphite-press", "silicon-smelter", "combustion-generator"],
    "erekir": ["impact-drill", "reinforced-conduit", "ship-fabricator", "elude"],
}
# Share of the non-trap filler for each kind, when it is on.
FILLER_SHARES = {"shipments": 60, "construction_speed": 20, "research_discount": 20}
MAX_RESEARCH_DISCOUNTS = 20


class MindustryItem(Item):
    game = GAME


class MindustryLocation(Location):
    game = GAME


class MindustryWeb(WebWorld):
    theme = "partyTime"
    option_groups = OPTION_GROUPS
    tutorials = [Tutorial(
        "Multiworld Setup Guide",
        "How to install the Mindustry Archipelago mod and connect to a multiworld.",
        "English",
        "setup_en.md",
        "setup/en",
        ["mindustry-pelago contributors"],
    )]


_ITEM_BY_NAME: Dict[str, Dict[str, Any]] = {item["name"]: item for item in ITEMS}

Requirement = Tuple[Tuple[str, int], ...]


class MindustryWorld(World):
    """
    Mindustry is a factory-building tower defense game. Build supply chains of conveyors to feed your
    turrets, produce units, and capture the sectors of the planets Serpulo and Erekir. In this randomizer every
    research in the tech tree is a check, and the blocks, units and sectors themselves are scattered
    across the multiworld.
    """
    game = GAME
    web = MindustryWeb()
    options_dataclass = MindustryOptions
    options: MindustryOptions
    topology_present = False

    item_name_to_id: ClassVar[Dict[str, int]] = {item["name"]: item["id"] for item in ITEMS}
    location_name_to_id: ClassVar[Dict[str, int]] = {location["name"]: location["id"] for location in LOCATIONS}
    item_name_groups = {
        "Blocks": {item["name"] for item in ITEMS if item["kind"] == "block"},
        "Units": {item["name"] for item in ITEMS if item["kind"] == "unit"},
        "Sectors": {item["name"] for item in ITEMS if item["kind"] == "sector"},
        "Progressive": {item["name"] for item in PROGRESSIVE_ITEMS},
        "Shipments": {item["name"] for item in FILLER_ITEMS},
        "Buffs": {item["name"] for item in EFFECT_ITEMS.values() if item["classification"] == "useful"},
        "Traps": {item["name"] for item in EFFECT_ITEMS.values() if item["classification"] == "trap"},
        "Serpulo": {item["name"] for item in ITEMS if item.get("planet") == "serpulo"},
        "Erekir": {item["name"] for item in ITEMS if item.get("planet") == "erekir"},
    }
    location_name_groups = {
        "Research": {loc["name"] for loc in LOCATIONS if NODE_BY_NAME[loc["node"]]["type"] in ("block", "unit")},
        "Captures": {loc["name"] for loc in LOCATIONS if NODE_BY_NAME[loc["node"]]["type"] == "sector"},
        "Resources": {loc["name"] for loc in LOCATIONS if NODE_BY_NAME[loc["node"]]["type"] in ("item", "liquid")},
        "Serpulo": {loc["name"] for loc in LOCATIONS if loc["planet"] == "serpulo"},
        "Erekir": {loc["name"] for loc in LOCATIONS if loc["planet"] == "erekir"},
    }

    # region options

    @property
    def planets(self) -> List[str]:
        options = getattr(self, "options", None)
        if options is None or not hasattr(options, "campaign"):
            return ["serpulo", "erekir"]  # item link groups have no options of their own
        return CAMPAIGN_PLANETS[options.campaign.value]

    @property
    def sector_items(self) -> bool:
        """Sectors are items (and captures are checks)."""
        options = getattr(self, "options", None)
        return options is None or not hasattr(options, "sectors_as_locations") or bool(options.sectors_as_locations)

    def active_progressive(self) -> List[Dict[str, Any]]:
        """Progressive items of this world: their planet is in the campaign and their option (if any) is on."""
        return [item for item in PROGRESSIVE_ITEMS if item["planet"] in self.planets and
                (item["option"] is None or bool(getattr(self.options, item["option"])))]

    def _tiers(self) -> Dict[str, Tuple[str, int]]:
        """Item name of each tier of an active progressive item -> (progressive item, copies needed)."""
        cache = getattr(self, "_tier_cache", None)
        if cache is None:
            cache = {}
            for item in self.active_progressive():
                for index, key in enumerate(item["tiers"]):
                    cache[ITEM_BY_CONTENT[key]["name"]] = (item["name"], index + 1)
            self._tier_cache = cache
        return cache

    def resolve(self, name: str) -> Tuple[str, int]:
        """The item (and count) that stands for a block, unit or sector item in this world."""
        tier = self._tiers().get(name)
        if tier is not None:
            return tier
        item = _ITEM_BY_NAME.get(name)
        if item is not None and item["kind"] == "sector" and not self.sector_items:
            return sector_unlocked_event(item["node"]), 1
        return name, 1

    def _content_item(self, planet: str, content: str) -> Tuple[str, int]:
        return self.resolve(ITEM_BY_CONTENT[planet_key(planet, content)]["name"])

    def _location_active(self, location: Dict[str, Any]) -> bool:
        kind = NODE_BY_NAME[location["node"]]["type"]
        if kind == "sector":
            return bool(self.options.sectors_as_locations)
        if kind in ("item", "liquid"):
            return bool(self.options.resources_as_locations)
        return True

    def _locations(self) -> List[Dict[str, Any]]:
        return [location for location in LOCATIONS if location["planet"] in self.planets and
                self._location_active(location)]

    def goal_sectors(self) -> List[str]:
        goals = {"serpulo": GOAL_SECTORS[self.options.goal.value],
                 "erekir": EREKIR_GOAL_SECTORS[self.options.erekir_goal.value]}
        return [goals[planet] for planet in self.planets]

    # endregion
    # region items

    def create_item(self, name: str) -> MindustryItem:
        data = _ITEM_BY_NAME[name]
        if data["kind"] == "filler":
            classification = ItemClassification.filler
        elif data["kind"] == "effect":
            classification = {"filler": ItemClassification.filler, "useful": ItemClassification.useful,
                              "trap": ItemClassification.trap}[data["classification"]]
        elif data["kind"] == "progressive":
            tiers = {ITEM_BY_CONTENT[key]["name"] for key in data["tiers"]}
            classification = (ItemClassification.progression if tiers & PROGRESSION_ITEMS
                              else ItemClassification.useful)
        elif name in PROGRESSION_ITEMS:
            classification = ItemClassification.progression
        else:
            classification = ItemClassification.useful
        return MindustryItem(name, classification, data["id"], self.player)

    def _filler_choices(self) -> List[Tuple[str, float]]:
        """Non-trap filler names and weights."""
        choices: List[Tuple[str, float]] = []
        options = getattr(self, "options", None)
        if options is None or not hasattr(options, "shipments") or options.shipments:
            items = [item for item in FILLER_ITEMS if set(item["planets"]) & set(self.planets)]
            total = sum(item["weight"] for item in items)
            choices += [(item["name"], FILLER_SHARES["shipments"] * item["weight"] / total) for item in items]
        if options is not None and hasattr(options, "construction_speed_buffs"):
            if options.construction_speed_buffs:
                choices.append((EFFECT_ITEMS["construction_speed"]["name"], FILLER_SHARES["construction_speed"]))
            if options.research_discount_buffs:
                choices.append((EFFECT_ITEMS["research_discount"]["name"], FILLER_SHARES["research_discount"]))
        if not choices:
            choices.append((EFFECT_ITEMS["nothing"]["name"], 1))
        return choices

    def _traps(self) -> List[str]:
        traps = []
        if self.options.factory_malfunction_trap:
            traps.append(EFFECT_ITEMS["factory_malfunction"]["name"])
        if self.options.launch_wave_trap and "serpulo" in self.planets:
            traps.append(EFFECT_ITEMS["launch_wave"]["name"])
        return traps

    def get_filler_item_name(self) -> str:
        choices = self._filler_choices()
        return self.random.choices([name for name, _ in choices], weights=[weight for _, weight in choices])[0]

    def _create_fillers(self, count: int) -> List[MindustryItem]:
        traps = self._traps()
        trap_count = round(count * self.options.trap_percentage.value / 100) if traps else 0
        names = [self.random.choice(traps) for _ in range(trap_count)]
        choices = self._filler_choices()
        discount = EFFECT_ITEMS["research_discount"]["name"]
        discounts = 0
        while len(names) < count:
            name = self.random.choices([n for n, _ in choices], weights=[w for _, w in choices])[0]
            if name == discount:
                discounts += 1
                if discounts >= MAX_RESEARCH_DISCOUNTS:
                    # more would be wasted: the discount stops at 99%
                    choices = [(n, w) for n, w in choices if n != discount] or [(EFFECT_ITEMS["nothing"]["name"], 1)]
            names.append(name)
        return [self.create_item(name) for name in names]

    def _starting(self) -> Dict[str, int]:
        """Items (and counts) this world starts with."""
        starting: Dict[str, int] = {}

        def add(planet: str, contents: Iterable[str]) -> None:
            for content in contents:
                key = planet_key(planet, content)
                if key not in ITEM_BY_CONTENT:
                    continue  # the first sector has no item
                if ITEM_BY_CONTENT[key]["kind"] == "sector" and not self.sector_items:
                    continue
                name, count = self._content_item(planet, content)
                starting[name] = max(starting.get(name, 0), count)

        for planet in self.planets:
            add(planet, GAME_DATA["starting_content"][planet])
            if self.options.tutorial_skip:
                add(planet, TUTORIAL_CONTENT[planet])
            if self.options.logistic_distribution == LogisticDistribution.option_starter:
                add(planet, LOGISTICS[planet])
        return starting

    def create_items(self) -> None:
        starting = self._starting()
        for name, count in starting.items():
            for _ in range(count):
                self.multiworld.push_precollected(self.create_item(name))

        # every unlock of the campaign planets, once, with progressive items standing in for their tiers
        wanted: Dict[str, int] = {}
        for item in ITEMS:
            if item["kind"] not in ("block", "unit", "sector") or item["planet"] not in self.planets:
                continue
            if item["kind"] == "sector" and not self.sector_items:
                continue
            name, count = self.resolve(item["name"])
            wanted[name] = max(wanted.get(name, 0), count)
        pool: List[MindustryItem] = []
        for name, count in wanted.items():
            pool += [self.create_item(name) for _ in range(count - starting.get(name, 0))]

        total_locations = len(self._locations())
        if len(pool) > total_locations:
            raise OptionError(f"Mindustry ({self.player_name}): {len(pool)} items for {total_locations} locations. "
                              f"Turn on more locations or the starter logistics.")
        pool += self._create_fillers(total_locations - len(pool))
        self.multiworld.itempool += pool

        self._place_early(starting)

    def _place_early(self, starting: Dict[str, int]) -> None:
        early = self.multiworld.early_items[self.player]
        local_early = self.multiworld.local_early_items[self.player]

        def put(target: Dict[str, int], planet: str, contents: Iterable[str]) -> None:
            for content in contents:
                name, count = self._content_item(planet, content)
                if starting.get(name, 0) >= count:
                    continue
                target[name] = max(target.get(name, 0), count - starting.get(name, 0))

        distribution = self.options.logistic_distribution.value
        for planet in self.planets:
            if distribution == LogisticDistribution.option_early:
                put(early, planet, LOGISTICS[planet])
            elif distribution == LogisticDistribution.option_local_early:
                put(local_early, planet, LOGISTICS[planet])
            if self.options.make_early_roadblocks_local:
                put(local_early, planet, ROADBLOCKS[planet])
        for name in list(early):
            if name in local_early:
                del early[name]

    # endregion
    # region regions and rules

    def _create_event(self, region: Region, name: str) -> MindustryLocation:
        location = MindustryLocation(self.player, name, None, region)
        location.place_locked_item(MindustryItem(name, ItemClassification.progression, None, self.player))
        region.locations.append(location)
        return location

    @staticmethod
    def victory_event(planet: str) -> str:
        return f"{planet.capitalize()} Victory"

    def create_regions(self) -> None:
        menu = Region("Menu", self.player, self.multiworld)
        self.multiworld.regions.append(menu)
        active = {location["name"] for location in self._locations()}
        for planet in self.planets:
            region = Region(planet.capitalize(), self.player, self.multiworld)
            menu.connect(region)
            self.multiworld.regions.append(region)
            for location in LOCATIONS:
                if location["name"] in active and location["planet"] == planet:
                    region.locations.append(MindustryLocation(self.player, location["name"], location["id"], region))
            for sector in CAPTURE_ATOMS:
                if NODE_BY_NAME[sector]["planet"] == planet:
                    self._create_event(region, captured_event(sector))
                    if not self.sector_items and sector in SECTOR_UNLOCK_ATOMS:
                        self._create_event(region, sector_unlocked_event(sector))
            for resource in RESOURCE_ALTERNATIVES:
                if NODE_BY_NAME[resource]["planet"] == planet:
                    self._create_event(region, resource_event(resource))
            for event in PLANET_EVENTS[planet]:
                self._create_event(region, event)
            self._create_event(region, self.victory_event(planet))

    def requirement(self, atoms: Iterable[str]) -> Requirement:
        """Atoms as (item, count) pairs, with progressive items and sector unlock events swapped in."""
        merged: Dict[str, int] = {}
        for atom in atoms:
            name, count = self.resolve(atom)
            merged[name] = max(merged.get(name, 0), count)
        return tuple(sorted(merged.items()))

    def _rule(self, atoms: Iterable[str]) -> Callable[[CollectionState], bool]:
        requirement = self.requirement(atoms)
        single = tuple(name for name, count in requirement if count == 1)
        counted = tuple((name, count) for name, count in requirement if count > 1)
        player = self.player
        if not counted:
            return lambda state: state.has_all(single, player)
        return lambda state: state.has_all(single, player) and all(state.has(n, player, c) for n, c in counted)

    def _any_rule(self, options: Iterable[FrozenSet[str]]) -> Callable[[CollectionState], bool]:
        rules = [self._rule(atoms) for atoms in options]
        return lambda state: any(rule(state) for rule in rules)

    def _military_rule(self, sector: str) -> Callable[[CollectionState], bool]:
        pools = []
        for pool, threshold in MILITARY_SECTOR_SCORES[sector].items():
            entries = [(points, self._rule(atoms)) for points, atoms in MILITARY_ATOMS[pool]]
            pools.append((threshold, entries))

        def rule(state: CollectionState) -> bool:
            for threshold, entries in pools:
                score = 0
                for points, usable in entries:
                    if usable(state):
                        score += points
                        if score >= threshold:
                            break
                if score < threshold:
                    return False
            return True
        return rule

    def set_rules(self) -> None:
        node_atoms = NODE_ATOMS if self.sector_items else NODE_ATOMS_VANILLA_SECTORS
        for location in self._locations():
            self.get_location(location["name"]).access_rule = self._rule(node_atoms[location["node"]])
        for sector, atoms in CAPTURE_ATOMS.items():
            if NODE_BY_NAME[sector]["planet"] not in self.planets:
                continue
            capture = self._rule(atoms)
            if self.options.military_level_tracking and sector in MILITARY_SECTOR_SCORES:
                military = self._military_rule(sector)
                self.get_location(captured_event(sector)).access_rule = \
                    lambda state, c=capture, m=military: c(state) and m(state)
            else:
                self.get_location(captured_event(sector)).access_rule = capture
            if not self.sector_items and sector in SECTOR_UNLOCK_ATOMS:
                self.get_location(sector_unlocked_event(sector)).access_rule = self._rule(SECTOR_UNLOCK_ATOMS[sector])
        for resource, options in RESOURCE_ALTERNATIVES.items():
            if NODE_BY_NAME[resource]["planet"] in self.planets:
                self.get_location(resource_event(resource)).access_rule = self._any_rule(options)
        for planet in self.planets:
            for event in PLANET_EVENTS[planet]:
                self.get_location(event).access_rule = self._any_rule(POWER_ALTERNATIVES[event])
            self.get_location(self.victory_event(planet)).access_rule = self._rule(self.victory_atoms(planet))

        victories = tuple(self.victory_event(planet) for planet in self.planets)
        player = self.player
        self.multiworld.completion_condition[player] = lambda state: state.has_all(victories, player)

    def victory_atoms(self, planet: str) -> List[str]:
        goal_type = self.options.goal_type.value
        if goal_type == GoalType.option_resources:
            return [resource_event(resource) for resource in PLANET_ITEM_RESOURCES[planet]]
        if goal_type == GoalType.option_conquest:
            return [captured_event(sector) for sector in PLANET_SECTORS[planet]]
        goal = dict(zip(self.planets, self.goal_sectors()))[planet]
        return [captured_event(goal)]

    # endregion

    def fill_slot_data(self) -> Dict[str, Any]:
        goal_type = {GoalType.option_goal_sector: "goal_sector", GoalType.option_resources: "resources",
                     GoalType.option_conquest: "conquest"}[self.options.goal_type.value]
        if goal_type == "conquest":
            goals = [NODE_BY_NAME[sector]["name"] for planet in self.planets for sector in PLANET_SECTORS[planet]]
        elif goal_type == "goal_sector":
            goals = [NODE_BY_NAME[sector]["name"] for sector in self.goal_sectors()]
        else:
            goals = []
        options = self.options
        return {
            "data_version": DATA_VERSION,
            "game_build": GAME_DATA["game_build"],
            "campaign": self.planets,
            "goal_type": goal_type,
            "goal": GOAL_SECTORS[options.goal.value],
            "goals": goals,
            "resources_required": options.amount_of_resources_required.value,
            "research_cost_percent": options.research_cost_percent.value,
            "energy_link": bool(options.energy_link.value),
            "reveal_items_in_tree": bool(options.reveal_items_in_tree.value),
            "sectors_as_locations": bool(options.sectors_as_locations.value),
            "resources_as_locations": bool(options.resources_as_locations.value),
            "progressive": [item["name"] for item in self.active_progressive()],
            "tutorial_skip": bool(options.tutorial_skip.value),
            "disable_invasions": bool(options.disable_invasions.value),
            "faster_production": bool(options.faster_production.value),
            "faster_unit_production": bool(options.faster_unit_production.value),
            "faster_conveyor": bool(options.faster_conveyor.value),
            "death_link": bool(options.death_link.value),
            "death_link_mode": options.death_link_mode.current_key,
            "core_russian_roulette_chambers": options.core_russian_roulette_chambers.value,
            "randomize_core_units_weapon": bool(options.randomize_core_units_weapon.value),
            "seed": self.random.randrange(1 << 31),
        }
