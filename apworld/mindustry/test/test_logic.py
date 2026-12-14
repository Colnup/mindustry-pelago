from . import MindustryTestBase
from ..data import ITEMS, LOCATIONS, NODE_BY_NAME
from ..logic import CAPTURE_ATOMS, NODE_ATOMS
from ..options import EREKIR_GOAL_SECTORS, GOAL_SECTORS


class TestStart(MindustryTestBase):
    def test_starting_items(self) -> None:
        for name in ("Conveyor", "Mechanical Drill", "Duo"):
            self.assertTrue(self.multiworld.state.has(name, self.player), name)
            self.assertNotIn(name, [item.name for item in self.multiworld.itempool])

    def test_ground_zero_open(self) -> None:
        self.assertTrue(self.can_reach_location("Research Junction"))

    def test_ground_zero_needs_its_tutorial(self) -> None:
        # the map holds back the waves until copper walls and a scatter are built
        self.assertFalse(self.can_reach_location("Capture Ground Zero"))
        self.collect_by_name(["Copper Wall"])
        self.assertFalse(self.can_reach_location("Capture Ground Zero"))
        self.collect_by_name(["Scatter"])
        self.assertTrue(self.can_reach_location("Capture Ground Zero"))

    def test_other_sectors_need_ground_zero_captured(self) -> None:
        # Ground Zero has no coal; launching to a coal sector needs a captured sector to launch from
        self.collect_by_name(["Frozen Forest", "Windswept Islands"])
        self.assertFalse(self.can_reach_location("Produce Coal"))
        self.collect_by_name(["Copper Wall", "Scatter"])
        self.assertTrue(self.can_reach_location("Produce Coal"))

    def test_always_unlocked_resources(self) -> None:
        # copper, sand and water count as produced from the start in game
        for location in ("Produce Copper", "Produce Sand", "Produce Water"):
            self.assertTrue(self.can_reach_location(location), location)
        self.assertFalse(self.can_reach_location("Produce Coal"))

    def test_item_and_location_counts(self) -> None:
        own = [item for item in self.multiworld.itempool if item.player == self.player]
        serpulo = [location for location in LOCATIONS if location["planet"] == "serpulo"]
        self.assertEqual(len(own), len(serpulo))
        self.assertFalse(any(item.name in ("Duct", "Breach", "Aegis") for item in own))


class TestRules(MindustryTestBase):
    def test_sector_needs_its_item(self) -> None:
        # Ground Zero captured, the tree's preparation (Junction, Router) and the map's tutorial
        # (graphite press, combustion generator, power node, battery, arc)
        self.collect_by_name(["Copper Wall", "Scatter", "Junction", "Router", "Graphite Press", "Combustion Generator",
                              "Power Node", "Battery", "Arc"])
        self.assertFalse(self.can_reach_location("Capture Frozen Forest"))
        self.collect_by_name(["Frozen Forest"])
        self.assertTrue(self.can_reach_location("Capture Frozen Forest"))

    def test_silicon_chain(self) -> None:
        location = "Produce Silicon"
        self.assertFalse(self.can_reach_location(location))
        needed = ["Windswept Islands", "Graphite Press", "Power Node", "Solar Panel", "Silicon Smelter",
                  "Copper Wall", "Scatter"]
        for name in needed:
            self.assertFalse(self.can_reach_location(location), f"reachable before {name}")
            self.collect_by_name([name])
        self.assertTrue(self.can_reach_location(location))

    def test_parents_are_required(self) -> None:
        for node_name, atoms in NODE_ATOMS.items():
            parent = NODE_BY_NAME[node_name]["parent"]
            if parent in NODE_ATOMS:
                self.assertTrue(NODE_ATOMS[parent] <= atoms, node_name)

    def test_all_sectors_have_items(self) -> None:
        sector_items = {item["node"] for item in ITEMS if item["kind"] == "sector"}
        self.assertEqual(sector_items | {"groundZero", "erekir:onset"}, set(CAPTURE_ATOMS))


class TestGoalStainedMountains(MindustryTestBase):
    options = {"goal": "stained_mountains", "research_cost_percent": 10}


class TestGoalTerminal(MindustryTestBase):
    options = {"goal": "planetary_launch_terminal", "research_cost_percent": 200}

    def test_slot_data(self) -> None:
        data = self.world.fill_slot_data()
        self.assertEqual(data["goal"], "planetaryTerminal")
        self.assertEqual(data["research_cost_percent"], 200)


