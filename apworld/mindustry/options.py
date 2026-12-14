from dataclasses import dataclass

from Options import Choice, DeathLink, DefaultOnToggle, OptionGroup, PerGameCommonOptions, Range, Toggle


class Campaign(Choice):
    """Which planet's campaign is randomized. With both, you finish by capturing both goal sectors.
    Planets that are not included stay vanilla in game."""
    display_name = "Campaign"
    option_serpulo = 0
    option_erekir = 1
    option_both = 2
    default = 0


CAMPAIGN_PLANETS = {
    Campaign.option_serpulo: ["serpulo"],
    Campaign.option_erekir: ["erekir"],
    Campaign.option_both: ["serpulo", "erekir"],
}


class Goal(Choice):
    """The Serpulo sector you must capture to finish (when Serpulo is part of the campaign).
    Later sectors need much more of the tech tree and take far longer to reach."""
    display_name = "Serpulo Goal"
    option_stained_mountains = 0
    option_windswept_islands = 1
    option_tar_fields = 2
    option_nuclear_production_complex = 3
    option_impact_0078 = 4
    option_desolate_rift = 5
    option_planetary_launch_terminal = 6
    default = 3


GOAL_SECTORS = {
    Goal.option_stained_mountains: "stainedMountains",
    Goal.option_windswept_islands: "windsweptIslands",
    Goal.option_tar_fields: "tarFields",
    Goal.option_nuclear_production_complex: "nuclearComplex",
    Goal.option_impact_0078: "impact0078",
    Goal.option_desolate_rift: "desolateRift",
    Goal.option_planetary_launch_terminal: "planetaryTerminal",
}


class ErekirGoal(Choice):
    """The Erekir sector you must capture to finish (when Erekir is part of the campaign).
    Later sectors need much more of the tech tree and take far longer to reach."""
    display_name = "Erekir Goal"
    option_aegis = 0
    option_intersect = 1
    option_atlas = 2
    option_marsh = 3
    option_peaks = 4
    option_ravine = 5
    option_stronghold = 6
    option_crevice = 7
    option_siege = 8
    option_crossroads = 9
    option_karst = 10
    option_origin = 11
    default = 6


EREKIR_GOAL_SECTORS = {
    ErekirGoal.option_aegis: "erekir:aegis",
    ErekirGoal.option_intersect: "erekir:intersect",
    ErekirGoal.option_atlas: "erekir:atlas",
    ErekirGoal.option_marsh: "erekir:marsh",
    ErekirGoal.option_peaks: "erekir:peaks",
    ErekirGoal.option_ravine: "erekir:ravine",
    ErekirGoal.option_stronghold: "erekir:stronghold",
    ErekirGoal.option_crevice: "erekir:crevice",
    ErekirGoal.option_siege: "erekir:siege",
    ErekirGoal.option_crossroads: "erekir:crossroads",
    ErekirGoal.option_karst: "erekir:karst",
    ErekirGoal.option_origin: "erekir:origin",
}


class ResearchCostPercent(Range):
    """Percentage of the normal resource cost for each research check.
    Lower values make the campaign faster. Every research check still costs at least 1 of each resource."""
    display_name = "Research Cost Percent"
    range_start = 10
    range_end = 200
    default = 100


class EnergyLink(Toggle):
    """Adds the Energy Link Bridge (Serpulo) and Energy Link Beam Bridge (Erekir), a battery that shares power with the multiworld's Energy Link pool.
    25% of the energy sent to the pool is lost in the transfer. One Mindustry power unit is 1 kJ."""
    display_name = "Energy Link"


class RevealItemsInTree(DefaultOnToggle):
    """Research tree entries show the name and icon of the item they send.
    Your own blocks, units, sectors and shipments use their own icon; items for other worlds use the Archipelago logo.
    Turn off to keep the original names and icons, so you do not know what an entry holds until you research it."""
    display_name = "Reveal Items In Research Tree"


class GoalType(Choice):
    """How each campaign planet is won.
    goal_sector: capture the Serpulo Goal / Erekir Goal sector.
    resources: hold the Amount Of Resources Required of every resource of the planet's research tree, counted over the
    cores of all its sectors (as research does).
    conquest: capture every sector of the planet's research tree."""
    display_name = "Goal Type"
    option_goal_sector = 0
    option_resources = 1
    option_conquest = 2
    default = 0


