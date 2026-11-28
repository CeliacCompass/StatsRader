//! Automatic updates through Tauri's updater: the app asks GitHub for `latest.json`, and an update is only
//! installed if its signature matches the public key built into the app (private key never leaves the
//! developer's PC). Installing runs the per-user setup in passive mode and restarts StatsRader.

use std::sync::Mutex;

use serde::Serialize;
use tauri::{AppHandle, Runtime, State};
use tauri_plugin_updater::{Update, UpdaterExt};

/// Found update, kept until the user clicks "Jetzt installieren".
#[derive(Default)]
pub struct Pending(pub Mutex<Option<Update>>);

#[derive(Serialize)]
pub struct Available {
    pub version: String,
    pub current: String,
    pub notes: Option<String>,
}

/// Tests can point the app at another `latest.json` (e.g. a local server); signatures are still verified.
const ENDPOINT_OVERRIDE: &str = "STATSRADER_UPDATE_ENDPOINT";

pub async fn check<R: Runtime>(app: &AppHandle<R>, pending: &State<'_, Pending>) -> Result<Option<Available>, String> {
    let mut builder = app.updater_builder();
    if let Ok(endpoint) = std::env::var(ENDPOINT_OVERRIDE) {
        let url = endpoint.parse().map_err(|_| "Ungültige Update-Adresse".to_string())?;
        builder = builder.endpoints(vec![url]).map_err(|e| e.to_string())?;
    }
    let updater = builder.build().map_err(|e| e.to_string())?;
    let found = updater.check().await.map_err(|e| format!("Update-Prüfung nicht möglich: {e}"))?;
    let available = found.as_ref().map(|u| Available { version: u.version.clone(), current: u.current_version.clone(), notes: u.body.clone() });
    *pending.0.lock().map_err(|_| "Update-Status gesperrt")? = found;
    Ok(available)
}

#[cfg(test)]
mod tests {
    use base64::Engine;

    fn decode(text: &str) -> String {
        String::from_utf8(base64::engine::general_purpose::STANDARD.decode(text.trim()).unwrap()).unwrap()
    }

    /// The published installer must be signed by the key whose public half is built into the app;
    /// otherwise every installed copy would reject all future updates. Run before a release.
    #[test]
    #[ignore]
    fn published_installer_matches_the_built_in_public_key() {
        let root = std::path::Path::new(env!("CARGO_MANIFEST_DIR")).join("../..");
        let config: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(root.join("desktop/src-tauri/tauri.conf.json")).unwrap()).unwrap();
        let version = config["version"].as_str().unwrap();
        let public_key = minisign_verify::PublicKey::decode(&decode(config["plugins"]["updater"]["pubkey"].as_str().unwrap())).unwrap();
        let manifest: serde_json::Value = serde_json::from_str(&std::fs::read_to_string(root.join("publish/latest.json")).unwrap()).unwrap();
        assert_eq!(manifest["version"].as_str(), Some(version));
        let signature = minisign_verify::Signature::decode(&decode(manifest["platforms"]["windows-x86_64"]["signature"].as_str().unwrap())).unwrap();
        let setup = std::fs::read(root.join(format!("publish/StatsRader_{version}_x64-setup.exe"))).unwrap();
        public_key.verify(&setup, &signature, false).expect("signature must match the built-in public key");
        // A single changed byte must be rejected.
        let mut tampered = setup.clone();
        let middle = tampered.len() / 2;
        tampered[middle] ^= 0x01;
        assert!(public_key.verify(&tampered, &signature, false).is_err(), "tampered installer must be rejected");
    }
}

/// Downloads, verifies the signature and starts the installer; on Windows the app then closes and the
/// installer reopens it.
pub async fn install(pending: &State<'_, Pending>) -> Result<(), String> {
    let update = pending.0.lock().map_err(|_| "Update-Status gesperrt")?.take().ok_or("Kein Update gefunden. Bitte erneut prüfen.")?;
    update.download_and_install(|_, _| {}, || {}).await.map_err(|e| format!("Update fehlgeschlagen: {e}"))
}
