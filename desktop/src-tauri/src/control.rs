//! Inject / deactivate through the agent's file mailbox in `%LOCALAPPDATA%\BedwarsTab\control-<pid>`.
//! Port of Java's `RuntimeControl` client side; the agent inside Minecraft serves `request.properties`
//! and answers in `response.properties`. No sockets, no keys.

use std::fs;
use std::path::Path;
use std::time::{Duration, Instant, SystemTime, UNIX_EPOCH};

use crate::properties::Properties;
use crate::settings::{timestamp, write_atomic};
use crate::win::{self, FileLock};

pub fn now_millis() -> i64 {
    SystemTime::now().duration_since(UNIX_EPOCH).map(|d| d.as_millis() as i64).unwrap_or(0)
}

fn read(path: &Path) -> Option<Properties> {
    let meta = fs::metadata(path).ok()?;
    if meta.len() > 8192 { return None; }
    Properties::parse(&fs::read_to_string(path).ok()?).ok()
}

fn live(agent: &Properties, pid: u32, started: Option<i64>, now: i64) -> bool {
    let heartbeat: i64 = agent.get_or("heartbeat", "0").parse().unwrap_or(0);
    let age = now - heartbeat;
    agent.get("protocol") == Some("1")
        && agent.get("pid") == Some(pid.to_string().as_str())
        && started.map(|s| agent.get("started") == Some(s.to_string().as_str())).unwrap_or(false)
        && (-1000..15000).contains(&age)
}

/// True when a StatsRader agent is loaded in this game and answering.
pub fn available(data: &Path, pid: u32) -> bool {
    read(&data.join(format!("control-{pid}")).join("agent.properties"))
        .map(|agent| live(&agent, pid, win::process_start_millis(pid), now_millis()))
        .unwrap_or(false)
}

fn same_path(a: &Path, b: &Path) -> bool {
    match (fs::canonicalize(a), fs::canonicalize(b)) {
        (Ok(a), Ok(b)) => a.to_string_lossy().eq_ignore_ascii_case(&b.to_string_lossy()),
        _ => false,
    }
}

/// Removes mailboxes of games that have ended (or whose PID now belongs to another process).
/// Returns how many were removed. Live games are never touched.
pub fn cleanup(data: &Path) -> usize {
    cleanup_with(data, &|pid| win::process_start_millis(pid))
}

fn cleanup_with(data: &Path, started: &dyn Fn(u32) -> Option<i64>) -> usize {
    let Ok(entries) = fs::read_dir(data) else { return 0 };
    let mut removed = 0;
    for entry in entries.flatten() {
        let name = entry.file_name().to_string_lossy().to_string();
        let Some(pid) = name.strip_prefix("control-").and_then(|p| p.parse::<u32>().ok()) else { continue };
        if !entry.path().is_dir() { continue; }
        let recorded = read(&entry.path().join("agent.properties")).and_then(|a| a.get("started").and_then(|s| s.parse::<i64>().ok()));
        let ended = match (started(pid), recorded) {
            (None, _) => true,                      // no such process any more
            (Some(now), Some(then)) => now != then, // PID reused by another program
            (Some(_), None) => false,               // agent still starting: keep
        };
        if ended && fs::remove_dir_all(entry.path()).is_ok() { removed += 1; }
    }
    removed
}

/// Sends "attach" or "detach". `Ok(None)` means no live agent is in this game.
pub fn request(data: &Path, release: &Path, pid: u32, action: &str) -> Result<Option<String>, String> {
    request_with(data, release, pid, action, Duration::from_secs(20), &|| win::process_start_millis(pid))
}

