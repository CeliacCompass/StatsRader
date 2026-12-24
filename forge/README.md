# StatsRader for Forge 1.8.9

StatsRader as a regular Forge mod: Bed Wars stats right inside Minecraft, without the desktop app and without inject.

## Features

- **Tab list:** stats table with stars in Hypixel prestige colours, FKDR, BBLR, WLR, wins, finals, beds and Urchin tags
- **Nametags:** stars and FKDR as an extra line under other players' names. It follows Minecraft's own visibility rules, so there is no line for invisible players or hidden team names.
- **Auto `/who`** when a Bed Wars round starts
- **Chat notice** for strong opponents (by default over 400 stars or FKDR above 5; both limits can be changed in `/config`) and for nicked players
- **`/config`** for all display options, the alert limits, the background and your API keys
- **Menu key:** choose a key under **Menu key** in `/config`; it then opens (and closes) the settings while you play

## Installation

1. Install [Forge 1.8.9](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.8.9.html) (`11.15.1.2318`), or create a Forge 1.8.9 instance in a launcher such as the Modrinth App
2. Put `StatsRader-Forge-<version>.jar` from the [releases](https://github.com/RainStainn/StatsRader/releases) into the `mods` folder
3. Start Minecraft with the Forge profile (Java 8)

## Setup in game

- `/config` → **API keys …** → paste your Hypixel API key (Ctrl+V) → Save
- You get a Hypixel key from the [Hypixel Developer Dashboard](https://developer.hypixel.net/). The Urchin key is optional.

You can also use commands:

| Command | What it does |
|---|---|
| `/config` | open the settings |
| `/statsrader key <key>` | save your Hypixel API key |
| `/statsrader urchin <key>` | save your Urchin key |
| `/statsrader mode <overall\|solo\|doubles\|3s\|4s\|4v4>` | Bed Wars mode used for the stats |
| `/statsrader server <address>` | allow an extra Hypixel address (for example a proxy) |

If you also use the StatsRader desktop app, you don't have to enter anything twice: the mod and the app read the same settings (`%LOCALAPPDATA%\BedwarsTab\settings.properties`).

## Privacy

- Keys are stored only on your PC and are never shown again in game.
- StatsRader commands are handled locally by Forge and are never sent to the server.
- The mod asks the Hypixel API and, with a key, the Urchin API for the stats of the players in your game. No other data is sent.
- The mod is only active on Hypixel and on addresses you explicitly allow.

## Hypixel rules

Hypixel treats stats overlays and automatic `/who` as "use at your own risk". StatsRader only shows publicly available stats and changes neither gameplay nor network packets.

## Building

Requirement: JDK 17 (for Gradle). Gradle downloads the Java 8 JDK for the mod by itself.

```bash
cd forge
gradlew build
```

The finished jar is in `forge/build/libs/`. `gradlew runClient` starts Forge 1.8.9 for testing with its own data folder (`forge/run/statsrader-data`), so your real settings stay untouched.

## How it is built

The mod shares its stats logic with the desktop app (Hypixel and Urchin requests, prestige colours, round detection, settings): Gradle compiles it straight from `../src`, so those files must stay Java 8 compatible. Inside the mod jar they live in their own package (`local.bedwarstab.forge.shared`), so they can never clash with other programs. Gson is bundled as well (Apache License 2.0, licence in `META-INF/licenses/gson`).
