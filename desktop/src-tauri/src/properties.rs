//! Java `.properties` files, byte-for-byte compatible with `java.util.Properties` read and written through a
//! UTF-8 `Reader`/`Writer` (which is how the Java side of StatsRader stores `settings.properties` and the
//! control files). Entry order is kept, so unrelated settings survive a save unchanged.

#[derive(Debug, Clone, Default, PartialEq)]
pub struct Properties {
    entries: Vec<(String, String)>,
}

impl Properties {
    pub fn new() -> Self { Self::default() }

    pub fn get(&self, key: &str) -> Option<&str> {
        self.entries.iter().find(|(k, _)| k == key).map(|(_, v)| v.as_str())
    }
    pub fn get_or<'a>(&'a self, key: &str, fallback: &'a str) -> &'a str { self.get(key).unwrap_or(fallback) }

    pub fn set(&mut self, key: &str, value: &str) {
        match self.entries.iter_mut().find(|(k, _)| k == key) {
            Some(entry) => entry.1 = value.to_string(),
            None => self.entries.push((key.to_string(), value.to_string())),
        }
    }
    pub fn remove(&mut self, key: &str) { self.entries.retain(|(k, _)| k != key); }

    /// Same rules as `Properties.load(Reader)`: comments, continuation lines, `=`/`:`/whitespace separators
    /// and the escapes `\t \n \r \f \uXXXX`; a later duplicate key wins.
    pub fn parse(text: &str) -> Result<Self, String> {
        let mut properties = Properties::new();
        for line in logical_lines(text) {
            let chars: Vec<char> = line.chars().collect();
            let (mut key_end, mut value_start, mut has_separator) = (chars.len(), chars.len(), false);
            let mut i = 0;
            while i < chars.len() {
                let c = chars[i];
                if c == '\\' { i += 2; continue; }
                if c == '=' || c == ':' { key_end = i; value_start = i + 1; has_separator = true; break; }
                if c == ' ' || c == '\t' || c == '\u{c}' { key_end = i; value_start = i + 1; break; }
                i += 1;
            }
            let mut v = value_start.min(chars.len());
            while v < chars.len() {
                let c = chars[v];
                if c == ' ' || c == '\t' || c == '\u{c}' { v += 1; continue; }
                if !has_separator && (c == '=' || c == ':') { has_separator = true; v += 1; continue; }
                break;
            }
            let key = unescape(&chars[..key_end.min(chars.len())])?;
            let value = unescape(&chars[v.min(chars.len())..])?;
            properties.set(&key, &value);
        }
        Ok(properties)
    }

    /// Same output as `Properties.store(Writer, comment)`: one comment line, a timestamp comment, then entries.
    pub fn to_text(&self, comment: &str, timestamp: &str) -> String {
        let mut out = format!("#{comment}\n#{timestamp}\n");
        for (key, value) in &self.entries {
            out.push_str(&escape(key, true));
            out.push('=');
            out.push_str(&escape(value, false));
            out.push('\n');
        }
        out
    }
}

/// Natural lines joined by trailing odd backslashes; leading whitespace, blank lines and comments dropped.
fn logical_lines(text: &str) -> Vec<String> {
    let normalized = text.replace("\r\n", "\n").replace('\r', "\n");
    let mut lines = Vec::new();
    let mut current: Option<String> = None;
    for raw in normalized.split('\n') {
        let trimmed = raw.trim_start_matches([' ', '\t', '\u{c}']);
        match current.take() {
            Some(mut joined) => {
                joined.push_str(trimmed);
                if ends_with_odd_backslashes(&joined) { joined.pop(); current = Some(joined); } else { lines.push(joined); }
            }
            None => {
                if trimmed.is_empty() || trimmed.starts_with('#') || trimmed.starts_with('!') { continue; }
                let mut line = trimmed.to_string();
                if ends_with_odd_backslashes(&line) { line.pop(); current = Some(line); } else { lines.push(line); }
            }
        }
    }
    if let Some(rest) = current { lines.push(rest); }
    lines
}

