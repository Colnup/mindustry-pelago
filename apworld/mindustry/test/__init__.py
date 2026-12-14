from test.bases import WorldTestBase


class MindustryTestBase(WorldTestBase):
    game = "Mindustry"

    def can_reach_location(self, location: str) -> bool:
        # resources, power and captures are events: collect whatever is reachable first
        self.multiworld.state.sweep_for_advancements()
        return super().can_reach_location(location)
