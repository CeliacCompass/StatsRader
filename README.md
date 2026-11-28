<div align="center">
  <img src="assets/statsrader-logo.png" alt="StatsRader" width="240">
  <h1>StatsRader</h1>
  <p>Deine Lobby. Deine Stats. Dein Überblick.</p>
  <p>Bedwars-Statistiken direkt in der Minecraft-Spielerliste.</p>
</div>

## Download

Den Installer **StatsRader_…_x64-setup.exe** findest du unter [Releases](https://github.com/CeliacCompass/StatsRader/releases).
Rund 3 MB, installiert nur für dein Windows-Konto (keine Admin-Rechte), mit Startmenü-Eintrag und Deinstallation über die Windows-Einstellungen. **Updates kommen automatisch:** Beim Start meldet die App eine neue Version, ein Klick installiert sie. Jedes Update ist digital signiert und wird vor der Installation geprüft.

Ab Version 0.4 ist die App in Rust (Tauri) geschrieben und startet in unter einer Sekunde; Java wird nicht mehr mitgeliefert, weil Minecraft seine eigene Java-Version mitbringt. Benötigt werden Windows 10/11 mit 64 Bit (WebView2 ist dort bereits enthalten), Badlion und Minecraft **1.8.9**.

Zum Benutzen brauchst du nur die EXE aus Releases. Die Ordner hier enthalten Quellcode, Tests, Grafiken und Build-Werkzeuge für die Entwicklung.

![StatsRader Desktop-App](previews/statsrader-app.png)

## Funktionen

- Geordnete Tab-Tabelle mit Tag/Sternen, Name, FKDR, BBLR, WLR, Wins und weiteren auswählbaren Statistiken.
- Zusätzliche Zeile mit Sternen und FKDR direkt unter jedem Spielernamensschild; der normale Name bleibt unverändert.
- Individuelle Farbstufen für die Statistikwerte; Urchin-Tags und serverseitige HP/Score-Werte ganz rechts.
- **`/config`** für Statistikspalten, Hintergrundtransparenz und den unabhängigen Schalter **Nametag-Stats**.
- Automatisches **`/who`** beim erkannten Bedwars-Rundenstart.
- Maskierte API-Key-Felder und Key-Wechsel während des Spiels.
- **Inject** und **Deaktivieren** für eine vorbereitete Spielsitzung.
- Optionale zusätzliche Hypixel-Serveradressen für verwendete Proxys.

## Schnellstart

1. EXE herunterladen und öffnen.
2. Eigene Hypixel- und Urchin-API-Keys eintragen und **Keys speichern** anklicken. Ein alter Seraph-Key ist kein Urchin-Key und wird nicht übernommen.
3. Minecraft und Badlion vollständig schließen, einschließlich des Symbols im Infobereich.
4. In StatsRader **Badlion starten** anklicken, anschließend Minecraft **1.8.9** öffnen.
5. In StatsRader **Inject** anklicken und auf Hypixel die Spielerliste mit **Tab** öffnen.
6. Mit **`/config`** die Anzeige anpassen.

Badlion sperrt das nachträgliche Verbinden mit einem laufenden Spiel; StatsRader umgeht diese Sperre nicht. Deshalb wird StatsRader beim Spielstart geladen: entweder über **Badlion starten** in der App, oder dauerhaft über den Schalter **Badlion immer mit StatsRader starten** – dann reicht Badlions eigene Verknüpfung, und Inject funktioniert, sobald Minecraft läuft. Der Schalter gilt für alle Java-Programme deines Windows-Kontos; vor dem Löschen von StatsRader bitte ausschalten. Neue App-Versionen benötigen einen Neustart von Minecraft.

## API-Keys und lokale Daten

**Im Download und im Quellcode sind keine persönlichen API-Keys enthalten.** Jeder verwendet eigene Zugänge. Abgelaufene Keys können in der App ersetzt werden.

Einstellungen liegen unter `%LOCALAPPDATA%\BedwarsTab\settings.properties`, entpackte App-Versionen unter `%LOCALAPPDATA%\BedwarsTab\app`. Die Keys sind im Eingabefeld maskiert, in der lokalen Einstellungsdatei jedoch im Klartext gespeichert. Diese Datei und eigene Logs nicht hochladen oder weitergeben.

Hypixel-Keys werden für Statistikabfragen an Hypixel verwendet. Urchin-Abfragen verwenden die dokumentierte Player-API mit `sources=GAME`; die API liefert Tags zum Spieler. Ein Tag ist eine Anbieter-Markierung und kein eigenständiger Beweis für Cheating. Die Urchin-Anbindung nutzt die [offizielle Urchin-API](https://docs.urchin.ws/).

## Status

Experimentelle Beta für Badlion 1.8.9. Die automatisierten Funktions- und Pakettests sind bestanden; Client-Updates können die Integration verändern. Ein vollständiger Test der portablen Ausgabe auf einem zweiten Badlion-PC steht noch aus.

Die EXE ist noch nicht digital signiert. Zu jedem Download gehört eine SHA-256-Datei zum Prüfsummenvergleich.

## Entwicklung

Build, Voraussetzungen und Tests: [docs/BUILD.md](docs/BUILD.md).
Die Desktop-App liegt in [`desktop/`](desktop) (Rust/Tauri, Oberfläche in HTML/CSS). `tools\desktop.ps1` baut und testet den Java-Teil fürs Spiel, führt die Rust-Tests aus, erzeugt den signierten Installer und `latest.json` für die automatischen Updates und prüft die Signatur gegen den öffentlichen Schlüssel der App. Voraussetzungen: Rust (`winget install Rustlang.Rustup`), Visual Studio Build Tools mit C++, Node.js und der private Update-Schlüssel unter `%USERPROFILE%\.tauri\statsrader-updater.key` (nie ins Repository).
Drittanbieter-Komponenten: [desktop/THIRD-PARTY.txt](desktop/THIRD-PARTY.txt) (Desktop-App ab 0.4) und [packaging/THIRD-PARTY.txt](packaging/THIRD-PARTY.txt) (bisherige Java-App).

Badlion-, Minecraft- und OptiFine-Clientdateien werden nicht mitgeliefert. StatsRader ist kein offizielles Produkt von Badlion, Hypixel, Mojang, Urchin oder Seraph.
