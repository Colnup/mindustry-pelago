"""Archipelago world for Mindustry's Serpulo and Erekir campaigns.

Each included planet's tech tree is replaced by a tree of checks with the same shape, costs and objectives. Researching
a check sends a location; the real blocks, units and sectors arrive as items from the multiworld.
"""
from typing import Any, ClassVar, Dict, List

from BaseClasses import Item, ItemClassification, Location, Region, Tutorial
from worlds.AutoWorld import WebWorld, World

from .data import DATA_VERSION, FILLER_ITEMS, GAME_DATA, ITEMS, LOCATIONS, NODE_BY_NAME, STARTING_ITEM_NAMES
from .logic import (CAPTURE_ATOMS, NODE_ATOMS, PLANET_EVENTS, POWER_ALTERNATIVES, PROGRESSION_ITEMS,
                    RESOURCE_ALTERNATIVES, captured_event, resource_event)
from .options import CAMPAIGN_PLANETS, EREKIR_GOAL_SECTORS, GOAL_SECTORS, MindustryOptions

GAME = "Mindustry"


class MindustryItem(Item):
    game = GAME


class MindustryLocation(Location):
    game = GAME


class MindustryWeb(WebWorld):
    theme = "partyTime"
    tutorials = [Tutorial(
        "Multiworld Setup Guide",
        "How to install the Mindustry Archipelago mod and connect to a multiworld.",
        "English",
        "setup_en.md",
        "setup/en",
        ["mindustry-pelago contributors"],
    )]


_ITEM_BY_NAME: Dict[str, Dict[str, Any]] = {item["name"]: item for item in ITEMS}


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
        "Shipments": {item["name"] for item in ITEMS if item["kind"] == "filler"},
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

    @property
    def planets(self) -> List[str]:
        options = getattr(self, "options", None)
        if options is None or not hasattr(options, "campaign"):
            return ["serpulo", "erekir"]  # item link groups have no options of their own
        return CAMPAIGN_PLANETS[options.campaign.value]

    def _locations(self) -> List[Dict[str, Any]]:
        return [location for location in LOCATIONS if location["planet"] in self.planets]

    def _filler_items(self) -> List[Dict[str, Any]]:
        return [item for item in FILLER_ITEMS if set(item["planets"]) & set(self.planets)]

    def goal_sectors(self) -> List[str]:
        goals = {"serpulo": GOAL_SECTORS[self.options.goal.value],
                 "erekir": EREKIR_GOAL_SECTORS[self.options.erekir_goal.value]}
        return [goals[planet] for planet in self.planets]

    def create_item(self, name: str) -> MindustryItem:
        data = _ITEM_BY_NAME[name]
        if data["kind"] == "filler":
            classification = ItemClassification.filler
        elif name in PROGRESSION_ITEMS:
            classification = ItemClassification.progression
        else:
            classification = ItemClassification.useful
        return MindustryItem(name, classification, data["id"], self.player)

    def get_filler_item_name(self) -> str:
        filler = self._filler_items()
        return self.random.choices(filler, weights=[item["weight"] for item in filler])[0]["name"]

    def _create_event(self, region: Region, name: str) -> MindustryLocation:
        location = MindustryLocation(self.player, name, None, region)
        location.place_locked_item(MindustryItem(name, ItemClassification.progression, None, self.player))
        region.locations.append(location)
        return location

    def create_regions(self) -> None:
        menu = Region("Menu", self.player, self.multiworld)
        self.multiworld.regions.append(menu)
        for planet in self.planets:
            region = Region(planet.capitalize(), self.player, self.multiworld)
            menu.connect(region)
            self.multiworld.regions.append(region)
            for location in LOCATIONS:
                if location["planet"] == planet:
                    region.locations.append(MindustryLocation(self.player, location["name"], location["id"], region))
            for sector, _atoms in CAPTURE_ATOMS.items():
                if NODE_BY_NAME[sector]["planet"] == planet:
                    self._create_event(region, captured_event(sector))
            for resource in RESOURCE_ALTERNATIVES:
                if NODE_BY_NAME[resource]["planet"] == planet:
                    self._create_event(region, resource_event(resource))
            for event in PLANET_EVENTS[planet]:
                self._create_event(region, event)

    def create_items(self) -> None:
        starting = [name for planet in self.planets for name in STARTING_ITEM_NAMES[planet]]
        for name in starting:
            self.multiworld.push_precollected(self.create_item(name))

        pool: List[MindustryItem] = [
            self.create_item(item["name"]) for item in ITEMS
            if item["kind"] != "filler" and item["planet"] in self.planets and item["name"] not in starting
        ]
        total_locations = len(self._locations())
        if len(pool) > total_locations:
            raise RuntimeError(f"Mindustry: {len(pool)} items for {total_locations} locations")
        pool += [self.create_item(self.get_filler_item_name()) for _ in range(total_locations - len(pool))]
        self.multiworld.itempool += pool

    def set_rules(self) -> None:
        player = self.player

        def all_of(atoms):
            atoms = tuple(sorted(atoms))
            return lambda state: state.has_all(atoms, player)

        def any_of(options):
            options = tuple(tuple(sorted(atoms)) for atoms in options)
            return lambda state: any(state.has_all(atoms, player) for atoms in options)

        for location in self._locations():
            self.get_location(location["name"]).access_rule = all_of(NODE_ATOMS[location["node"]])
        for sector, atoms in CAPTURE_ATOMS.items():
            if NODE_BY_NAME[sector]["planet"] in self.planets:
                self.get_location(captured_event(sector)).access_rule = all_of(atoms)
        for resource, options in RESOURCE_ALTERNATIVES.items():
            if NODE_BY_NAME[resource]["planet"] in self.planets:
                self.get_location(resource_event(resource)).access_rule = any_of(options)
        for planet in self.planets:
            for event in PLANET_EVENTS[planet]:
                self.get_location(event).access_rule = any_of(POWER_ALTERNATIVES[event])

        goal_events = tuple(captured_event(sector) for sector in self.goal_sectors())
        self.multiworld.completion_condition[player] = lambda state: state.has_all(goal_events, player)

    def fill_slot_data(self) -> Dict[str, Any]:
        return {
            "data_version": DATA_VERSION,
            "game_build": GAME_DATA["game_build"],
            "campaign": self.planets,
            "goal": GOAL_SECTORS[self.options.goal.value],
            "goals": [NODE_BY_NAME[sector]["name"] for sector in self.goal_sectors()],
            "research_cost_percent": self.options.research_cost_percent.value,
            "energy_link": bool(self.options.energy_link.value),
            "reveal_items_in_tree": bool(self.options.reveal_items_in_tree.value),
        }
