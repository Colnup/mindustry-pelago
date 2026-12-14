# Mindustry Archipelago Setup Guide

## Required software

- Mindustry build 160 (v8) for desktop (Steam or itch.io).
- The Archipelago mod for Mindustry (`archipelago-mindustry.jar`), desktop only.
- [Archipelago](https://github.com/ArchipelagoMW/Archipelago/releases) 0.6.4 or newer, with `mindustry.apworld`
  installed (double-click it, or copy it into the `custom_worlds` folder).

## Use a separate data folder

Archipelago takes over the unlocks and research of the campaign planets (Serpulo, Erekir or both) in the data
folder it runs in. Give it its own folder
so your normal campaign is not touched. Mindustry reads the folder from the `MINDUSTRY_DATA_DIR` environment
variable.

- Steam: right-click Mindustry, Properties, Launch Options:
  - Linux / macOS: `MINDUSTRY_DATA_DIR="$HOME/mindustry-archipelago" %command%`
  - Windows: start the game from a shortcut or script that sets `MINDUSTRY_DATA_DIR` first.
- Standalone: `MINDUSTRY_DATA_DIR=~/mindustry-archipelago java -jar Mindustry.jar`

## Installing the mod

In Mindustry, open Mods, Import Mod, Import File, and pick `archipelago-mindustry.jar`. Restart the game.

## Connecting

1. Open the Archipelago button in the main menu (also under Settings, Archipelago).
2. Enter the server address (for example `archipelago.gg:38281`), your slot name and the password if there is one.
3. Press Connect. The first time you connect to a new multiworld the mod asks to reset the research of the
   campaign planets in this data folder.
4. Start or continue the campaign of your planet (Ground Zero on Serpulo, The Onset on Erekir). The research
   tree now shows the Archipelago checks.

You can keep playing while disconnected: checks are sent the next time you connect.

## Chat and hints in game

While playing a sector, press `Y` (rebindable under Settings, Controls, Archipelago) or use the Archipelago
button in the pause menu to open the Archipelago window. It shows the message log and has a chat field for
messages and server commands such as `!hint`, `!release` or `!collect`. "Hints (!hint)" shows your hint points and
the hints you already have; "Hint an item..." lists the items you have not received yet and asks the server
where one of them is (this costs hint points).

## Leaving Archipelago mode

Settings, Archipelago, "Leave Archipelago mode" restores the unlocks this data folder had before it was first
used for Archipelago and brings back the normal tech tree.

## Energy Link

If your options enable `energy_link`, build Energy Link Bridges (Power category, on either planet) to share power
with the multiworld's Energy Link. The Archipelago window shows the current pool.
