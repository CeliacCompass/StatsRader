//! `settings.properties` in `%LOCALAPPDATA%\BedwarsTab`, shared with the in-game Java code.
//! Every change is a locked read–modify–write (same `settings.lock` as Java), so keys, display categories
//! and anything else written by the game are never lost.

use std::fs;
use std::path::{Path, PathBuf};
use std::time::{Duration, Instant};

use serde::{Deserialize, Serialize};

use crate::hosts;
use crate::properties::Properties;
use crate::win::FileLock;

pub const MODE_IDS: [&str; 6] = ["overall", "eight_one", "eight_two", "four_three", "four_four", "two_four"];
const COMMENT: &str = "Bedwars Tab - private settings";

pub fn data_dir() -> Result<PathBuf, String> {
    let local = std::env::var("LOCALAPPDATA").map_err(|_| "Windows LOCALAPPDATA fehlt".to_string())?;
    if local.trim().is_empty() { return Err("Windows LOCALAPPDATA fehlt".into()); }
    Ok(Path::new(&local).join("BedwarsTab"))
}

pub fn read(dir: &Path) -> Result<Properties, String> {
    let file = dir.join("settings.properties");
    if !file.is_file() { return Ok(Properties::new()); }
    let text = fs::read_to_string(&file).map_err(|_| "Lokale Einstellungen konnten nicht gelesen werden.".to_string())?;
    Properties::parse(&text).map_err(|_| "Ungültige Einstellungsdatei; Original wurde nicht verändert".to_string())
}

/// Locked read–modify–write; waits up to 3 seconds for the game or another window to finish saving.
pub fn update(dir: &Path, change: impl FnOnce(&mut Properties) -> Result<(), String>) -> Result<(), String> {
    fs::create_dir_all(dir).map_err(|e| format!("Einstellungsordner nicht verfügbar: {e}"))?;
    let deadline = Instant::now() + Duration::from_secs(3);
    let _lock = loop {
        let file = fs::OpenOptions::new().create(true).write(true).open(dir.join("settings.lock"))
            .map_err(|e| format!("Einstellungen gesperrt: {e}"))?;
        if let Some(lock) = FileLock::try_lock(file) { break lock; }
        if Instant::now() >= deadline { return Err("Einstellungen werden gerade in einem anderen Fenster gespeichert".into()); }
        std::thread::sleep(Duration::from_millis(10));
    };
    let mut current = read(dir)?;
    change(&mut current)?;
    write_atomic(&dir.join("settings.properties"), &current.to_text(COMMENT, &timestamp()))
}

/// Writes next to the target, then replaces it in one step, so readers never see half a file.
pub fn write_atomic(target: &Path, text: &str) -> Result<(), String> {
    let dir = target.parent().ok_or("Ungültiger Dateipfad")?;
    let temp = dir.join(format!("{}-{}.tmp", target.file_stem().and_then(|s| s.to_str()).unwrap_or("file"), uuid::Uuid::new_v4()));
    let result = fs::write(&temp, text.as_bytes()).and_then(|_| fs::rename(&temp, target));
    if result.is_err() { fs::remove_file(&temp).ok(); }
    result.map_err(|e| format!("Datei konnte nicht gespeichert werden: {e}"))
}

pub fn timestamp() -> String {
    let secs = std::time::SystemTime::now().duration_since(std::time::UNIX_EPOCH).map(|d| d.as_secs()).unwrap_or(0);
    format!("written by StatsRader at {secs}")
}

/// What the app window shows and edits.
#[derive(Debug, Clone, Default, Serialize, Deserialize, PartialEq)]
pub struct AppSettings {
    pub hypixel: String,
    pub urchin: String,
    pub mode: String,
    pub aliases: String,
}

pub fn load(dir: &Path) -> Result<AppSettings, String> {
    let p = read(dir)?;
    let mode = p.get("mode").filter(|m| MODE_IDS.contains(m)).unwrap_or("overall").to_string();
    Ok(AppSettings {
        hypixel: p.get_or("hypixelKey", "").to_string(),
        urchin: p.get_or("urchinKey", "").to_string(),
        mode,
        aliases: p.get_or("hypixelAliases", "").to_string(),
    })
}

/// Same fields as the Java app's "Keys speichern"; also drops the retired `seraphKey`.
pub fn save(dir: &Path, settings: &AppSettings) -> Result<(), String> {
    if !MODE_IDS.contains(&settings.mode.as_str()) { return Err("Unbekannter Bedwars-Modus".into()); }
    let aliases = hosts::setting(&settings.aliases)?;
    let (hypixel, urchin) = (settings.hypixel.trim().to_string(), settings.urchin.trim().to_string());
    update(dir, |p| {
        p.set("hypixelKey", &hypixel);
        p.set("urchinKey", &urchin);
        p.remove("seraphKey");
        p.set("mode", &settings.mode);
        p.set("hypixelAliases", &aliases);
        Ok(())
    })
}

pub fn set(dir: &Path, key: &str, value: &str) -> Result<(), String> {
    update(dir, |p| { p.set(key, value); Ok(()) })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn temp_dir() -> PathBuf {
        let dir = std::env::temp_dir().join(format!("statsrader-settings-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    #[test]
    fn save_keeps_settings_written_by_the_game() {
        let dir = temp_dir();
        fs::write(dir.join("settings.properties"), "#x\nshowWins=false\nbackgroundOpacity=40\nseraphKey=old\nmode=eight_two\n").unwrap();
        let mut s = load(&dir).unwrap();
        assert_eq!(s.mode, "eight_two");
        s.hypixel = "  key-1  ".into();
        s.aliases = "Free.StopTheLag.lol".into();
        save(&dir, &s).unwrap();
        let p = read(&dir).unwrap();
        assert_eq!(p.get("showWins"), Some("false"));
        assert_eq!(p.get("backgroundOpacity"), Some("40"));
        assert_eq!(p.get("hypixelKey"), Some("key-1"));
        assert_eq!(p.get("hypixelAliases"), Some("free.stopthelag.lol"));
        assert_eq!(p.get("seraphKey"), None);
        fs::remove_dir_all(dir).ok();
    }

    #[test]
    fn invalid_alias_or_mode_leaves_file_untouched() {
        let dir = temp_dir();
        fs::write(dir.join("settings.properties"), "hypixelKey=keep\n").unwrap();
        let bad = AppSettings { hypixel: "new".into(), urchin: String::new(), mode: "overall".into(), aliases: "https://evil".into() };
        assert!(save(&dir, &bad).is_err());
        let bad_mode = AppSettings { mode: "solo".into(), ..AppSettings::default() };
        assert!(save(&dir, &bad_mode).is_err());
        assert_eq!(read(&dir).unwrap().get("hypixelKey"), Some("keep"));
        fs::remove_dir_all(dir).ok();
    }

    #[test]
    fn missing_file_gives_defaults() {
        let dir = temp_dir();
        let s = load(&dir).unwrap();
        assert_eq!(s.mode, "overall");
        assert!(s.hypixel.is_empty());
        fs::remove_dir_all(dir).ok();
    }
}
