# StatsRader für Forge 1.8.9

Der StatsRader als normaler Forge-Mod: Bedwars-Stats direkt in Minecraft, ohne Desktop-App und ohne Inject.

## Funktionen

- **Tab-Liste:** Stats-Tabelle mit Sternen in Hypixel-Prestige-Farben, FKDR, BBLR, WLR, Wins, Finals, Betten und Urchin-Tags
- **Nametags:** Sterne und FKDR als zusätzliche Zeile unter dem Namen anderer Spieler, mit Minecrafts eigenen Sichtbarkeitsregeln (keine Zeile bei unsichtbaren Spielern oder versteckten Team-Namen)
- **Auto-`/who`** beim Start einer Bedwars-Runde
- **Chat-Hinweis** bei starken Gegnern (über 400 Sterne oder FKDR über 5) und bei genickten Spielern
- **`/config`** für alle Anzeigen, den Hintergrund und die API-Keys

## Installation

1. [Forge 1.8.9](https://files.minecraftforge.net/net/minecraftforge/forge/index_1.8.9.html) (Version `11.15.1.2318`) installieren, oder in einem Launcher wie der Modrinth App eine Forge-1.8.9-Instanz anlegen
2. `StatsRader-Forge-<Version>.jar` aus den [Releases](https://github.com/CeliacCompass/StatsRader/releases) in den `mods`-Ordner legen
3. Minecraft mit dem Forge-Profil starten (Java 8)

## Einrichtung im Spiel

- `/config` → **API-Keys …** → Hypixel-API-Key einfügen (Strg+V) → Speichern
- Den Hypixel-Key gibt es im [Hypixel Developer Dashboard](https://developer.hypixel.net/). Der Urchin-Key ist optional.

Alternativ per Befehl:

| Befehl | Wirkung |
|---|---|
| `/config` | Einstellungen öffnen |
| `/statsrader key <Key>` | Hypixel-API-Key speichern |
| `/statsrader urchin <Key>` | Urchin-Key speichern |
| `/statsrader mode <overall\|solo\|doubles\|3s\|4s\|4v4>` | Bedwars-Modus für die Stats |
| `/statsrader server <Adresse>` | zusätzliche Hypixel-Adresse erlauben (z. B. einen Proxy) |

Wer die StatsRader-Desktop-App nutzt, muss nichts doppelt eintragen: Mod und App lesen dieselben Einstellungen (`%LOCALAPPDATA%\BedwarsTab\settings.properties`).

## Datenschutz

- Keys werden nur lokal auf deinem PC gespeichert und im Spiel nie wieder angezeigt.
- StatsRader-Befehle werden von Forge lokal verarbeitet und nie an den Server gesendet.
- Der Mod fragt die Hypixel-API und – mit Urchin-Key – die Urchin-API nach den Stats der Spieler in deiner Runde ab. Sonst werden keine Daten verschickt.
- Aktiv ist der Mod nur auf Hypixel und auf ausdrücklich erlaubten Adressen.

## Hinweis zu Hypixel

Stats-Overlays und automatisches `/who` gelten auf Hypixel als Mods auf eigenes Risiko („use at your own risk“). StatsRader zeigt nur öffentlich verfügbare Stats an und verändert weder das Gameplay noch die Netzwerkpakete.

## Selbst bauen

Voraussetzung: JDK 17 (für Gradle). Das Java-8-JDK für den Mod lädt Gradle automatisch.

```bash
cd forge
gradlew build
```

Die fertige Datei liegt danach unter `forge/build/libs/`. `gradlew runClient` startet Forge 1.8.9 zum Testen mit einem eigenen Datenordner (`forge/run/statsrader-data`), echte Einstellungen bleiben unberührt.

## Aufbau

Die Stats-Logik (Hypixel-/Urchin-Abfragen, Prestige-Farben, Rundenerkennung, Einstellungen) teilt sich der Mod mit der Desktop-App: Gradle kompiliert sie direkt aus `../src`. Diese Dateien müssen deshalb Java-8-kompatibel bleiben. Im Mod-JAR liegen sie unter einem eigenen Paket (`local.bedwarstab.forge.shared`), damit sie nie mit anderen Programmen kollidieren. Gson ist ebenfalls eingebettet (Apache License 2.0, Lizenz unter `META-INF/licenses/gson`).
