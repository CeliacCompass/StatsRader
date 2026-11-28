//! "Badlion immer mit StatsRader starten": keeps the StatsRader entry in the user's JAVA_TOOL_OPTIONS, so a
//! Badlion started from its own shortcut loads the agent too. Only the StatsRader entry is added or removed;
//! the value keeps its registry type, and Windows is told about the change.

use std::path::Path;

use winreg::enums::{HKEY_CURRENT_USER, KEY_READ, KEY_WRITE, REG_SZ};
use winreg::{RegKey, RegValue};

use crate::{badlion, win};

const VARIABLE: &str = "JAVA_TOOL_OPTIONS";

fn environment() -> Result<RegKey, String> {
    RegKey::predef(HKEY_CURRENT_USER).open_subkey_with_flags("Environment", KEY_READ | KEY_WRITE)
        .map_err(|e| format!("Windows-Einstellung nicht erreichbar: {e}"))
}

fn read() -> Result<Option<(String, winreg::enums::RegType)>, String> {
    let key = environment()?;
    match key.get_raw_value(VARIABLE) {
        Ok(raw) => {
            let units: Vec<u16> = raw.bytes.chunks_exact(2).map(|c| u16::from_le_bytes([c[0], c[1]])).collect();
            let text = String::from_utf16_lossy(&units).trim_end_matches('\0').to_string();
            Ok(Some((text, raw.vtype)))
        }
        Err(_) => Ok(None),
    }
}

/// An empty value deletes the variable instead of leaving an empty one behind.
fn write(value: &str, vtype: winreg::enums::RegType) -> Result<(), String> {
    let key = environment()?;
    if value.trim().is_empty() {
        key.delete_value(VARIABLE).ok();
    } else {
        let mut bytes: Vec<u8> = value.encode_utf16().chain(std::iter::once(0)).flat_map(|u| u.to_le_bytes()).collect();
        bytes.shrink_to_fit();
        key.set_raw_value(VARIABLE, &RegValue { bytes, vtype }).map_err(|e| format!("Windows-Einstellung konnte nicht geändert werden: {e}"))?;
    }
    win::broadcast_environment_change();
    Ok(())
}

pub fn enabled() -> Result<bool, String> { Ok(badlion::has_autostart(read()?.as_ref().map(|(v, _)| v.as_str()))) }

pub fn set(enabled: bool, root: &Path) -> Result<bool, String> {
    let current = read()?;
    let (value, vtype) = current.map(|(v, t)| (Some(v), t)).unwrap_or((None, REG_SZ));
    let next = if enabled { badlion::autostart_options(root, value.as_deref())? } else { badlion::without_own_entry(value.as_deref()) };
    write(&next, vtype)?;
    self::enabled()
}

/// Points an enabled setting at this app version (e.g. after an update); returns true when it changed.
pub fn refresh(root: &Path) -> Result<bool, String> {
    let Some((value, vtype)) = read()? else { return Ok(false) };
    if !badlion::has_autostart(Some(&value)) { return Ok(false); }
    let updated = badlion::autostart_options(root, Some(&value))?;
    if updated == value { return Ok(false); }
    write(&updated, vtype)?;
    Ok(true)
}
