from dataclasses import dataclass

from Options import Choice, DefaultOnToggle, PerGameCommonOptions, Range, Toggle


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


@dataclass
class MindustryOptions(PerGameCommonOptions):
    campaign: Campaign
    goal: Goal
    erekir_goal: ErekirGoal
    research_cost_percent: ResearchCostPercent
    energy_link: EnergyLink
    reveal_items_in_tree: RevealItemsInTree
