//! Starting Badlion with the StatsRader startup agent. Badlion launches Minecraft with
//! -XX:+DisableAttachMechanism, so the agent is handed to Java at startup through JAVA_TOOL_OPTIONS.
//! The client itself is never modified.

use std::path::{Path, PathBuf};
use std::process::{Command, Stdio};
use std::sync::OnceLock;

use regex::Regex;

use crate::{settings, win};

pub const AUTOSTART_FLAG: &str = "\"-Dbedwarstab.autostart=true\"";

/// Exactly the entry StatsRader writes (also the Java app's); other tools' JAVA_TOOL_OPTIONS content is kept.
fn own_entry() -> &'static Regex {
    static PATTERN: OnceLock<Regex> = OnceLock::new();
    PATTERN.get_or_init(|| Regex::new(r#"\s*"-Dbedwarstab\.manualActivation=true"( "-Dbedwarstab\.autostart=true")? "-javaagent:[^"]*""#).unwrap())
}

pub fn without_own_entry(value: Option<&str>) -> String {
    value.map(|v| own_entry().replace_all(v, "").trim().to_string()).unwrap_or_default()
}
pub fn has_autostart(value: Option<&str>) -> bool { value.map_or(false, |v| v.contains(AUTOSTART_FLAG)) }

fn join(previous: String, entry: String) -> String { if previous.is_empty() { entry } else { format!("{previous} {entry}") } }

pub fn entry(root: &Path, autostart: bool) -> Result<String, String> {
    for jar in ["agent.jar", "bridge.jar", "core.jar", "screens.jar"] {
        if !root.join("dist").join(jar).is_file() { return Err(format!("Unvollständiges Programmpaket: {jar}")); }
    }
    let path = root.to_string_lossy();
    if path.contains(['"', '\n', '\r', '|']) { return Err("Nicht unterstützter Programmpfad".into()); }
    let agent = root.join("dist").join("agent.jar");
    Ok(format!("\"-Dbedwarstab.manualActivation=true\"{} \"-javaagent:{}={}\"",
        if autostart { format!(" {AUTOSTART_FLAG}") } else { String::new() }, agent.display(), path))
}

/// For a Badlion started by this app: replaces an older StatsRader entry, so the agent never loads twice.
pub fn startup_options(root: &Path, previous: Option<&str>) -> Result<String, String> {
    Ok(join(without_own_entry(previous), entry(root, false)?))
}
/// For the account-wide setting; the agent then ignores every Java program except Minecraft 1.8.9.
pub fn autostart_options(root: &Path, previous: Option<&str>) -> Result<String, String> {
    Ok(join(without_own_entry(previous), entry(root, true)?))
}

pub fn valid_executable(path: &Path) -> bool {
    path.file_name().map_or(false, |n| n.to_string_lossy().eq_ignore_ascii_case("Badlion Client.exe")) && path.is_file()
}

/// Saved choice first, then the usual install locations.
pub fn find(data: &Path) -> Option<PathBuf> {
    if let Ok(p) = settings::read(data) {
        if let Some(saved) = p.get("badlionLauncher").filter(|s| !s.trim().is_empty()) {
            let saved = PathBuf::from(saved);
            if valid_executable(&saved) { return Some(saved); }
        }
    }
    let candidates = [
        std::env::var("LOCALAPPDATA").ok().map(|b| Path::new(&b).join("Programs/Badlion Client/Badlion Client.exe")),
        std::env::var("ProgramFiles").ok().map(|b| Path::new(&b).join("Badlion Client/Badlion Client.exe")),
        std::env::var("ProgramFiles(x86)").ok().map(|b| Path::new(&b).join("Badlion Client/Badlion Client.exe")),
    ];
    candidates.into_iter().flatten().find(|p| valid_executable(p))
}

pub fn is_client_process(path: &str) -> bool {
    let p = path.replace('\\', "/").to_lowercase();
    p.ends_with("/badlion client.exe") || (p.contains("/badlion client/") && (p.ends_with("/java.exe") || p.ends_with("/javaw.exe")))
}

pub fn start(executable: &Path, root: &Path) -> Result<(), String> {
    if !valid_executable(executable) { return Err("Bitte die Datei Badlion Client.exe auswählen.".into()); }
    if win::processes().iter().any(|p| is_client_process(&p.path.to_string_lossy())) {
        return Err("Minecraft und Badlion zuerst vollständig schließen, auch das Badlion-Symbol im Infobereich. Es wird kein laufendes Spiel geschlossen.".into());
    }
    let options = startup_options(root, std::env::var("JAVA_TOOL_OPTIONS").ok().as_deref())?;
    // Badlion can log login data: its console output is never captured or stored.
    Command::new(executable)
        .current_dir(executable.parent().unwrap_or(Path::new(".")))
        .env("JAVA_TOOL_OPTIONS", options)
        .stdin(Stdio::null()).stdout(Stdio::null()).stderr(Stdio::null())
        .spawn()
        .map(|_| ())
        .map_err(|e| format!("Badlion konnte nicht gestartet werden: {e}"))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn release() -> PathBuf {
        let root = std::env::temp_dir().join(format!("statsrader-release ü {}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(root.join("dist")).unwrap();
        for jar in ["agent.jar", "bridge.jar", "core.jar", "screens.jar"] { std::fs::write(root.join("dist").join(jar), b"x").unwrap(); }
        root
    }

    #[test]
    fn same_entry_rules_as_the_java_app() {
        let root = release();
        let other = r#"-Duser.option=yes "-javaagent:C:\Other Tool\agent.jar""#;
        let autostart = autostart_options(&root, Some(other)).unwrap();
        assert!(autostart.starts_with(&format!("{other} ")) && has_autostart(Some(&autostart)));
        assert_eq!(autostart_options(&root, Some(&autostart)).unwrap(), autostart, "never duplicated");
        assert_eq!(without_own_entry(Some(&autostart)), other, "foreign content kept");
        assert!(without_own_entry(Some(&autostart_options(&root, None).unwrap())).is_empty());
        let via_button = startup_options(&root, Some(&autostart)).unwrap();
        assert!(!has_autostart(Some(&via_button)));
        assert_eq!(via_button.matches("bedwarstab.manualActivation").count(), 1, "agent loaded exactly once");
        assert!(via_button.ends_with(&format!("={}\"", root.display())));
        std::fs::remove_dir_all(root).ok();
    }

    #[test]
    fn java_written_entry_is_recognised() {
        // Entry as written by the Java app (BadlionStartup) into the user variable.
        let java = r#""-Dbedwarstab.manualActivation=true" "-Dbedwarstab.autostart=true" "-javaagent:C:\Users\x\AppData\Local\BedwarsTab\app\v-1\dist\agent.jar=C:\Users\x\AppData\Local\BedwarsTab\app\v-1""#;
        assert!(has_autostart(Some(java)));
        assert_eq!(without_own_entry(Some(java)), "");
    }

    #[test]
    fn incomplete_package_and_client_detection() {
        let empty = std::env::temp_dir().join(format!("statsrader-empty-{}", uuid::Uuid::new_v4()));
        std::fs::create_dir_all(&empty).unwrap();
        assert!(entry(&empty, false).is_err());
        std::fs::remove_dir_all(empty).ok();
        assert!(is_client_process(r"C:\Custom\Badlion Client.exe"));
        assert!(is_client_process(r"C:\Data\Badlion Client\jdk-17\bin\javaw.exe"));
        assert!(!is_client_process(r"C:\OtherApp\javaw.exe"));
    }
}
