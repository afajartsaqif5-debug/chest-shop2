# Chest Shop (Minecraft Java 1.16.5, Forge 36.2.42)

A chest-GUI shop that sells **every item in the game, modded items included**. Currency is dollars ($).
Open it with `/shop`.

Server-side only: players do not need the mod installed (it also works in single player).

## Commands

| Command | What it does |
|---|---|
| `/shop` | Open the shop |
| `/shop <text>` | Open the shop filtered by a search (e.g. `/shop iron ingot`) |
| `/balance` or `/bal` | Show your money |
| `/pay <player> <amount>` | Send money to another player |
| `/price` | Buy/sell price of the item in your hand |
| `/sell hand` | Sell the stack in your hand |
| `/sell handall` | Sell every plain copy of the held item in your inventory |
| `/eco give\|take\|set <players> <amount>` | Operators only |
| `/eco reload` | Operators only: re-read prices.json and regenerate prices |

## The GUI

Rows 1-5 show items (45 per page). The bottom row holds the controls:

`[Prev] [Buy/Sell mode] [Amount] [Mod filter] [Balance] [Sort] [Search] [Page] [Next]`

* **Buy mode**: left-click = buy the selected amount, right-click = 1, shift-click = a full stack.
* **Sell mode**: click an item in the shop, or an item in your own inventory, to sell it.
  Shift-click on a shop item sells everything you have of it.
* **Mod filter**: cycles through minecraft and every installed mod. Shift-click shows all.
* Damaged items and items with NBT (enchanted, named, shulker boxes with content...) cannot be sold.

## Prices

Prices are generated automatically the first time the server starts, for every registered item:

1. Built-in prices for vanilla raw materials (iron, diamond, wheat, ...)
2. Otherwise the cheapest crafting/smelting recipe: ingredients x `craftMarkup` (default 1.10)
   (this also works for modded items that have normal recipes)
3. Otherwise a fallback by name or item rarity

All prices are written to `config/chestshop/prices.json`. Edit any value (in dollars) and run
`/eco reload` or restart. A value of `0` (or less) removes the item from the shop.
Your edits are never overwritten; new items from newly added mods are appended automatically.

Other settings (starting balance, sell ratio, markup, rarity fallbacks) are in
`config/chestshop-common.toml`.

## Building

Easiest: download the official 1.16.5-36.2.42 MDK from files.minecraftforge.net, copy the `src/` folder
from this project over the MDK's `src/`, set `version = '1.0.0'` in its build.gradle, and run
`gradlew build` (JDK 8). The jar appears in `build/libs/`.
The `build.gradle` in this folder also works with a Gradle 7.x installation.
Put the jar in the `mods` folder of the server (or your game).
