//! Running Badlion games and whether StatsRader can connect to them.

use std::fs;
use std::path::Path;
use std::time::UNIX_EPOCH;

use serde::Serialize;

use crate::{control, win};

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize)]
#[serde(rename_all = "snake_case")]
pub enum Link {
    /// Agent loaded and answering: Inject works.
    Ready,
    /// Just started, or the agent is loaded and Minecraft is still loading.
    Starting,
    /// Started without StatsRader; Badlion's attach lock makes Inject impossible until Minecraft restarts.
    WithoutStatsRader,
}

#[derive(Debug, Clone, Serialize)]
pub struct Game {
    pub pid: u32,
    pub link: Link,
}

/// Badlion's Java processes (same rule as the Java app), oldest PID first.
pub fn list(data: &Path) -> Vec<Game> {
    let mut games: Vec<Game> = win::processes().into_iter()
        .filter(|p| is_badlion_java(&p.path.to_string_lossy()))
        .map(|p| Game { pid: p.pid, link: link_now(data, p.pid) })
        .collect();
    games.sort_by_key(|g| g.pid);
    games
}

pub fn is_badlion_java(path: &str) -> bool {
    let p = path.to_lowercase();
    p.contains("badlion") && (p.ends_with("javaw.exe") || p.ends_with("java.exe"))
}

pub fn link_now(data: &Path, pid: u32) -> Link {
    let log = fs::metadata(data.join(format!("startup-{pid}.log"))).and_then(|m| m.modified()).ok()
        .and_then(|t| t.duration_since(UNIX_EPOCH).ok()).map(|d| d.as_millis() as i64);
    link(control::available(data, pid), win::process_start_millis(pid), log, control::now_millis())
}

/// The startup agent writes startup-<pid>.log as soon as Java starts. Without it (and once the game is older
/// than 20 s) the game runs without StatsRader. The log must be newer than the process, so a reused PID never counts.
pub fn link(available: bool, started: Option<i64>, startup_log: Option<i64>, now: i64) -> Link {
    if available { return Link::Ready; }
    let Some(started) = started else { return Link::Starting };
    if now - started < 20_000 { return Link::Starting; }
    if startup_log.map_or(false, |log| log > started - 5_000) { return Link::Starting; }
    Link::WithoutStatsRader
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn link_states_like_the_java_app() {
        let now = 1_000_000_000;
        assert_eq!(link(true, Some(now - 60_000), None, now), Link::Ready);
        assert_eq!(link(false, Some(now - 3_000), None, now), Link::Starting);
        assert_eq!(link(false, Some(now - 60_000), None, now), Link::WithoutStatsRader);
        assert_eq!(link(false, Some(now - 60_000), Some(now - 59_000), now), Link::Starting);
        assert_eq!(link(false, Some(now - 60_000), Some(now - 3_600_000), now), Link::WithoutStatsRader, "old log of a reused PID");
        assert_eq!(link(false, None, None, now), Link::Starting);
    }

    #[test]
    fn badlion_java_detection() {
        assert!(is_badlion_java(r"C:\Users\x\AppData\Roaming\Badlion Client\Data\jdk-17.0.13-jre\bin\javaw.exe"));
        assert!(!is_badlion_java(r"C:\Program Files\Java\bin\javaw.exe"));
        assert!(!is_badlion_java(r"C:\Users\x\AppData\Local\Programs\Badlion Client\Badlion Client.exe"));
    }
}
