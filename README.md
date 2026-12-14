# Mindustry Archipelago

An [Archipelago](https://archipelago.gg) multiworld randomizer for Mindustry's Serpulo and Erekir campaigns
(build 160.8, v8).
It has two parts:

- `apworld/mindustry`: the Archipelago world (`mindustry.apworld`) that generates seeds.
- `mod`: a Java mod for the desktop game that connects to the Archipelago server.

## Author's note

This mod exists because i cannot be bothered to install a separate mindustry install when i want to play Archipelago. A simple steam install + mod is easier imo.

> [!IMPORTANT]
> THIS MOD'S FEATURE ARE MOSLY REPRODUCED FROM ACTUAL HUMAN WORK HERE: https://github.com/JohnMahglass/Mindustry-Archipelago-Randomizer

You might guess from the line above, this whole repo was made using AI. This is a shameless reproduction and you should trust the original author's a lot more than me.
I do not want to spark drama with the AP community. This is for my friends and my personal use. I made it public in case anyone values how it's done (for reference for another clanker?). 

This could have been private but i might as well put it out there for anyone who wants to use it.

TLDR: I'm stealing someone else's code and putting it through AI because i'm lazy. I'm a bad guy don't trust me.


## How it plays

- `campaign` picks Serpulo, Erekir or both. Each included planet's research tree is replaced by an Archipelago
  tree with the same shape, research costs and objectives. Researching an entry sends a check; it does not unlock
  the block. Planets outside the campaign stay vanilla.
- **Locations:** research every block and unit, capture every campaign sector, and produce every resource and
  liquid in the tree for the first time (222 on Serpulo, 151 on Erekir).
- **Items:** every block and unit in the tree, and every sector except the first. You can only launch to a sector
  once you have its item. Serpulo starts with Conveyor, Mechanical Drill and Duo; Erekir with Duct, Plasma Bore,
  Turbine Condenser and Beam Node. Filler items are resource shipments delivered to the core of the sector you
  are playing, on a planet that uses that resource.
- **Goal:** capture the `goal` sector (Serpulo, default Nuclear Production Complex) and/or the `erekir_goal` sector
  (default Stronghold).
- **Options:** `campaign`, `goal_type` (goal sector, resources or conquest), `goal`, `erekir_goal`,
  `amount_of_resources_required`, `research_cost_percent` (10-200), `sectors_as_locations`, `resources_as_locations`,
  progressive drills/generators/pumps (unit lines are always progressive), `logistic_distribution`,
  `make_early_roadblocks_local`, `military_level_tracking`, `tutorial_skip`, `disable_invasions`, faster
  production/units/conveyors, buffs and traps, Death Link (unit, core, core russian roulette),
  `randomize_core_units_weapon`, `energy_link`, and `reveal_items_in_tree` (on by default: entries show the item they
  send, with the Archipelago logo for other players' items). See `apworld/mindustry/docs/en_Mindustry.md`.
- **Energy Link:** an Energy Link Bridge block for each planet shares power with the team's `EnergyLink{team}` pool
  (1 power unit = 1 kJ, 25% lost when depositing). Each power grid is balanced on its own, its bridges evenly. The pool is shown on the HUD and on the bridges.

Logic comes from data extracted from the game itself: the tech trees, research costs and objectives, block power
use, and what is on every sector map, including the maps' tutorial objectives and landing loadouts. A sector's
resources count once it can be played: the first sector (Ground Zero, The Onset) from the start, any other one once
you have its item and the first sector is captured, because the game only launches from a captured sector (on
Erekir the launching sector must also hold the destination's loadout resources). Capturing a sector needs what the
tech tree lists as preparation for it plus the map's visible objectives: Ground Zero holds back its waves until
Copper Walls and a Scatter are built, and The Onset asks for a Breach, a Stell and Beryllium Walls. Serpulo
production uses hand-written recipes; Erekir production is derived from the dumped blocks (drill tiers against ore
hardness, wall and floor ores, vents for turbine condensers, liquid floors for pumps, heat and power use).

## Install and play

See [apworld/mindustry/docs/setup_en.md](apworld/mindustry/docs/setup_en.md). In short: install `dist/mindustry.apworld`
in Archipelago and `dist/archipelago-mindustry.jar` in Mindustry. Run Mindustry with its own data folder
(`MINDUSTRY_DATA_DIR`), then connect from the Archipelago button in the main menu. In game, `Y` or the pause
menu opens the same window, with the chat and hint buttons.

Archipelago mode takes over the unlocks of the campaign planets in the data folder it runs in. The previous unlocks are backed up and
restored by Settings > Archipelago > Leave Archipelago mode. Captured sectors are not reset, so use a separate data
folder for a clean run.

## Test setup (justfile)

With [just](https://github.com/casey/just), the Steam copy of Mindustry and Archipelago installed in `/opt/Archipelago`:

```sh
just play           # build, install the apworld, generate from testing/players, host on localhost:38281,
                    # launch Mindustry connected as that slot; the server stops when the game closes
just play erekir    # same with testing/players-erekir (also: just play both)
just reset          # forget the test game's data folder (testing/run/saves)
```

The game runs from the Steam install with its own data folder (`testing/run/saves`), never your normal saves. A
`steam_appid.txt` in `testing/run` keeps the Steam build from restarting itself through Steam (which would use the
normal saves folder). Steam can be running or not. Other recipes: `just build`, `just generate`, `just serve`,
`just launch [slot]`, `just data`, `just sprites`, `just test <archipelago-source>`. Override paths with
`MINDUSTRY_STEAM_DIR`, `MINDUSTRY_JAR`, `ARCHIPELAGO_DIR` and `AP_PORT`.

## Building

```sh
# 1. Extract game data from desktop.jar (only needed when the game updates)
J=~/.local/share/Steam/steamapps/common/Mindustry/jre/desktop.jar
javac -d /tmp/dump -cp "$J" tools/dump/DumpGameData.java
java -cp "$J:/tmp/dump" DumpGameData "$J" tools/game_dump.json
python3 tools/gen_data.py tools/game_dump.json "$J"   # writes game_data.json for both halves

# 2. Mod jar (MINDUSTRY_JAR can point at another desktop.jar / Mindustry.jar)
mod/build.sh                                          # -> mod/build/archipelago-mindustry.jar

# 3. Sprites (only if changed; needs Pillow)
python3 tools/make_sprites.py

# 4. apworld
python3 tools/build_apworld.py                        # -> dist/mindustry.apworld
```

Item and location ids are assigned in tech tree order by `tools/gen_data.py`. If the tree changes in a game update,
bump `DATA_VERSION` there. The mod refuses multiworlds generated with a different data version, and refuses to start
Archipelago mode if the game's tree does not match the data.

## Releases

`.github/workflows/build.yml` builds both files on every push and pull request against the official `Mindustry.jar`
of the build in `game_data.json`, runs the world tests and the protocol test against Archipelago
`ARCHIPELAGO_VERSION`, and keeps `dist/` as a workflow artifact. To release, set the same version in
`mod/assets/mod.hjson` and `apworld/mindustry/archipelago.json` (`python3 tools/check_versions.py` checks them),
then push a tag `v<version>`: the workflow creates a draft GitHub release with `archipelago-mindustry.jar` and
`mindustry.apworld` attached, to review and publish.

## Testing

- `tools/run_ap_tests.sh /path/to/Archipelago` runs Archipelago's generic world tests and `apworld/mindustry/test`
  for this world only.
- `mod/test/ProtocolTest.java` talks to a running Archipelago server with the mod's network code, without the game.
  It covers login, refusal, items, checks, chat, reconnect, Energy Link operations and the goal.
- The mod has an in-game self-test for development:
  `-Darchipelago.selftest=host:port/Slot -Darchipelago.selftest.out=result.txt`. It starts an Archipelago run in the
  data folder, checks unlocks against the server, researches a check, and with Energy Link on also lands on Ground
  Zero and moves energy through bridges on separate grids. Only use it with a throwaway `MINDUSTRY_DATA_DIR`. Run it through
  `just launch` (which sets up `steam_appid.txt`) or with the non-Steam `Mindustry.jar`: started directly without
  that file, the Steam build relaunches itself through Steam on the normal saves folder.

## Known limitations

- Erekir logic is derived from block and map data rather than played through; expect rough edges in the late
  Erekir game.
- Resources shared by both planets (graphite, silicon, ...) are reset with the campaign planet's tree, and set back
  to their old state when leaving Archipelago mode, even if you produced them meanwhile on a planet outside the
  campaign.
- Desktop only (the mod is a Java mod that is not dexed for Android).
- Resource shipments and starting resources unlock their resource early, so some "Produce" checks can complete
  before logic expects them. That only gives extra access, never less.
- Procedurally generated (non-preset) sectors are not part of the logic, though you can still use them.
- Multiplayer co-op on one slot is untested.

## License

MIT, see [LICENSE](LICENSE).
