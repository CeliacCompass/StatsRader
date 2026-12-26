package local.bedwarstab.core;

import java.lang.reflect.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.ServerHosts;

public class AutoWhoAlertTest {
    private static final UUID STARS = UUID.fromString("10000000-0000-4000-8000-000000000001");
    private static final UUID FKDR = UUID.fromString("10000000-0000-4000-8000-000000000002");
    private static final UUID BORDER = UUID.fromString("10000000-0000-4000-8000-000000000003");
    private static final UUID NICK = UUID.fromString("10000000-0000-4000-8000-000000000004");
    /** A nicked player as Hypixel sends it: not a version-4 UUID, so it is never looked up. */
    private static final UUID NICK_UUID = UUID.fromString("10000000-0000-1000-8000-000000000005");
    private static final UUID NPC = UUID.fromString("10000000-0000-2000-8000-000000000006");
    public static void main(String[] args) throws Exception {
        thresholdChecks();
        Path root = Files.createTempDirectory(Path.of(args[0]), "alert-");
        Properties settings = new Properties(); settings.setProperty("hypixelKey", "test-only");
        for (DisplaySettings.Category category : DisplaySettings.Category.values()) settings.setProperty(category.key, "false");
        DisplaySettings.write(root, settings);
        AtomicInteger apiCalls = new AtomicInteger();
        ClassLoader loader = AutoWhoAlertTest.class.getClassLoader();
        try (StatsService stats = new StatsService(root, (url, header, key) -> {
            apiCalls.incrementAndGet();
            String json = url.contains(STARS.toString().replace("-", "")) ? player(450, 20, 10)
                : url.contains(FKDR.toString().replace("-", "")) ? player(300, 60, 10)
                : url.contains(NICK.toString().replace("-", "")) ? "{\"success\":true,\"player\":null}"
                : player(400, 50, 10);
            return new StatsService.Reply(200, json, "", "", "");
        }, System::currentTimeMillis, false)) {
            AutoWho who = new AutoWho(loader, ServerHosts.parse(""), stats);
            Class<?> mcType = Class.forName("ave", true, loader);
            Object mc = mcType.getMethod("A").invoke(null);
            Object server = mcType.getField("serverData").get(mc); server.getClass().getField("b").set(server, "mc.hypixel.net");
            Object network = mcType.getField("network").get(mc);
            @SuppressWarnings("unchecked") List<Object> players = (List<Object>) network.getClass().getField("players").get(network);
            players.clear();
            players.add(info(loader, "StarPlayer", STARS, "aqua"));
            players.add(info(loader, "HighFkdr", FKDR, "red"));
            players.add(info(loader, "ExactlyAtLimit", BORDER, "pink"));
            players.add(info(loader, "HiddenPlayer", NICK, "green"));
            players.add(info(loader, "Nicked", NICK_UUID, "yellow"));
            players.add(info(loader, "ShopNpc", NPC, "white"));
            Object world = mcType.getField("f").get(mc);
            Object board = world.getClass().getField("board").get(world);
            @SuppressWarnings("unchecked") List<Object> scores = (List<Object>) board.getClass().getField("scores").get(board);
            Class<?> scoreType = Class.forName("aum", true, loader);
            scores.add(scoreType.getConstructor(String.class).newInstance("Starting in 5s"));
            tickFor(who, mc, stats, 1400);
            check(messages(mc).isEmpty() && apiCalls.get() == 0, "no alert or API call before match start");
            scores.clear();
            Object timer = newTeam(loader, "§bDiamond II in ");
            @SuppressWarnings("unchecked") Map<String,Object> teams = (Map<String,Object>) board.getClass().getField("teams").get(board);
            teams.put("6:00", timer); scores.add(scoreType.getConstructor(String.class).newInstance("6:00"));
            tickFor(who, mc, stats, 2600);
            List<String> messages = messages(mc);
            Object player = mcType.getField("h").get(mc);
            @SuppressWarnings("unchecked") List<String> sent = (List<String>) player.getClass().getField("sent").get(player);
            check(sent.equals(List.of("/who")), "the round start still sends only /who");
            check(messages.size() == 4, "qualifying players and both nicks are alerted: " + messages);
            check(messages.stream().map(AutoWhoAlertTest::plain).anyMatch(s -> s.startsWith("[StatsRader] StarPlayer 2.00/[450✫]") && !s.contains("[Aqua]")), "stars alert: StatsRader prefix, name, FKDR and stars, no team label");
            check(messages.stream().map(AutoWhoAlertTest::plain).anyMatch(s -> s.startsWith("[StatsRader] HighFkdr 6.00/[300✫]")), "FKDR alert: StatsRader prefix, name, FKDR and stars");
            check(messages.stream().anyMatch(s -> s.startsWith("§8[§aStatsRader§8] §bStarPlayer ")) && messages.stream().anyMatch(s -> s.startsWith("§8[§aStatsRader§8] §cHighFkdr ")),
                "player names use their team colour: " + messages);
            String expected = StatsService.fkdrColor(60, 10) + "6.00§7/" + Prestige.format(300);
            check(messages.stream().anyMatch(s -> s.contains(expected)), "alert uses the Tab list's FKDR colour and prestige colours: " + messages);
            check(messages.stream().noneMatch(s -> s.contains("ExactlyAtLimit")), "strict thresholds exclude exactly 400 stars and FKDR 5");
            check(messages.stream().anyMatch(s -> s.startsWith("§8[§aStatsRader§8] §aHiddenPlayer ") && plain(s).endsWith("is nicked.")), "Hypixel's missing player profile triggers a nick chat message");
            check(messages.stream().anyMatch(s -> plain(s).equals("[StatsRader] Nicked is nicked.")), "a nick's non-version-4 UUID triggers a nick chat message without an API call");
            check(messages.stream().noneMatch(s -> s.contains("ShopNpc")), "NPCs (version-2 UUIDs) are never reported");
            check(apiCalls.get() == 4, "nick and NPC UUIDs are never sent to the API: " + apiCalls.get());
            tickFor(who, mc, stats, 700);
            check(messages(mc).size() == 4, "stats and nick alerts are each announced only once in a round");
            check(sentHistory(mc).isEmpty(), "alerts appear in the chat window, never in the arrow-key history: " + sentHistory(mc));
            // /config fields: a typed valid limit is saved and applies at once; invalid input changes nothing.
            check(stats.alertStarsText().equals("400") && stats.alertFkdrText().equals("5"), "config shows the default limits");
            check(!stats.setAlertThreshold(true, "lots") && !stats.setAlertThreshold(false, "1.234"), "invalid typed limits are rejected");
            check(stats.setAlertThreshold(true, " 500 ") && stats.setAlertThreshold(false, "6,0"), "typed limits are accepted");
            Properties saved = DisplaySettings.read(root);
            check("500".equals(saved.getProperty("alertStars")) && "6".equals(saved.getProperty("alertFkdr")), "typed limits are saved: " + saved.getProperty("alertStars") + "/" + saved.getProperty("alertFkdr"));
            check(stats.alertStarsText().equals("500") && stats.alertFkdrText().equals("6"), "typed limits are shown at once");
            check(stats.alertStats(STARS).stars == 450 && !stats.alertStats(STARS).qualifies(), "450 stars no longer alerts above a 500 limit");
            check(saved.getProperty("hypixelKey").equals("test-only"), "stepping a limit keeps the other settings");
            who.close();
        }
        cheaters(Path.of(args[0]), loader);
        System.out.println("PASS: match-only chat alerts, nick detection, thresholds, team and deduplication");
    }
    /** Blacklisted cheaters are announced with stats and tag, once, below the limits and with the column hidden. */
    private static void cheaters(Path base, ClassLoader loader) throws Exception {
        Path root = Files.createTempDirectory(base, "cheater-");
        Properties settings = new Properties(); settings.setProperty("hypixelKey", "test-only"); settings.setProperty("urchinKey", "u"); settings.setProperty("xadiaKey", "x");
        for (DisplaySettings.Category category : DisplaySettings.Category.values()) settings.setProperty(category.key, "false");
        DisplaySettings.write(root, settings);
        java.util.concurrent.atomic.AtomicLong skew = new java.util.concurrent.atomic.AtomicLong();
        AtomicInteger failures = new AtomicInteger(1);
        try (StatsService stats = new StatsService(root, (url, header, key) -> {
            String body = "{\"tags\":[]}";
            if (url.contains("hypixel")) body = url.contains(STARS.toString().replace("-", "")) ? player(450, 20, 10) : player(50, 10, 10);
            else if (url.contains("xadia") && url.contains(FKDR.toString()) && failures.getAndDecrement() > 0) return new StatsService.Reply(503, "", "", "", "");
            else if (url.contains("xadia") && (url.contains(STARS.toString()) || url.contains(FKDR.toString()))) body = "{\"tags\":[{\"type\":\"closet_cheater\"}]}";
            else if (url.contains("urchin") && url.contains(STARS.toString())) body = "{\"tags\":[{\"tag_type\":\"blatant_cheater\"},{\"tag_type\":\"sniper\"}]}";
            else if (url.contains("urchin") && url.contains(BORDER.toString())) body = "{\"tags\":[{\"tag_type\":\"sniper\"}]}";
            return new StatsService.Reply(200, body, "", "", "");
        }, () -> System.currentTimeMillis() + skew.get(), false)) {
            AutoWho who = new AutoWho(loader, ServerHosts.parse(""), stats);
            Class<?> mcType = Class.forName("ave", true, loader);
            Object mc = mcType.getMethod("A").invoke(null), network = mcType.getField("network").get(mc);
            @SuppressWarnings("unchecked") List<Object> players = (List<Object>) network.getClass().getField("players").get(network);
            players.clear(); messages(mc).clear();
            players.add(info(loader, "StrongCheater", STARS, "aqua"));
            players.add(info(loader, "LateCheater", FKDR, "red"));
            players.add(info(loader, "OnlySniper", BORDER, "pink"));
            players.add(info(loader, "Clean", NICK, "green"));
            tickFor(who, mc, stats, 2600); // the match sidebar of the first part is still there
            List<String> plain = messages(mc).stream().map(AutoWhoAlertTest::plain).toList();
            check(plain.equals(List.of("[StatsRader] StrongCheater 2.00/[450✫] is blacklisted: CHEAT UX SNIPER U")), "one line with stats and every tag; snipers and clean players are not announced: " + plain);
            check(messages(mc).get(0).startsWith("§8[§aStatsRader§8] §bStrongCheater "), "team colour");
            skew.set(61000); tickFor(who, mc, stats, 700);
            plain = messages(mc).stream().map(AutoWhoAlertTest::plain).toList();
            check(plain.size() == 2 && plain.get(1).equals("[StatsRader] LateCheater 1.00/[50✫] is blacklisted: CHEAT X"), "a list that failed is asked again: " + plain);
            tickFor(who, mc, stats, 700); check(messages(mc).size() == 2, "each cheater is announced once");
            who.lookup(mc, "/statsbw strongcheater", "strongcheater"); tickFor(who, mc, stats, 700);
            check(messages(mc).size() == 6 && messages(mc).get(2).endsWith("§bStrongCheater") && plain(messages(mc).get(5)).equals("[StatsRader] Blacklist: CHEAT UX SNIPER U"), "/statsbw prints the lobby player: " + messages(mc));
            check(sentHistory(mc).equals(List.of("/statsbw strongcheater")), "the typed command can be recalled with the arrow keys");
            who.close();
        }
    }
    private static Object info(ClassLoader loader, String name, UUID uuid, String teamName) throws Exception {
        Object team = newTeam(loader, ""); team.getClass().getField("registeredName").set(team, teamName);
        return Class.forName("bdc", true, loader).getConstructor(String.class, UUID.class, team.getClass()).newInstance(name, uuid, team);
    }
    private static Object newTeam(ClassLoader loader, String prefix) throws Exception {
        Object team = Class.forName("aul", true, loader).getConstructor().newInstance();
        team.getClass().getField("prefix").set(team, prefix); return team;
    }
    private static List<String> messages(Object mc) throws Exception {
        Object hud = mc.getClass().getField("q").get(mc), chat = hud.getClass().getMethod("d").invoke(hud);
        @SuppressWarnings("unchecked") List<String> messages = (List<String>) chat.getClass().getField("messages").get(chat);
        return messages;
    }
    /** Custom thresholds from settings: strictly above, decimals for FKDR, bad values fall back to 400 / 5. */
    private static void thresholdChecks() {
        check(StatsService.teamColor("red", "§l§9B ").equals("§9") && StatsService.teamColor("Yellow", "").equals("§e")
            && StatsService.teamColor("", "§lX").equals("§f"), "team colour: last prefix colour, else the team name, else white");
        check(StatsService.parseAlertStars("abc") == -1 && StatsService.parseAlertStars("12") == 12
            && StatsService.parseAlertFkdr("x") == -1 && StatsService.parseAlertFkdr("2.5") == 250, "strict parsing reports invalid input as -1");
        check(StatsService.formatFkdr(500).equals("5") && StatsService.formatFkdr(350).equals("3.5") && StatsService.formatFkdr(225).equals("2.25"), "FKDR limits are shown without trailing zeros");
        check(StatsService.alertStars("250") == 250 && StatsService.alertStars(" 0 ") == 0, "star threshold accepts whole numbers");
        check(StatsService.alertStars(null) == 400 && StatsService.alertStars("abc") == 400 && StatsService.alertStars("-5") == 400
            && StatsService.alertStars("2.5") == 400 && StatsService.alertStars("999999") == 400, "invalid star thresholds fall back to 400");
        check(StatsService.alertFkdrHundredths("3.5") == 350 && StatsService.alertFkdrHundredths("2,25") == 225
            && StatsService.alertFkdrHundredths("8") == 800, "FKDR threshold accepts up to two decimals, comma or point");
        check(StatsService.alertFkdrHundredths("") == 500 && StatsService.alertFkdrHundredths("1.234") == 500
            && StatsService.alertFkdrHundredths("-1") == 500 && StatsService.alertFkdrHundredths("5000") == 500, "invalid FKDR thresholds fall back to 5");
        check(new StatsService.AlertStats(251, 0, 10, 250, 500).qualifies(), "251 stars is above a 250 threshold");
        check(!new StatsService.AlertStats(250, 0, 10, 250, 500).qualifies(), "exactly 250 stars is not above a 250 threshold");
        check(new StatsService.AlertStats(0, 36, 10, 400, 350).qualifies() && !new StatsService.AlertStats(0, 35, 10, 400, 350).qualifies(),
            "FKDR 3.6 is above 3.5, exactly 3.5 is not");
        check(new StatsService.AlertStats(400, 50, 10).qualifies() == false && new StatsService.AlertStats(401, 0, 1).qualifies(),
            "default thresholds stay 400 stars and FKDR 5");
    }
    private static List<String> sentHistory(Object mc) throws Exception {
        Object hud = mc.getClass().getField("q").get(mc), chat = hud.getClass().getMethod("d").invoke(hud);
        @SuppressWarnings("unchecked") List<String> history = (List<String>) chat.getClass().getField("sentHistory").get(chat);
        return history;
    }
    private static String player(long stars, long kills, long deaths) {
        return "{\"success\":true,\"player\":{\"achievements\":{\"bedwars_level\":" + stars +
            "},\"stats\":{\"Bedwars\":{\"final_kills_bedwars\":" + kills +
            ",\"final_deaths_bedwars\":" + deaths + "}}}}";
    }
    private static void tickFor(AutoWho who, Object mc, StatsService stats, long millis) throws Exception {
        long deadline = System.nanoTime() + millis * 1_000_000;
        while (System.nanoTime() < deadline) { who.tick(mc); stats.pump(); Thread.sleep(50); }
    }
    private static String plain(String text) { return text.replaceAll("§.", ""); }
    private static void check(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
