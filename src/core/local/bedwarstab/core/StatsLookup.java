package local.bedwarstab.core;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * "/statsbw NAME": looks one player up and hands back finished chat lines. {@link #start} and {@link #poll} belong to
 * the game thread and never wait; the name lookup runs in the background. Java 8 compatible: shared with the Forge mod.
 */
final class StatsLookup {
    static final String COMMAND = "/statsbw";
    static final String USAGE = StatsService.CHAT_PREFIX + "§7Usage: §f/statsbw <player name>";
    /** After this time the answer is shown with whatever has arrived. */
    static final long TIMEOUT_MILLIS = 15000;
    private static final int MAX_RUNNING = 5;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    private static final class Running {
        final String typed; final long deadline;
        volatile String name, problem; volatile UUID uuid;
        String color = "§f"; boolean requested;
        Running(String typed, long deadline) { this.typed = typed; this.name = typed; this.deadline = deadline; }
    }
    private final StatsService service;
    private final List<Running> running = new ArrayList<Running>();
    private final List<String> ready = new ArrayList<String>();
    StatsLookup(StatsService service) { this.service = service; }

    /** The typed name, "" when it is missing or impossible, null when the text is another command or ordinary chat. */
    static String nameIn(String text) {
        String[] words = text == null ? new String[0] : text.trim().split("\\s+");
        if (words.length == 0 || !words[0].equalsIgnoreCase(COMMAND)) return null;
        return words.length == 2 && NAME.matcher(words[1]).matches() ? words[1] : "";
    }

    /** online: the player's UUID when they are in the Tab list (nicked players have no version-4 UUID), else null. */
    void start(String name, UUID online, String color) {
        if (name == null || !NAME.matcher(name).matches()) { ready.add(USAGE); return; }
        if (online != null && online.version() != 4 && online.version() != 2) {
            ready.add(StatsService.CHAT_PREFIX + color + name + " §7is §enicked§7."); return;
        }
        for (Running other : running) if (other.typed.equalsIgnoreCase(name)) return;
        if (running.size() >= MAX_RUNNING) { ready.add(StatsService.CHAT_PREFIX + "§ePlease wait for the other lookups first."); return; }
        final Running lookup = new Running(name, service.now() + TIMEOUT_MILLIS);
        running.add(lookup);
        if (online != null && online.version() == 4) { lookup.color = color; lookup.uuid = online; return; }
        Thread thread = new Thread(() -> resolve(lookup), "BedwarsTab-Lookup");
        thread.setDaemon(true); thread.start();
    }
    private void resolve(Running lookup) {
        StatsService.Reply reply = service.profile(lookup.typed);
        try {
            if (reply.code == 200) {
                JsonObject profile = JsonParser.parseString(reply.body).getAsJsonObject();
                String id = profile.get("id").getAsString();
                if (!id.matches("[0-9a-fA-F]{32}")) throw new IllegalArgumentException("id");
                String name = profile.get("name").getAsString();
                if (NAME.matcher(name).matches()) lookup.name = name;
                lookup.uuid = UUID.fromString(id.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
            } else if (reply.code == 404 || reply.code == 204) lookup.problem = "§cNo Minecraft player is called §f" + lookup.typed + "§c.";
            else lookup.problem = "§cThe name lookup failed (" + StatsService.label(reply.code) + "). Try again in a moment.";
        } catch (RuntimeException e) { lookup.problem = "§cThe name lookup failed (?). Try again in a moment."; }
    }

    /** Chat lines that are finished since the last call. */
    List<String> poll() {
        for (Iterator<Running> iterator = running.iterator(); iterator.hasNext();) {
            Running lookup = iterator.next();
            boolean late = service.now() >= lookup.deadline;
            if (lookup.problem != null) { ready.add(StatsService.CHAT_PREFIX + lookup.problem); iterator.remove(); continue; }
            if (lookup.uuid == null) {
                if (late) { ready.add(StatsService.CHAT_PREFIX + "§cThe name lookup took too long. Try again in a moment."); iterator.remove(); }
                continue;
            }
            service.requestLookup(lookup.uuid, !lookup.requested);
            lookup.requested = true;
            List<String> lines = service.lookupLines(lookup.uuid, lookup.color + lookup.name, late);
            if (lines != null) { ready.addAll(lines); iterator.remove(); }
        }
        if (ready.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<String>(ready); ready.clear(); return result;
    }
}