fn ends_with_odd_backslashes(line: &str) -> bool { line.chars().rev().take_while(|c| *c == '\\').count() % 2 == 1 }

fn unescape(chars: &[char]) -> Result<String, String> {
    let mut out = String::with_capacity(chars.len());
    let mut i = 0;
    while i < chars.len() {
        let c = chars[i];
        i += 1;
        if c != '\\' || i >= chars.len() { if c != '\\' { out.push(c); } continue; }
        let next = chars[i];
        i += 1;
        match next {
            't' => out.push('\t'),
            'n' => out.push('\n'),
            'r' => out.push('\r'),
            'f' => out.push('\u{c}'),
            'u' => {
                if i + 4 > chars.len() { return Err("Malformed \\uxxxx encoding.".into()); }
                let hex: String = chars[i..i + 4].iter().collect();
                let code = u32::from_str_radix(&hex, 16).map_err(|_| "Malformed \\uxxxx encoding.".to_string())?;
                out.push(char::from_u32(code).unwrap_or('\u{fffd}'));
                i += 4;
            }
            other => out.push(other),
        }
    }
    Ok(out)
}

fn escape(text: &str, key: bool) -> String {
    let mut out = String::with_capacity(text.len() + 8);
    for (index, c) in text.chars().enumerate() {
        match c {
            '\\' => out.push_str("\\\\"),
            ' ' if index == 0 || key => out.push_str("\\ "),
            '\t' => out.push_str("\\t"),
            '\n' => out.push_str("\\n"),
            '\r' => out.push_str("\\r"),
            '\u{c}' => out.push_str("\\f"),
            '=' | ':' | '#' | '!' => { out.push('\\'); out.push(c); }
            other => out.push(other),
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn reads_java_written_paths_and_escapes() {
        // Exactly what Java's store() writes for a Windows path, a key and a URL.
        let text = "#Bedwars Tab - private settings\n#Sat Nov 28 14:00:00 CET 2026\n\
                    release=C\\:\\\\Users\\\\M\u{fc}ller\\\\app\nhypixelKey=abc-123\nurl=https\\://x.y/a\\=b\n";
        let p = Properties::parse(text).unwrap();
        assert_eq!(p.get("release"), Some("C:\\Users\\M\u{fc}ller\\app"));
        assert_eq!(p.get("hypixelKey"), Some("abc-123"));
        assert_eq!(p.get("url"), Some("https://x.y/a=b"));
    }

    #[test]
    fn separators_comments_continuations_and_unicode() {
        let text = "  ! comment\n# other\nkey1 = value one\nkey2:value2\nkey3 value3\nlong = first \\\n    second\nuni=\\u00e9t\\u00e9\nempty=\n";
        let p = Properties::parse(text).unwrap();
        assert_eq!(p.get("key1"), Some("value one"));
        assert_eq!(p.get("key2"), Some("value2"));
        assert_eq!(p.get("key3"), Some("value3"));
        assert_eq!(p.get("long"), Some("first second"));
        assert_eq!(p.get("uni"), Some("\u{e9}t\u{e9}"));
        assert_eq!(p.get("empty"), Some(""));
    }

    #[test]
    fn round_trip_keeps_values_and_order() {
        let mut p = Properties::new();
        p.set("hypixelAliases", "free.stopthelag.lol");
        p.set("release", "C:\\Users\\x y\\app");
        p.set("odd", " leading space=equals#hash!bang\ttab");
        p.set("showStars", "true");
        let text = p.to_text("Bedwars Tab - private settings", "now");
        assert!(text.contains("release=C\\:\\\\Users\\\\x y\\\\app"));
        let back = Properties::parse(&text).unwrap();
        assert_eq!(back, p);
    }

    #[test]
    fn set_replaces_and_remove_deletes() {
        let mut p = Properties::parse("a=1\nb=2\n").unwrap();
        p.set("a", "3");
        p.remove("b");
        assert_eq!(p.get("a"), Some("3"));
        assert_eq!(p.get("b"), None);
    }
}
