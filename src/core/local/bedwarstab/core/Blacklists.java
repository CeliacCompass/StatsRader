package local.bedwarstab.core;

import com.google.gson.*;
import java.util.*;

/**
 * The player blacklists shown together in one Tab column. Java 8 compatible: shared with the Forge mod.
 *
 * Urchin: GET https://api.urchin.gg/v3/player/tags?player=UUID, X-API-Key (https://api.urchin.gg/openapi.json).
 * Xadia: GET https://xadia.club/v1/player/UUID, X-API-Key (https://xadia.club/openapi.json), 600 requests / 5 min.
 */
final class Blacklists {
    private Blacklists() { }

    enum Provider {
        URCHIN("Urchin", "U", "urchinKey", "tag_type", 1000),
        XADIA("Xadia", "X", "xadiaKey", "type", 500);
        /** letter: marks this list behind a tag in the Tab column. typeField: the tag category in its answer. paceMillis: request interval without quota headers. */
        final String title, letter, setting, typeField, toggle; final long paceMillis;
        Provider(String title, String letter, String setting, String typeField, long paceMillis) {
            this.title = title; this.letter = letter; this.setting = setting; this.typeField = typeField; this.paceMillis = paceMillis;
            this.toggle = "use" + title;
        }
    }

    /** Most serious first; this is also the order in the Tab column. */
    enum Kind {
        CHEAT("§c§l"), SNIPER("§6"), REPLAY("§e"), CAUTION("§e"), BOT("§e"), ALT("§7"), TAG("§7"), INFO("§7");
        final String color;
        Kind(String color) { this.color = color; }
    }

    /** One list's answer for one player: tags (value: false when only unverified reports exist) or an error label. */
    static final class Result {
        final Map<Kind, Boolean> tags; final String error;
        private Result(Map<Kind, Boolean> tags, String error) { this.tags = tags; this.error = error; }
        static Result error(String label) { return new Result(Collections.<Kind, Boolean>emptyMap(), label); }
        static Result of(Map<Kind, Boolean> tags) { return new Result(tags, null); }
    }

    // ---------- requests ----------
    static String address(Provider provider, UUID uuid) {
        return provider == Provider.URCHIN ? "https://api.urchin.gg/v3/player/tags?player=" + uuid : "https://xadia.club/v1/player/" + uuid;
    }

    /** The key as it is stored, or null when the input cannot be one. */
    static String normalize(String input) {
        String value = input == null ? "" : input.trim();
        if (value.isEmpty() || value.length() > 600) return null;
        for (int i = 0; i < value.length(); i++) if (value.charAt(i) <= ' ' || value.charAt(i) > '~') return null;
        // Urchin and Xadia also hand out a ready-made Cubelify URL; take the key out of it.
        int key = value.indexOf("://") < 0 ? -1 : Math.max(value.indexOf("?key="), value.indexOf("&key="));
        if (key >= 0) { value = value.substring(key + 5); int end = value.indexOf('&'); if (end >= 0) value = value.substring(0, end); }
        return value.isEmpty() || value.contains("://") ? null : value;
    }

    // ---------- answers ----------
    /** Only tag categories are read; free-form reasons and reporters' names are never shown. */
    static Result parse(Provider provider, String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            JsonArray tags = root.getAsJsonArray("tags");
            if (tags == null) return Result.error("?");
            Map<Kind, Boolean> found = new EnumMap<Kind, Boolean>(Kind.class);
            for (JsonElement element : tags) {
                JsonObject tag = element.getAsJsonObject();
                String type = text(tag, provider.typeField);
                if (type.isEmpty()) return Result.error("?");
                JsonElement verified = tag.get("verified");
                add(found, kind(type), !(verified != null && verified.isJsonPrimitive() && !verified.getAsBoolean()));
            }
            return Result.of(found);
        } catch (RuntimeException e) { return Result.error("?"); }
    }
    private static void add(Map<Kind, Boolean> found, Kind kind, boolean verified) {
        Boolean before = found.get(kind);
        found.put(kind, verified || before != null && before);
    }
    private static String text(JsonObject tag, String field) {
        JsonElement value = tag.get(field);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString().replaceAll("§.", "").trim();
    }
    static Kind kind(String type) {
        String t = " " + type.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
        if (t.contains("replay")) return Kind.REPLAY;
        if (t.contains("cheat") || t.contains("hack") || t.contains("blatant") || t.contains("closet")) return Kind.CHEAT;
        if (t.contains("snip")) return Kind.SNIPER;
        if (t.contains("caution") || t.contains("risky") || t.contains("suspicious") || t.contains("annoy")) return Kind.CAUTION;
        if (t.contains(" bot")) return Kind.BOT;
        if (t.contains(" alt") || t.contains("account")) return Kind.ALT;
        if (t.contains(" info")) return Kind.INFO;
        return Kind.TAG;
    }

    // ---------- Tab column ----------
    /**
     * All answers in one cell: every kind of tag followed by the letters of the lists that report it, for example
     * "CHEAT UX SNIPER U"; "?" marks a list with only unverified reports. {@code results} holds an entry per
     * provider, null while loading; lists that are off or have no key are not active.
     */
    static String cell(Result[] results, boolean[] active) {
        StringBuilder tags = new StringBuilder();
        for (Kind kind : Kind.values()) {
            StringBuilder letters = new StringBuilder();
            for (Provider p : Provider.values()) {
                Result result = results[p.ordinal()];
                Boolean verified = !active[p.ordinal()] || result == null ? null : result.tags.get(kind);
                if (verified != null) letters.append(p.letter).append(verified ? "" : "?");
            }
            if (letters.length() > 0) tags.append(tags.length() == 0 ? "" : " ").append(kind.color).append(kind.name()).append("§r§8 ").append(letters);
        }
        if (tags.length() > 0) return tags.toString();
        // Without a tag, "–" (clean) needs an answer from every active list: errors and loading are shown instead.
        boolean any = false, loading = false;
        for (Provider p : Provider.values()) if (active[p.ordinal()]) {
            any = true;
            Result result = results[p.ordinal()];
            if (result == null) loading = true;
            else if (result.error != null) return (result.error.equals("AUTH") ? "§c" : "§e") + p.letter + ":" + result.error;
        }
        return !any ? "§8KEY" : loading ? "§8…" : "§8–";
    }
}
