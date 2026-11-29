# Building from source

## Desktop app (since 0.4)

The desktop app is a Rust/Tauri project in `desktop/`. One command builds everything:

```powershell
.\tools\desktop.ps1
```

It builds and tests the in-game Java part (see below), embeds its four jars into the app, runs the Rust tests, builds the signed per-user installer, writes `publish/latest.json` for automatic updates and verifies the installer's signature against the public key built into the app. `-SkipJava` reuses the last tested Java build.

Requirements:

- Windows x64, PowerShell, Git
- Rust (`winget install Rustlang.Rustup`) and Visual Studio 2022 Build Tools with the C++ workload
- Node.js (only for the Tauri command-line tool)
- The private update signing key in `%USERPROFILE%\.tauri\statsrader-updater.key`. It must never be committed; without it, installed copies cannot accept updates. Keep a backup.

Rust tests only: `cargo test` in `desktop/src-tauri`. Two extra checks run on demand with `cargo test -- --ignored`: a cross-check against the real Java control mailbox and the installer signature check.

## In-game Java part

Requirements:

- A JDK 17.
- A local Badlion installation with Minecraft 1.8.9 and OptiFine 1.8.9 HD U M5.
- The Minecraft, OptiFine, Guava 17.0 and Authlib 1.5.21 jars referenced by `tools/build.ps1` in the usual AppData folders. These client files are not part of the repository.

```powershell
.\tools\bootstrap.ps1
.\tools\build.ps1 -Candidate
```

`bootstrap.ps1` downloads ASM 9.8, Gson 2.13.1 and a Temurin JDK 17 from their official sources. A different JDK path can be set in `.deps/jdk-path.txt`. The build creates a new version under `releases/`, runs the tests and then updates `releases/app.txt`. Existing versions are never overwritten.

## Tests

Among other things, the build checks the stat and colour thresholds, prestige colours, Tab alignment, transparency, settings persistence, the worker lifecycle, auto `/who`, chat alerts and activating/deactivating the agent in separate test JVMs. The tests use no real API keys and do not touch a running Badlion.

The classes in `tests/fixture/` are small local test doubles for the game interfaces used. A passing test does not replace an integration test with a new Badlion version.

## Former Java desktop app (up to 0.3)

`tools\package.ps1` still builds the former portable Java app (`publish/StatsRader-Portable.exe` with a reduced Java runtime). It needs the .NET Framework C# compiler and `jlink`, and is pinned to **Temurin 17.0.20.1+1**, JDK revision `79597447bd94`; the matching unmodified source archives must be in `.deps/redistribution-sources/`:

| File | Source | SHA-256 |
| --- | --- | --- |
| `temurin-jdk17u-79597447bd94.tar.gz` | [OpenJDK sources](https://codeload.github.com/adoptium/jdk17u/tar.gz/79597447bd94) | `c7e2045844b32008ca77079586d209f59e15752ed355c713a1ec311c58ed206c` |
| `temurin-build-e6ba7dec3d07.tar.gz` | [Temurin build scripts](https://codeload.github.com/adoptium/temurin-build/tar.gz/e6ba7dec3d07654074559310376a3ae89da5f4ac) | `b1340378b9ed62b32acfacd012dd069ec2b9d940fc39d3c73f32142d64e89713` |

## Structure

| Folder | Purpose |
| --- | --- |
| `desktop` | Desktop app (Rust/Tauri; UI in `desktop/src`, Rust in `desktop/src-tauri`) |
| `src/boot`, `src/bridge` | Agent start and connection to the game |
| `src/core` | API requests, cache, game integration and colour tiers |
| `src/screens` | Tab table and in-game configuration |
| `src/shared` | Settings and the local agent control mailbox |
| `src/launcher`, `packaging` | Former Java desktop app and its Windows starter |
| `forge` | StatsRader as a Forge 1.8.9 mod |
| `assets`, `previews` | Logo, icon and previews |

The package and class names `bedwarstab` and the local data folder `BedwarsTab` are kept for compatibility.
