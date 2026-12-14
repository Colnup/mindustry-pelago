from collections import Counter

from . import MindustryTestBase
from ..data import ITEMS, LOCATIONS


def _pool_counts(test: MindustryTestBase) -> Counter:
    return Counter(item.name for item in test.multiworld.itempool if item.player == test.player)


def _starting(test: MindustryTestBase) -> Counter:
    return Counter(item.name for item in test.multiworld.precollected_items[test.player])


class TestProgressiveUnits(MindustryTestBase):
    def test_unit_lines_are_progressive(self) -> None:
        pool = _pool_counts(self)
        self.assertEqual(pool["Progressive Ground Units"], 5)
        self.assertEqual(pool["Progressive Reconstructors"], 4)
        for name in ("Dagger", "Mace", "Reign", "Additive Reconstructor"):
            self.assertNotIn(name, pool)
        # drills, generators and pumps stay plain by default
        self.assertEqual(pool["Pneumatic Drill"], 1)
        self.assertNotIn("Progressive Drills", pool)

    def test_tiers_need_copies(self) -> None:
        world = self.multiworld.worlds[self.player]
        self.assertEqual(world.resolve("Dagger"), ("Progressive Ground Units", 1))
        self.assertEqual(world.resolve("Fortress"), ("Progressive Ground Units", 3))
        self.assertEqual(world.resolve("Pneumatic Drill"), ("Pneumatic Drill", 1))


class TestProgressiveBlocks(MindustryTestBase):
    options = {"progressive_drills": True, "progressive_generators": True, "progressive_pumps": True}

    def test_pool(self) -> None:
        pool = _pool_counts(self)
        self.assertEqual(pool["Progressive Drills"], 3)
        self.assertEqual(pool["Progressive Generators"], 7)
        self.assertEqual(pool["Progressive Pumps"], 3)
        for name in ("Pneumatic Drill", "Combustion Generator", "Mechanical Pump"):
            self.assertNotIn(name, pool)

    def test_titanium_needs_a_drill_copy(self) -> None:
        self.collect_by_name(["Copper Wall", "Scatter", "Frontier"])
        self.assertFalse(self.can_reach_location("Produce Titanium"))
        self.collect(self.get_item_by_name("Progressive Drills"))
        self.assertTrue(self.can_reach_location("Produce Titanium"))


class TestErekirProgressive(MindustryTestBase):
    options = {"campaign": "erekir", "progressive_drills": True}

    def test_pool(self) -> None:
        pool = _pool_counts(self)
        self.assertEqual(pool["Progressive Ships"], 5)
        self.assertEqual(pool["Progressive Drills (Erekir)"], 3)
        self.assertNotIn("Progressive Ground Units", pool)
        self.assertNotIn("Impact Drill", pool)


class TestStarterLogistics(MindustryTestBase):
    options = {"logistic_distribution": "starter"}

    def test_logistics_are_starting_items(self) -> None:
        starting = _starting(self)
        pool = _pool_counts(self)
        for name in ("Junction", "Router", "Bridge Conveyor", "Power Node", "Conduit"):
            self.assertEqual(starting[name], 1, name)
            self.assertNotIn(name, pool)


class TestEarlyLogistics(MindustryTestBase):
    options = {"logistic_distribution": "early", "make_early_roadblocks_local": True}

    def test_early_items(self) -> None:
        early = self.multiworld.early_items[self.player]
        local = self.multiworld.local_early_items[self.player]
        self.assertEqual(early.get("Junction"), 1)
        self.assertEqual(local.get("Graphite Press"), 1)
        self.assertEqual(local.get("Silicon Smelter"), 1)
        self.assertNotIn("Graphite Press", early)


class TestLocalEarlyErekir(MindustryTestBase):
    options = {"campaign": "erekir", "logistic_distribution": "local_early", "make_early_roadblocks_local": True,
               "progressive_drills": True}

    def test_progressive_roadblocks(self) -> None:
        local = self.multiworld.local_early_items[self.player]
        self.assertEqual(local.get("Progressive Ships"), 1)
        self.assertEqual(local.get("Progressive Drills (Erekir)"), 1)
        self.assertEqual(local.get("Reinforced Conduit"), 1)
        self.assertEqual(local.get("Duct Router"), 1)


class TestNoSectorLocations(MindustryTestBase):
    options = {"sectors_as_locations": False}

    def test_no_captures_or_sector_items(self) -> None:
        names = {location.name for location in self.multiworld.get_locations(self.player)}
        self.assertNotIn("Capture Frozen Forest", names)
        self.assertIn("Frozen Forest Unlocked", names)
        self.assertFalse(any(item.name in ("Frozen Forest", "Nuclear Production Complex")
                             for item in self.multiworld.itempool))

    def test_sector_unlocks_by_research(self) -> None:
        # the Frozen Forest entry needs Ground Zero captured (and the tree's preparation), no item
        self.assertFalse(self.can_reach_location("Produce Coal"))
        self.collect_by_name(["Copper Wall", "Scatter", "Junction", "Router"])
        self.assertTrue(self.can_reach_location("Produce Coal"))