class TestGoalMapping(MindustryTestBase):
    def test_all_goals_are_sectors(self) -> None:
        for sector in list(GOAL_SECTORS.values()) + list(EREKIR_GOAL_SECTORS.values()):
            self.assertEqual(NODE_BY_NAME[sector]["type"], "sector")
        for sector in EREKIR_GOAL_SECTORS.values():
            self.assertEqual(NODE_BY_NAME[sector]["planet"], "erekir")


class TestEnergyLink(MindustryTestBase):
    options = {"energy_link": True, "reveal_items_in_tree": False}

    def test_slot_data(self) -> None:
        data = self.world.fill_slot_data()
        self.assertTrue(data["energy_link"])
        self.assertFalse(data["reveal_items_in_tree"])


class TestDefaults(MindustryTestBase):
    def test_reveal_on_by_default(self) -> None:
        self.assertTrue(self.world.fill_slot_data()["reveal_items_in_tree"])


class TestErekir(MindustryTestBase):
    options = {"campaign": "erekir", "erekir_goal": "aegis"}

    def test_starting_items(self) -> None:
        for name in ("Duct", "Plasma Bore", "Turbine Condenser", "Beam Node"):
            self.assertTrue(self.multiworld.state.has(name, self.player), name)
        self.assertFalse(self.multiworld.state.has("Conveyor", self.player))

    def test_only_erekir(self) -> None:
        own = [item for item in self.multiworld.itempool if item.player == self.player]
        erekir = [location for location in LOCATIONS if location["planet"] == "erekir"]
        self.assertEqual(len(own), len(erekir))
        names = {item.name for item in own}
        self.assertNotIn("Conveyor", names)
        self.assertNotIn("Copper Shipment", names)
        self.assertFalse(any(location.name == "Research Junction" for location in self.multiworld.get_locations(self.player)))

    def test_first_steps(self) -> None:
        self.assertTrue(self.can_reach_location("Produce Beryllium"))
        self.assertTrue(self.can_reach_location("Research Silicon Arc Furnace"))
        self.assertFalse(self.can_reach_location("Produce Silicon (Erekir)"))
        self.collect_by_name(["Cliff Crusher", "Silicon Arc Furnace"])
        self.assertTrue(self.can_reach_location("Produce Silicon (Erekir)"))

    def test_onset_needs_combat(self) -> None:
        self.collect_by_name(["Cliff Crusher", "Silicon Arc Furnace", "Breach", "Tank Fabricator"])
        self.assertFalse(self.can_reach_location("Capture The Onset"))
        self.collect_by_name(["Stell"])
        self.assertFalse(self.can_reach_location("Capture The Onset"))  # the map also asks for beryllium walls
        self.collect_by_name(["Beryllium Wall"])
        self.assertTrue(self.can_reach_location("Capture The Onset"))

    def test_other_sectors_need_onset_captured(self) -> None:
        # tungsten is not on The Onset; landing elsewhere needs The Onset captured
        self.collect_by_name(["Split", "Impact Drill", "Cliff Crusher", "Silicon Arc Furnace"])
        self.assertFalse(self.can_reach_location("Produce Tungsten"))
        self.collect_by_name(["Breach", "Tank Fabricator", "Stell", "Beryllium Wall"])
        self.assertTrue(self.can_reach_location("Produce Tungsten"))

    def test_slot_data(self) -> None:
        data = self.world.fill_slot_data()
        self.assertEqual(data["campaign"], ["erekir"])
        self.assertEqual(data["goals"], ["aegis"])


class TestErekirOrigin(MindustryTestBase):
    options = {"campaign": "erekir", "erekir_goal": "origin", "research_cost_percent": 10}


class TestBoth(MindustryTestBase):
    options = {"campaign": "both", "goal": "stained_mountains", "erekir_goal": "aegis"}

    def test_counts_and_goals(self) -> None:
        own = [item for item in self.multiworld.itempool if item.player == self.player]
        self.assertEqual(len(own), len(LOCATIONS))
        self.assertEqual(self.world.fill_slot_data()["goals"], ["stainedMountains", "aegis"])

    def test_both_goals_needed(self) -> None:
        self.collect_all_but([])
        self.assertTrue(self.multiworld.can_beat_game(self.multiworld.state))