fn request_with(data: &Path, release: &Path, pid: u32, action: &str, timeout: Duration,
                started: &dyn Fn() -> Option<i64>) -> Result<Option<String>, String> {
    if action != "attach" && action != "detach" { return Err("Ungültige Aktion".into()); }
    let dir = data.join(format!("control-{pid}"));
    let Some(agent) = read(&dir.join("agent.properties")) else { return Ok(None) };
    let game_started = started();
    if !live(&agent, pid, game_started, now_millis()) { return Ok(None); }
    if !same_path(release, Path::new(agent.get_or("release", ""))) {
        return Err("Andere Programmversion im Spiel geladen. Minecraft einmal neu starten, dann Inject.".into());
    }
    let lock_file = fs::OpenOptions::new().create(true).write(true).open(dir.join("request.lock")).map_err(|e| e.to_string())?;
    let Some(_lock) = FileLock::try_lock(lock_file) else { return Err("Ein anderer App-Auftrag läuft bereits.".into()) };

    let id = uuid::Uuid::new_v4().to_string();
    let mut request = Properties::new();
    request.set("id", &id);
    request.set("action", action);
    request.set("session", agent.get_or("session", ""));
    request.set("expires", &(now_millis() + 20_000).to_string());
    let request_path = dir.join("request.properties");
    write_atomic(&request_path, &request.to_text("Bedwars Tab control - no keys", &timestamp()))?;

    let deadline = Instant::now() + timeout;
    let result = loop {
        if started() != game_started { break Err("Spiel wurde beendet.".to_string()); }
        if let Some(response) = read(&dir.join("response.properties")) {
            if response.get("id") == Some(id.as_str()) {
                break if response.get("ok") == Some("true") { Ok(Some(response.get_or("message", "").to_string())) }
                      else { Err(response.get_or("message", "Aktion fehlgeschlagen. Siehe agent.log.").to_string()) };
            }
        }
        if Instant::now() >= deadline { break Err("Keine Bestätigung nach 20 Sekunden. Status unklar; Spiel und agent.log prüfen.".into()); }
        std::thread::sleep(Duration::from_millis(100));
    };
    fs::remove_file(&request_path).ok();
    result
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::path::PathBuf;

    fn temp_dir(name: &str) -> PathBuf {
        let dir = std::env::temp_dir().join(format!("statsrader-{name}-{}", uuid::Uuid::new_v4()));
        fs::create_dir_all(&dir).unwrap();
        dir
    }

    /// Writes an agent descriptor exactly as Java's RuntimeControl publishes it.
    fn publish_agent(data: &Path, pid: u32, started: i64, release: &Path) -> PathBuf {
        let dir = data.join(format!("control-{pid}"));
        fs::create_dir_all(&dir).unwrap();
        let mut p = Properties::new();
        p.set("protocol", "1"); p.set("pid", &pid.to_string()); p.set("started", &started.to_string());
        p.set("session", "11111111-2222-3333-4444-555555555555");
        p.set("release", &fs::canonicalize(release).unwrap().to_string_lossy());
        p.set("heartbeat", &now_millis().to_string());
        fs::write(dir.join("agent.properties"), p.to_text("Bedwars Tab control - no keys", "now")).unwrap();
        dir
    }

    /// Plays the agent's part: answers the next request like Java's RuntimeControl.poll().
    fn answer(dir: PathBuf, ok: bool, message: &'static str) -> std::thread::JoinHandle<Properties> {
        std::thread::spawn(move || {
            let request_path = dir.join("request.properties");
            for _ in 0..200 {
                if let Some(request) = read(&request_path) {
                    let mut response = Properties::new();
                    response.set("id", request.get_or("id", ""));
                    response.set("ok", if ok { "true" } else { "false" });
                    response.set("message", message);
                    write_atomic(&dir.join("response.properties"), &response.to_text("x", "y")).unwrap();
                    return request;
                }
                std::thread::sleep(Duration::from_millis(20));
            }
            panic!("no request arrived");
        })
    }

    #[test]
    fn inject_round_trip_matches_java_protocol() {
        let (data, release) = (temp_dir("data"), temp_dir("release"));
        let started = 1_700_000_000_123;
        let dir = publish_agent(&data, 4242, started, &release);
        let agent = answer(dir.clone(), true, "Erweiterung im laufenden Spiel aktiviert. Tab öffnen.");
        let result = request_with(&data, &release, 4242, "attach", Duration::from_secs(5), &|| Some(started)).unwrap();
        assert_eq!(result.as_deref(), Some("Erweiterung im laufenden Spiel aktiviert. Tab öffnen."));
        let sent = agent.join().unwrap();
        assert_eq!(sent.get("action"), Some("attach"));
        assert_eq!(sent.get("session"), Some("11111111-2222-3333-4444-555555555555"));
        assert!(sent.get("id").unwrap().len() == 36);
        assert!(!dir.join("request.properties").exists(), "request is cleaned up");
        fs::remove_dir_all(data).ok(); fs::remove_dir_all(release).ok();
    }

    #[test]
    fn agent_errors_and_missing_agents() {
        let (data, release, other) = (temp_dir("data"), temp_dir("release"), temp_dir("other"));
        let started = 1_700_000_000_999;
        assert_eq!(request_with(&data, &release, 7, "attach", Duration::from_secs(1), &|| Some(started)).unwrap(), None);
        let dir = publish_agent(&data, 7, started, &release);
        let agent = answer(dir, false, "Aktion fehlgeschlagen: X. Siehe agent.log.");
        let error = request_with(&data, &release, 7, "detach", Duration::from_secs(5), &|| Some(started)).unwrap_err();
        assert!(error.contains("Aktion fehlgeschlagen"));
        agent.join().unwrap();
        // A game started with another StatsRader version is reported, not silently mixed.
        let mismatch = request_with(&data, &other, 7, "attach", Duration::from_secs(1), &|| Some(started)).unwrap_err();
        assert!(mismatch.contains("Andere Programmversion"));
        // A restarted game (different start time) has no live agent.
        assert_eq!(request_with(&data, &release, 7, "attach", Duration::from_secs(1), &|| Some(started + 1)).unwrap(), None);
        assert!(request_with(&data, &release, 7, "delete", Duration::from_secs(1), &|| Some(started)).is_err());
        fs::remove_dir_all(data).ok(); fs::remove_dir_all(release).ok(); fs::remove_dir_all(other).ok();
    }

    /// Cross-check against the real Java RuntimeControl (run by tools: STATSRADER_JAVA_AGENT_* variables).
    #[test]
    #[ignore]
    fn against_real_java_agent() {
        let data = PathBuf::from(std::env::var("STATSRADER_JAVA_DATA").unwrap());
        let release = PathBuf::from(std::env::var("STATSRADER_JAVA_RELEASE").unwrap());
        let pid: u32 = std::env::var("STATSRADER_JAVA_PID").unwrap().parse().unwrap();
        assert!(available(&data, pid), "Rust must see the Java agent as live (start time and heartbeat match)");
        let answer = request(&data, &release, pid, "attach").unwrap();
        println!("JAVA ANSWER: {answer:?}");
        assert_eq!(answer.as_deref(), Some("java handled attach"));
    }

    #[test]
    fn cleanup_removes_only_ended_games() {
        let (data, release) = (temp_dir("cleanup"), temp_dir("release"));
        let dead = publish_agent(&data, 111, 1_000, &release);
        let reused = publish_agent(&data, 222, 2_000, &release);
        let live = publish_agent(&data, 333, 3_000, &release);
        let starting = data.join("control-444"); fs::create_dir_all(&starting).unwrap();
        fs::write(data.join("control-555"), "not a folder").unwrap();
        let removed = cleanup_with(&data, &|pid| match pid { 222 => Some(2_001), 333 => Some(3_000), 444 => Some(4_000), _ => None });
        assert_eq!(removed, 2);
        assert!(!dead.exists() && !reused.exists());
        assert!(live.exists() && starting.exists() && data.join("control-555").exists());
        fs::remove_dir_all(data).ok(); fs::remove_dir_all(release).ok();
    }

    #[test]
    fn stale_heartbeat_is_not_live() {
        let mut agent = Properties::new();
        agent.set("protocol", "1"); agent.set("pid", "9"); agent.set("started", "100");
        agent.set("heartbeat", &(now_millis() - 16_000).to_string());
        assert!(!live(&agent, 9, Some(100), now_millis()));
        agent.set("heartbeat", &now_millis().to_string());
        assert!(live(&agent, 9, Some(100), now_millis()));
        assert!(!live(&agent, 9, None, now_millis()));
    }
}