class AmountOfResourcesRequired(Range):
    """With the resources goal type: how much of each resource you must hold."""
    display_name = "Amount Of Resources Required"
    range_start = 100
    range_end = 100000
    default = 2000


class SectorsAsLocations(DefaultOnToggle):
    """Capturing a sector is a check, and sectors are items: you can only launch to a sector once you have its item.
    Off: sectors are neither checks nor items. Researching a sector's entry in the tree unlocks it, as in the normal
    game."""
    display_name = "Sectors As Locations"


class ResourcesAsLocations(DefaultOnToggle):
    """Producing a resource or liquid for the first time is a check."""
    display_name = "Resources As Locations"


class ProgressiveDrills(Toggle):
    """Drills become progressive items: Serpulo Pneumatic, Laser and Airblast Drill; Erekir Impact Drill, Large Plasma
    Bore and Eruption Drill. Unit lines and Serpulo reconstructors are always progressive."""
    display_name = "Progressive Drills"


class ProgressiveGenerators(Toggle):
    """Generators become progressive items: Serpulo Combustion, Steam, Thermal and Differential Generator, Thorium
    Reactor, Impact Reactor and RTG Generator; Erekir Chemical Combustion Chamber, Pyrolysis Generator, Flux Reactor
    and Neoplasia Reactor."""
    display_name = "Progressive Generators"


class ProgressivePumps(Toggle):
    """Serpulo pumps become progressive items: Mechanical, Rotary and Impulse Pump."""
    display_name = "Progressive Pumps"


class LogisticDistribution(Choice):
    """Where the basic logistics go (Serpulo: Junction, Router, Bridge Conveyor, Power Node, Conduit, Liquid Junction,
    Liquid Router, Bridge Conduit; Erekir: Duct Router, Duct Bridge, Reinforced Conduit, Reinforced Liquid Junction,
    Reinforced Liquid Router, Reinforced Bridge Conduit).
    randomized: anywhere. early: early in any world. local_early: early in your own world.
    starter: you start with them."""
    display_name = "Logistic Distribution"
    option_randomized = 0
    option_early = 1
    option_local_early = 2
    option_starter = 3
    default = 1


class MakeEarlyRoadblocksLocal(Toggle):
    """Places items that are needed early in your own world, early: Serpulo Graphite Press, Silicon Smelter and
    Combustion Generator; Erekir Impact Drill, Reinforced Conduit, Ship Fabricator and the first ship."""
    display_name = "Make Early Roadblocks Local"


class MilitaryLevelTracking(DefaultOnToggle):
    """Logic also expects enough turrets, walls and units before the harder sectors: every defense research is worth
    military points, and those sectors need a minimum score."""
    display_name = "Military Level Tracking"


class TutorialSkip(Toggle):
    """You start with what the first sector's tutorial needs (Serpulo: Conveyor, Duo, Scatter, Mechanical Drill, Copper
    Wall and Frozen Forest; Erekir: the Onset's blocks, Breach, Beryllium Wall, Tank Fabricator, Stell and Aegis),
    and you may launch once to any sector you have, from the Archipelago window, without a captured sector."""
    display_name = "Tutorial Skip"


class DisableInvasions(Toggle):
    """Enemy bases do not invade the sectors you hold (Serpulo)."""
    display_name = "Disable Invasions"


class FasterProduction(Toggle):
    """Factories make twice as much, drills mine twice as fast and pumps pump twice as much, for the campaign planets."""
    display_name = "Faster Production"


class FasterUnitProduction(Toggle):
    """Unit factories, reconstructors and assemblers take half the time. This applies to the enemy too."""
    display_name = "Faster Unit Production"


class FasterConveyor(Toggle):
    """Conveyors, ducts, bridges, junctions, unloaders and mass drivers move items twice as fast."""
    display_name = "Faster Conveyor"


class Shipments(DefaultOnToggle):
    """Resource shipments are filler. With this and every other filler and trap off, the filler is Nothing."""
    display_name = "Resource Shipments"


class ConstructionSpeedBuffs(Toggle):
    """Adds Construction Speed Buffs to the filler: each makes you and your units build 10% faster."""
    display_name = "Construction Speed Buffs"


