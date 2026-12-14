# Mindustry

## What does randomization do to this game?

The tech tree of each planet in the campaign (Serpulo, Erekir or both, chosen with the `campaign` option) is
replaced by an Archipelago tree with the same shape, research costs and objectives. Each entry in it is a check:
researching it sends an item to someone in the multiworld instead of unlocking the block. The blocks, units and
sectors themselves are items that arrive from the multiworld. Planets outside the campaign stay vanilla.

## What is the goal of Mindustry when randomized?

Capture the goal sector of each planet in the campaign: `goal` for Serpulo (Nuclear Production Complex by default)
and `erekir_goal` for Erekir (Stronghold by default). With both planets, both sectors must be captured.

## What items and locations get shuffled?

Locations, for each planet in the campaign:
- **Research** every block and unit of the planet's tech tree.
- **Capture** every campaign sector of the planet, the first one (Ground Zero, The Onset) included.
- **Produce** every resource and liquid of the tree for the first time. Resources found on both planets have an
  Erekir version of the location, such as "Produce Graphite (Erekir)".

Items:
- Every block and unit in the planet's tech tree. Serpulo starts with Conveyor, Mechanical Drill and Duo; Erekir
  starts with Duct, Plasma Bore, Turbine Condenser and Beam Node.
- Every campaign sector except the first one. You can only launch to a sector once you have its item, and, as in
  the normal game, once the first sector of the planet is captured. Ground Zero's tutorial holds back its waves
  until you build Copper Walls and a Scatter, so those two items are needed before anything else opens up; The
  Onset similarly asks for a Breach, a Stell and Beryllium Walls.
- Resource shipments as filler, delivered to the core of the sector you are playing. Each one waits for a sector
  of a planet that uses that resource (beryllium for Erekir, copper for Serpulo; graphite works on either).

Resources the game counts as known from the start (copper, sand and water) send their Produce checks right away.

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
