# Mindustry

## What does randomization do to this game?

The tech tree of each planet in the campaign (Serpulo, Erekir or both, chosen with the `campaign` option) is
replaced by an Archipelago tree with the same shape, research costs and objectives. Each entry in it is a check:
researching it sends an item to someone in the multiworld instead of unlocking the block. The blocks, units and
sectors themselves are items that arrive from the multiworld. Planets outside the campaign stay vanilla.

## What is the goal of Mindustry when randomized?

It depends on `goal_type`, and applies to each planet in the campaign (with both planets, both must be won):
- `goal_sector` (default): capture the goal sector: `goal` for Serpulo (Nuclear Production Complex by default) and
  `erekir_goal` for Erekir (Stronghold by default).
- `resources`: hold `amount_of_resources_required` of every resource of the planet's tree, counted over the cores of
  all its sectors (as research counts them). Erekir cores keep sand and other resources they would normally burn.
- `conquest`: capture every sector of the planet's tree.

If you met your goal while offline, connect and use Settings > Archipelago > Verify victory.

## What items and locations get shuffled?

Locations, for each planet in the campaign:
- **Research** every block and unit of the planet's tech tree.
- **Capture** every campaign sector of the planet, the first one (Ground Zero, The Onset) included
  (`sectors_as_locations`, on by default).
- **Produce** every resource and liquid of the tree for the first time (`resources_as_locations`, on by default).
  Resources found on both planets have an Erekir version of the location, such as "Produce Graphite (Erekir)".

Items:
- Every block and unit in the planet's tech tree. Serpulo starts with Conveyor, Mechanical Drill and Duo; Erekir
  starts with Duct, Plasma Bore, Turbine Condenser and Beam Node.
- Progressive items stand in for whole lines: each copy unlocks the next tier. Unit lines are always progressive
  (Serpulo: Ground Units, Support Mechs, Insectoids, Air Units, Support Air Units, Naval Units, Support Naval Units
  and Reconstructors; Erekir: Tanks, Ships and Mechs). Drills, generators and pumps become progressive with
  `progressive_drills`, `progressive_generators` and `progressive_pumps`.
- Every campaign sector except the first one, while `sectors_as_locations` is on. You can only launch to a sector
  once you have its item, and, as in the normal game, once the first sector of the planet is captured. With
  `sectors_as_locations` off, sectors are not items: researching a sector's entry unlocks it as in the normal game. Ground Zero's tutorial holds back its waves
  until you build Copper Walls and a Scatter, so those two items are needed before anything else opens up; The
  Onset similarly asks for a Breach, a Stell and Beryllium Walls.
- Resource shipments as filler, delivered to the core of the sector you are playing. Each one waits for a sector
  of a planet that uses that resource (beryllium for Erekir, copper for Serpulo; graphite works on either).

- Filler can also be Construction Speed Buffs (+10% build speed each), Research Discount Buffs (-5% research cost
  each, up to 99%), and traps when you turn them on: Factory Malfunction (about one building in 95 explodes, never
  a core) and Launch Wave (Serpulo: the next wave comes at once). `trap_percentage` sets the share of traps. With
  `shipments` and every buff off, the filler is Nothing.

Resources the game counts as known from the start (copper, sand and water) send their Produce checks right away.

On Erekir, a fabricator, refabricator or assembler only unlocks once one of the units it makes has arrived too.

## Other options

- `logistic_distribution`: where the basic logistics (junction, router, bridges, conduits, power node; ducts and
  reinforced conduits on Erekir) go: anywhere, early in any world (default), early in your world, or in your
  starting inventory. `make_early_roadblocks_local` places a few early needs (graphite press, silicon smelter,
  combustion generator; impact drill, reinforced conduit, ship fabricator and the first ship) early in your world.
- `military_level_tracking` (on by default): logic expects enough turrets, walls and units before the harder sectors.
- `tutorial_skip`: start with what the first sector's tutorial needs, and launch once per planet to any sector you
  have without a captured sector (Archipelago window, from the main menu).
- `disable_invasions`, `faster_production`, `faster_unit_production` (also for the enemy) and `faster_conveyor`
  change the game while Archipelago mode is on; leaving Archipelago mode puts everything back.
- `randomize_core_units_weapon`: Alpha, Beta and Gamma carry another unit's weapons; Evoke, Incite and Emanate get
  another unit's ability and can be hit. The picks are fixed for the run (`/options` in the Archipelago window lists
  them).

## Death Link

With `death_link` on, `death_link_mode` picks what is shared:
- `unit`: your core unit dying sends a death; a received one destroys your core unit.
- `core`: losing a sector sends a death; a received one destroys your cores.
- `core_russian_roulette`: like `core`, but a received death only destroys your cores with a chance of one in the
  chambers left (`core_russian_roulette_chambers`, 6 by default); each miss removes a chamber.

Settings > Archipelago can turn Death Link off for you whatever the multiworld says, and spare sectors you captured
before.

## Client commands

Type them in the Archipelago window's chat field: `/connect host:port slot [password]`, `/disconnect`, `/status`,
`/options`, `/buffs`, `/clear` and `/help`. Messages starting with `!` go to the server (`!hint`, `!help`...).
Settings > Archipelago can hide player chat, or show only the item messages that involve you.

## Energy Link

With the `energy_link` option on, the Energy Link Bridge (Power category, 2x2) becomes buildable: one version for
Serpulo built from copper and lead, one for Erekir built from beryllium. It is a battery that shares power with the
multiworld's Energy Link pool. Each power grid is handled on its own, and the bridges on one grid share its charge
evenly: when they are above 75% the grid sends the surplus to the pool (a quarter is lost in the transfer, as in
Factorio), below 25% it draws from the pool to get back to half, whatever the bridges of other grids hold. More
bridges on a grid move more energy at a time. The pool's current total is shown at the top of the screen (it can
be hidden in Settings > Archipelago) and as an extra bar on each bridge. One Mindustry power unit is 1 kJ
of Energy Link energy. Bridges only exchange energy while you are connected and playing a campaign sector;
otherwise they are ordinary batteries.

## Which items can be in another player's world?

All of them.

## What does another world's item look like in Mindustry?

With `reveal_items_in_tree` on (the default), each research entry shows what it sends: your own blocks, units,
sectors and shipments with their own name and icon, and items for other players as "Item for Player" with the
Archipelago logo. Turn the option off to see only the original names and icons.

## When the player receives an item, what happens?

The block, unit or sector unlocks with the game's normal unlock notification, and a message appears in the
Archipelago log.