class ResearchDiscountBuffs(Toggle):
    """Adds Research Discount Buffs to the filler: each makes research 5% cheaper, up to 99% (at most 20 of them).
    Goal requirements are not discounted."""
    display_name = "Research Discount Buffs"


class FactoryMalfunctionTrap(Toggle):
    """Adds Factory Malfunction Traps: a few of your buildings explode. Your core and core unit are spared."""
    display_name = "Factory Malfunction Trap"


class LaunchWaveTrap(Toggle):
    """Adds Launch Wave Traps (Serpulo): the next enemy wave comes at once."""
    display_name = "Launch Wave Trap"


class TrapPercentage(Range):
    """Share of the filler that is traps, when any trap is on."""
    display_name = "Trap Percentage"
    range_start = 0
    range_end = 100
    default = 15


class DeathLinkMode(Choice):
    """What Death Link watches and does.
    unit: your core unit dies, and dies when someone else dies.
    core: losing a sector (all cores destroyed) sends a death; receiving one destroys your cores.
    core_russian_roulette: like core, but a received death only destroys your cores by chance: 1 in the number of
    chambers left, which drops by one on each miss and resets when it fires."""
    display_name = "Death Link Mode"
    option_unit = 0
    option_core = 1
    option_core_russian_roulette = 2
    default = 0


class CoreRussianRouletteChambers(Range):
    """Chambers of the core russian roulette Death Link mode."""
    display_name = "Core Russian Roulette Chambers"
    range_start = 2
    range_end = 100
    default = 6


class RandomizeCoreUnitsWeapon(Toggle):
    """Serpulo core units (Alpha, Beta, Gamma) get the weapon of another unit. Erekir core units (Evoke, Incite,
    Emanate) get the ability of another unit and can be hit."""
    display_name = "Randomize Core Units Weapon"


@dataclass
class MindustryOptions(PerGameCommonOptions):
    campaign: Campaign
    goal_type: GoalType
    goal: Goal
    erekir_goal: ErekirGoal
    amount_of_resources_required: AmountOfResourcesRequired
    research_cost_percent: ResearchCostPercent
    sectors_as_locations: SectorsAsLocations
    resources_as_locations: ResourcesAsLocations
    progressive_drills: ProgressiveDrills
    progressive_generators: ProgressiveGenerators
    progressive_pumps: ProgressivePumps
    logistic_distribution: LogisticDistribution
    make_early_roadblocks_local: MakeEarlyRoadblocksLocal
    military_level_tracking: MilitaryLevelTracking
    tutorial_skip: TutorialSkip
    disable_invasions: DisableInvasions
    faster_production: FasterProduction
    faster_unit_production: FasterUnitProduction
    faster_conveyor: FasterConveyor
    shipments: Shipments
    construction_speed_buffs: ConstructionSpeedBuffs
    research_discount_buffs: ResearchDiscountBuffs
    factory_malfunction_trap: FactoryMalfunctionTrap
    launch_wave_trap: LaunchWaveTrap
    trap_percentage: TrapPercentage
    death_link: DeathLink
    death_link_mode: DeathLinkMode
    core_russian_roulette_chambers: CoreRussianRouletteChambers
    randomize_core_units_weapon: RandomizeCoreUnitsWeapon
    energy_link: EnergyLink
    reveal_items_in_tree: RevealItemsInTree


OPTION_GROUPS = [
    OptionGroup("Goal", [Campaign, GoalType, Goal, ErekirGoal, AmountOfResourcesRequired]),
    OptionGroup("Randomization", [SectorsAsLocations, ResourcesAsLocations, ProgressiveDrills, ProgressiveGenerators,
                                  ProgressivePumps, LogisticDistribution, MakeEarlyRoadblocksLocal,
                                  MilitaryLevelTracking, ResearchCostPercent, RevealItemsInTree]),
    OptionGroup("Quality of life", [TutorialSkip, DisableInvasions, FasterProduction, FasterUnitProduction,
                                    FasterConveyor]),
    OptionGroup("Filler and traps", [Shipments, ConstructionSpeedBuffs, ResearchDiscountBuffs, FactoryMalfunctionTrap,
                                     LaunchWaveTrap, TrapPercentage]),
    OptionGroup("Death Link and core units", [DeathLink, DeathLinkMode, CoreRussianRouletteChambers,
                                              RandomizeCoreUnitsWeapon]),
    OptionGroup("Energy Link", [EnergyLink]),
]