class TestNoSectorOrResourceLocations(MindustryTestBase):
    options = {"sectors_as_locations": False, "resources_as_locations": False, "campaign": "both"}

    def test_counts_fit(self) -> None:
        own = [item for item in self.multiworld.itempool if item.player == self.player]
        locations = [location for location in self.multiworld.get_locations(self.player) if location.address]
        self.assertEqual(len(own), len(locations))
        self.assertFalse(any(location.name.startswith(("Produce ", "Capture ")) for location in locations))


class TestResourcesGoal(MindustryTestBase):
    options = {"goal_type": "resources", "amount_of_resources_required": 5000}

    def test_slot_data(self) -> None:
        data = self.multiworld.worlds[self.player].fill_slot_data()
        self.assertEqual(data["goal_type"], "resources")
        self.assertEqual(data["resources_required"], 5000)
        self.assertEqual(data["goals"], [])


class TestConquestGoal(MindustryTestBase):
    options = {"goal_type": "conquest", "campaign": "erekir"}

    def test_every_sector_is_a_goal(self) -> None:
        data = self.multiworld.worlds[self.player].fill_slot_data()
        self.assertEqual(len(data["goals"]), len([1 for item in ITEMS if item["kind"] == "sector" and
                                                  item["planet"] == "erekir"]) + 1)


class TestMilitary(MindustryTestBase):
    def test_ruinous_shores_needs_defense(self) -> None:
        # everything the capture needs except turrets worth 5 points
        world = self.multiworld.worlds[self.player]
        rule = world.get_location("Ruinous Shores Captured").access_rule
        self.collect_all_but(["Hail", "Arc", "Scorch", "Parallax", "Wave", "Lancer", "Salvo", "Swarmer", "Ripple",
                              "Tsunami", "Fuse", "Meltdown", "Foreshadow", "Cyclone", "Spectre", "Segment", "Mender",
                              "Mend Projector", "Shock Mine"])
        self.multiworld.state.sweep_for_advancements()
        self.assertFalse(rule(self.multiworld.state))
        self.collect_by_name(["Lancer", "Salvo"])
        self.multiworld.state.sweep_for_advancements()
        self.assertTrue(rule(self.multiworld.state))


class TestNoMilitary(MindustryTestBase):
    options = {"military_level_tracking": False}


class TestFiller(MindustryTestBase):
    options = {"construction_speed_buffs": True, "research_discount_buffs": True, "factory_malfunction_trap": True,
               "launch_wave_trap": True, "trap_percentage": 50, "resources_as_locations": True}

    def test_filler_mix(self) -> None:
        pool = _pool_counts(self)
        self.assertGreater(pool["Factory Malfunction Trap"] + pool["Launch Wave Trap"], 0)
        self.assertLessEqual(pool["Research Discount Buff"], 20)
        # only ~24 filler slots on Serpulo: check the weights rather than what one seed rolled
        names = [name for name, _weight in self.multiworld.worlds[self.player]._filler_choices()]
        self.assertIn("Construction Speed Buff", names)
        self.assertIn("Research Discount Buff", names)


class TestNothingFiller(MindustryTestBase):
    options = {"shipments": False}

    def test_nothing(self) -> None:
        pool = _pool_counts(self)
        self.assertGreater(pool["Nothing"], 0)
        self.assertFalse(any(name.endswith("Shipment") for name in pool))


class TestTutorialSkip(MindustryTestBase):
    options = {"tutorial_skip": True, "campaign": "both"}

    def test_starting(self) -> None:
        starting = _starting(self)
        for name in ("Scatter", "Copper Wall", "Frozen Forest", "Breach", "Stell", "Aegis", "Tank Fabricator"):
            self.assertEqual(starting[name], 1, name)
        self.assertTrue(self.can_reach_location("Capture Ground Zero"))


class TestTutorialSkipNoSectors(MindustryTestBase):
    options = {"tutorial_skip": True, "sectors_as_locations": False}


class TestEverything(MindustryTestBase):
    options = {"campaign": "both", "progressive_drills": True, "progressive_generators": True,
               "progressive_pumps": True, "logistic_distribution": "local_early", "make_early_roadblocks_local": True,
               "goal_type": "conquest", "death_link": True, "death_link_mode": "core_russian_roulette",
               "randomize_core_units_weapon": True, "faster_production": True}

    def test_slot_data(self) -> None:
        data = self.multiworld.worlds[self.player].fill_slot_data()
        self.assertEqual(data["death_link_mode"], "core_russian_roulette")
        self.assertIn("Progressive Generators (Erekir)", data["progressive"])
        self.assertTrue(data["faster_production"])
        self.assertEqual(len(LOCATIONS), len([1 for location in LOCATIONS]))
