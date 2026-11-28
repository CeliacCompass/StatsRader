//! The in-game part of StatsRader (Java, runs inside Minecraft's own Java): four small jars embedded in the EXE.
//! They are written once per version to `%LOCALAPPDATA%\BedwarsTab\app\r-<hash>\dist`, the folder the
//! startup agent is pointed at. A running game keeps its folder; a new version gets a new one.

use std::fs;
use std::path::{Path, PathBuf};

use sha2::{Digest, Sha256};

const JARS: [(&str, &[u8]); 4] = [
    ("agent.jar", include_bytes!("../payload/agent.jar")),
    ("bridge.jar", include_bytes!("../payload/bridge.jar")),
    ("core.jar", include_bytes!("../payload/core.jar")),
    ("screens.jar", include_bytes!("../payload/screens.jar")),
];

fn version_id() -> String {
    let mut hash = Sha256::new();
    for (name, bytes) in JARS { hash.update(name.as_bytes()); hash.update((bytes.len() as u64).to_le_bytes()); hash.update(bytes); }
    hash.finalize().iter().take(8).map(|b| format!("{b:02x}")).collect()
}

/// Makes sure this version's jars are on disk and returns its folder. Cheap after the first start:
/// only sizes are compared, and unchanged files are never rewritten (a running game may hold them open).
pub fn ensure(data: &Path) -> Result<PathBuf, String> {
    let root = data.join("app").join(format!("r-{}", version_id()));
    let dist = root.join("dist");
    fs::create_dir_all(&dist).map_err(|e| format!("Programmordner nicht verfügbar: {e}"))?;
    for (name, bytes) in JARS {
        let target = dist.join(name);
        if fs::metadata(&target).map(|m| m.len() == bytes.len() as u64).unwrap_or(false) { continue; }
        let temp = dist.join(format!("{name}.{}.tmp", uuid::Uuid::new_v4()));
        fs::write(&temp, bytes).and_then(|_| fs::rename(&temp, &target))
            .map_err(|e| { fs::remove_file(&temp).ok(); format!("Spiel-Dateien konnten nicht bereitgestellt werden: {e}") })?;
    }
    fs::canonicalize(&root).map_err(|e| e.to_string()).map(strip_verbatim)
}

/// `canonicalize` returns `\\?\C:\...`; Java and JAVA_TOOL_OPTIONS expect the plain form.
fn strip_verbatim(path: PathBuf) -> PathBuf {
    let text = path.to_string_lossy();
    match text.strip_prefix(r"\\?\") { Some(plain) if !plain.starts_with("UNC") => PathBuf::from(plain), _ => path }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn writes_all_jars_once_and_reuses_the_folder() {
        let data = std::env::temp_dir().join(format!("statsrader-payload-{}", uuid::Uuid::new_v4()));
        let root = ensure(&data).unwrap();
        assert!(!root.to_string_lossy().starts_with(r"\\?\"));
        for (name, bytes) in JARS { assert_eq!(fs::read(root.join("dist").join(name)).unwrap(), bytes); }
        let modified = fs::metadata(root.join("dist/core.jar")).unwrap().modified().unwrap();
        assert_eq!(ensure(&data).unwrap(), root);
        assert_eq!(fs::metadata(root.join("dist/core.jar")).unwrap().modified().unwrap(), modified, "unchanged files are not rewritten");
        fs::remove_dir_all(data).ok();
    }
}
