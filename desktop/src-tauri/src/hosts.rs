//! Additional Hypixel addresses (e.g. a proxy). Same validation as Java's `ServerHosts`:
//! a plain host name with an optional port, never a protocol, path or wildcard.

use std::collections::BTreeSet;

pub fn normalize(value: &str) -> Result<String, String> {
    let mut host = value.trim().to_lowercase();
    if let Some(colon) = host.find(':') {
        let port = &host[colon + 1..];
        let valid = !port.is_empty() && port.len() <= 5 && port.bytes().all(|b| b.is_ascii_digit())
            && port.parse::<u32>().map(|p| (1..=65535).contains(&p)).unwrap_or(false);
        if !valid { return Err("Ungültiger Serverport".into()); }
        host.truncate(colon);
    }
    if host.ends_with('.') { host.pop(); }
    let bytes = host.as_bytes();
    let shape_ok = !bytes.is_empty()
        && bytes.iter().all(|b| b.is_ascii_lowercase() || b.is_ascii_digit() || *b == b'.' || *b == b'-')
        && bytes[0].is_ascii_alphanumeric()
        && bytes[bytes.len() - 1].is_ascii_alphanumeric();
    if host.len() > 253 || !shape_ok { return Err("Nur Serveradressen ohne Protokoll, Pfad oder Platzhalter eintragen".into()); }
    for label in host.split('.') {
        if label.is_empty() || label.len() > 63 || label.starts_with('-') || label.ends_with('-') {
            return Err("Ungültiger Servername".into());
        }
    }
    Ok(host)
}

/// Comma separated list, sorted and de-duplicated; returns the value stored as `hypixelAliases`.
pub fn setting(value: &str) -> Result<String, String> {
    let mut hosts = BTreeSet::new();
    if !value.trim().is_empty() {
        // Like Java's String.split(","): trailing empty parts are dropped, inner ones are errors.
        let mut parts: Vec<&str> = value.split(',').collect();
        while parts.len() > 1 && parts.last().map_or(false, |p| p.is_empty()) { parts.pop(); }
        for part in parts { hosts.insert(normalize(part)?); }
    }
    Ok(hosts.into_iter().collect::<Vec<_>>().join(","))
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn accepts_hosts_and_ports_like_java() {
        assert_eq!(normalize(" Free.StopTheLag.lol:25565 ").unwrap(), "free.stopthelag.lol");
        assert_eq!(normalize("mc.hypixel.net.").unwrap(), "mc.hypixel.net");
        assert_eq!(setting("b.example.com, a.example.com,b.example.com,").unwrap(), "a.example.com,b.example.com");
        assert_eq!(setting("  ").unwrap(), "");
    }

    #[test]
    fn rejects_protocols_paths_wildcards_and_bad_ports() {
        for bad in ["https://hypixel.net", "hypixel.net/path", "*.hypixel.net", "-bad.net", "a..b", "host:0", "host:70000", "host:x"] {
            assert!(normalize(bad).is_err(), "{bad} must be rejected");
        }
        assert!(setting("a.net,,b.net").is_err());
    }
}
