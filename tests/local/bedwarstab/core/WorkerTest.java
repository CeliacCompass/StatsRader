package local.bedwarstab.core;

import java.nio.file.*;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.*;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;

public class WorkerTest {
    static final String PLAYER = "{\"success\":true,\"player\":{\"stats\":{\"Bedwars\":{\"final_kills_bedwars\":12,\"final_deaths_bedwars\":3,\"wins_bedwars\":7}}}}";
    static final String CLEAR = "{\"uuid\":\"player\",\"tags\":[]}";
    static final UUID FIRST = UUID.fromString("c06f8906-4c8a-4911-9c29-ea1dbd1aab82"), SECOND = UUID.randomUUID();
    static int checks;
    static void check(boolean pass, String message) { checks++; if (!pass) throw new AssertionError(message); }
    static StatsService.Reply reply(int code, String body) { return new StatsService.Reply(code, body, "", "", ""); }
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory(Path.of(args[0]), "worker-");
        Properties properties = new Properties(); properties.setProperty("hypixelKey", "test-only"); properties.setProperty("urchinKey", "test-only");
        DisplaySettings.write(root, properties);
        AtomicLong clock = new AtomicLong(1000000);
        AtomicInteger hypixelCalls = new AtomicInteger(), urchinCalls = new AtomicInteger();
        AtomicReference<StatsService.Reply> response = new AtomicReference<>(reply(200, PLAYER));
        StatsService.Transport transport = (url, header, key) -> {
            if (header.equals("API-Key")) { hypixelCalls.incrementAndGet(); return response.get(); }
            urchinCalls.incrementAndGet();
            if (!url.startsWith("https://api.urchin.gg/v3/player/tags?player=") || !header.equals("X-API-Key") || url.contains(key)) throw new AssertionError("Urchin request must use the v3 endpoint with the key in the header");
            return reply(200, CLEAR);
        };
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("4.00 FKDR"), "successful background fetch");
            check(service.nametagStats(UUID.fromString("00000000-0000-1000-8000-000000000001")).equals("§8NICK"), "nametag nick UUID gets NICK without an API request");
            service.applyDisplaySettings(new DisplaySettings(Set.of()));
            check(service.nametagStats(SECOND) == null, "nametag line stays hidden while loading");
            service.pump();
            check(service.nametagStats(SECOND).contains("✫]") && service.nametagStats(SECOND).contains("FKDR"), "nametag stats request works independently of tab categories");
            check(service.nametagStats(FIRST).equals("§7[0✫] §8│ §a4.00 FKDR"), "nametag reuses stars and FKDR category colors");
            service.applyDisplaySettings(DisplaySettings.defaults());
            String[] cells = service.tableCells(FIRST, List.of(Category.STARS, Category.FKDR, Category.BBLR, Category.WINS, Category.BLACKLIST));
            check(cells[1].equals("§a4.00") && cells[2].equals("§70.00") && cells[3].equals("§77") && cells[4].equals("§8–"), "table cells contain values without repeated labels and use ratio/count colors");
            check(Arrays.stream(service.tableCells(UUID.fromString("00000000-0000-1000-8000-000000000001"), List.of(Category.FKDR))).allMatch(s -> s.equals("§8—")), "nick identifiers do not fetch fake statistics");
            service.applyDisplaySettings(new DisplaySettings(Set.of(Category.WINS)));
            check(service.suffix(FIRST).contains("7 W") && !service.suffix(FIRST).contains("FKDR"), "reformat cached counters immediately");
            service.pump(); check(hypixelCalls.get() == 2 && urchinCalls.get() == 1, "toggle does not refetch");
            service.applyDisplaySettings(new DisplaySettings(Set.of()));
            check(service.suffix(SECOND).isEmpty(), "all hidden leaves no suffix"); service.pump();
            check(hypixelCalls.get() == 2 && urchinCalls.get() == 1, "hidden providers do not query");
            service.applyDisplaySettings(DisplaySettings.defaults());
            response.set(reply(403, "")); clock.addAndGet(301000); service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("BW:AUTH") && service.suffix(FIRST).contains("BL:§8–"), "Hypixel auth failure does not suppress Urchin tags");
            service.applyDisplaySettings(new DisplaySettings(Set.of(Category.FKDR)));
            check(service.suffix(FIRST).contains("BW:AUTH") && !service.suffix(FIRST).contains("4.00"), "toggle cannot resurrect old successful stats");
            service.suffix(SECOND); service.pump(); check(hypixelCalls.get() == 3, "invalid key stops further player queries");
            UUID third = UUID.randomUUID();
            check(service.nametagStats(third) == null, "nametag hides a new player until an error is known");
            service.pump();
            check(service.nametagStats(third).equals("§cERROR"), "Hypixel API/auth failures show ERROR on nametag");
        }
        response.set(reply(500, "")); hypixelCalls.set(0);
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            service.requestAlertStats(FIRST); service.pump();
            check(service.alertState(FIRST).equals("api_http_error"), "chat alert reports Hypixel API errors without exposing credentials");
            for (int i = 0; i < 20; i++) { service.requestAlertStats(FIRST); service.pump(); }
            check(hypixelCalls.get() == 1, "failed alert stats do not spin requests before the retry deadline");
            clock.addAndGet(61000); response.set(reply(200, PLAYER));
            service.requestAlertStats(FIRST); service.pump();
            check(service.alertStats(FIRST) != null && service.alertState(FIRST).equals("ready"), "chat alert stats recover after retry deadline");
        }
        hypixelCalls.set(0); urchinCalls.set(0);
        response.set(new StatsService.Reply(429, "", "", "", "120"));
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            service.suffix(FIRST); service.pump();
            service.suffix(SECOND); service.pump();
            check(hypixelCalls.get() == 1 && urchinCalls.get() == 2, "429 pauses the affected provider across players");
            clock.addAndGet(61000); service.suffix(FIRST); service.pump(); check(hypixelCalls.get() == 1, "no early retry");
            clock.addAndGet(61000); response.set(reply(200, PLAYER)); service.suffix(FIRST); service.pump();
            check(hypixelCalls.get() == 2 && service.suffix(FIRST).contains("4.00"), "rate limit recovers");
        }
        response.set(reply(200, "{\"success\":true,\"player\":{\"stats\":\"broken\"}}")); hypixelCalls.set(0);
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            service.suffix(FIRST); service.pump(); check(service.suffix(FIRST).contains("BW:?"), "malformed 200 is unknown");
            clock.addAndGet(61000); response.set(reply(200, PLAYER)); service.suffix(FIRST); service.pump();
            check(hypixelCalls.get() == 2 && service.suffix(FIRST).contains("4.00"), "malformed response retries after error TTL");
            service.suffix(SECOND); clock.addAndGet(16000); service.pump(); check(hypixelCalls.get() == 2, "old lobby entries skipped");
        }
        StatsService closed = new StatsService(root, transport, clock::get, false); closed.suffix(FIRST); closed.close(); closed.pump();
        check(closed.suffix(FIRST).isEmpty(), "closed service cannot queue work");
        StatsService.Gate gate = new StatsService.Gate();
        String date = java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME.format(java.time.Instant.ofEpochMilli(clock.get() + 120000).atZone(java.time.ZoneOffset.UTC));
        StatsService.updateGate(gate, new StatsService.Reply(429, "", "", "", date), clock.get());
        check(gate.until == clock.get() + 120000, "Retry-After HTTP-date supported");
        liveCredentials(root, clock);
        independentProviders(root.getParent());
        combinedLists(root.getParent());
        lookups(root.getParent());
        quotaPacing();
        fullLobbyLoadsFast(root.getParent());
        System.out.println("PASS: " + checks + " worker lifecycle, cache and provider recovery checks (fake transport; no network)");
    }
    /** Both lists end up in one cell; one failing list never hides the others, and keys never leave their own service. */
    static void combinedLists(Path base) throws Exception {
        Path root = Files.createTempDirectory(base, "lists-");
        Properties p = new Properties(); p.setProperty("hypixelKey", "test-only"); p.setProperty("urchinKey", "u-key"); p.setProperty("xadiaKey", "x-key");
        DisplaySettings.write(root, p);
        AtomicLong clock = new AtomicLong(1000000);
        Map<String, Integer> calls = new TreeMap<>();
        AtomicReference<StatsService.Reply> urchin = new AtomicReference<>(reply(200, "{\"tags\":[{\"tag_type\":\"sniper\"},{\"tag_type\":\"closet_cheater\"}]}"));
        AtomicReference<StatsService.Reply> xadia = new AtomicReference<>(reply(200, "{\"uuid\":\"x\",\"score\":1,\"tags\":[{\"type\":\"blatant_cheater\",\"verified\":false}]}"));
        StatsService.Transport transport = (url, header, key) -> {
            if (header.equals("API-Key")) return reply(200, PLAYER);
            String host = java.net.URI.create(url).getHost(); calls.merge(host, 1, Integer::sum);
            if (host.equals("api.urchin.gg")) { if (!key.equals("u-key")) throw new AssertionError("wrong Urchin key"); return urchin.get(); }
            if (host.equals("xadia.club")) {
                if (!key.equals("x-key") || !url.equals("https://xadia.club/v1/player/" + FIRST)) throw new AssertionError("Xadia request");
                return xadia.get();
            }
            throw new AssertionError("unexpected host " + host);
        };
        List<Category> column = List.of(Category.BLACKLIST);
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            check(service.tableCells(FIRST, column)[0].equals("§8…"), "loading");
            service.tableCells(FIRST, column); service.pump();
            String cell = service.tableCells(FIRST, column)[0];
            check(cell.replaceAll("§.", "").equals("CHEAT UX? SNIPER U"), "lists combined, worst first, unverified marked: " + cell);
            check(calls.size() == 2 && calls.values().stream().allMatch(n -> n == 1), "only configured lists are asked, once: " + calls);
            service.toggleList(0); xadia.set(reply(503, "")); clock.addAndGet(301000); service.tableCells(FIRST, column); service.pump();
            check(service.tableCells(FIRST, column)[0].equals("§eX:HTTP503"), "an error is never shown as clean");
            check(DisplaySettings.read(root).getProperty("useUrchin").equals("false") && service.listLabel(0).contains("OFF"), "switch saved");
            check(service.listLabel(1).contains("ON") && StatsService.listCount() == 2, "list labels");
            xadia.set(reply(200, CLEAR)); clock.addAndGet(61000); service.tableCells(FIRST, column); service.pump();
            check(service.tableCells(FIRST, column)[0].equals("§8–"), "recovered list reports clean");
            check(calls.get("api.urchin.gg") == 1, "switched-off lists are not asked");
            service.toggleList(0); urchin.set(reply(401, "")); clock.addAndGet(301000); service.tableCells(FIRST, column); service.pump();
            check(service.tableCells(FIRST, column)[0].equals("§cU:AUTH"), "rejected key is named");
            check(service.saveCredential(1, "https://example.org/no-key") != null && service.saveCredential(2, "two words") != null, "invalid credentials refused");
            check(service.saveCredential(2, "https://xadia.club/cubelify?key=new-x&id={{id}}") == null && DisplaySettings.read(root).getProperty("xadiaKey").equals("new-x"), "key taken out of a ready-made URL");
            check(service.credentialLabel(2).contains("✓") && !service.credentialLabel(2).contains("new-x"), "label never contains the key");
            check(service.saveCredential(2, "-") == null && !DisplaySettings.read(root).containsKey("xadiaKey"), "key removed");
            service.pump(); check(service.listLabel(1).contains("no key"), "label without key");
        }
    }
    /** /statsbw: names, stats, tags, problems and hidden columns. */
    static void lookups(Path base) throws Exception {
        check(StatsLookup.nameIn("/statsbw Notch").equals("Notch") && StatsLookup.nameIn("  /StatsBW   a_1 ").equals("a_1"), "command with a name");
        for (String wrong : new String[]{"/statsbw", "/statsbw two names", "/statsbw ../x", "/statsbw seventeen_letters"}) check(StatsLookup.nameIn(wrong).isEmpty(), "usage: " + wrong);
        for (String other : new String[]{"/statsbwx Notch", "hi /statsbw Notch", "", "/stats Notch"}) check(StatsLookup.nameIn(other) == null, "ordinary chat untouched: " + other);
        Path root = Files.createTempDirectory(base, "lookup-");
        Properties p = new Properties(); p.setProperty("hypixelKey", "h-key"); p.setProperty("urchinKey", "u-key"); p.setProperty("xadiaKey", "x-key");
        for (Category category : Category.values()) p.setProperty(category.key, "false"); // works with every column hidden
        DisplaySettings.write(root, p);
        AtomicLong clock = new AtomicLong(1000000);
        AtomicReference<StatsService.Reply> hypixel = new AtomicReference<>(reply(200, PLAYER));
        AtomicInteger names = new AtomicInteger(), stats = new AtomicInteger();
        StatsService.Transport transport = (url, header, key) -> {
            String host = java.net.URI.create(url).getHost();
            if (host.equals("api.mojang.com")) {
                names.incrementAndGet();
                if (!header.isEmpty() || !key.isEmpty()) throw new AssertionError("no key may go to Mojang");
                if (url.endsWith("/nobody")) return reply(404, "");
                if (url.endsWith("/offline")) return reply(0, "");
                return reply(200, "{\"id\":\"" + FIRST.toString().replace("-", "") + "\",\"name\":\"RealName\"}");
            }
            if (host.equals("api.hypixel.net")) { stats.incrementAndGet(); return hypixel.get(); }
            return reply(200, host.equals("xadia.club") ? "{\"tags\":[{\"type\":\"blatant_cheater\",\"verified\":true}]}" : CLEAR);
        };
        try (StatsService service = new StatsService(root, transport, clock::get, false)) {
            StatsLookup lookup = new StatsLookup(service);
            lookup.start("realname", null, "§c"); lookup.start("REALNAME", null, "§c");
            List<String> lines = finish(lookup, service);
            List<String> plain = lines.stream().map(s -> s.replaceAll("§.", "")).toList();
            check(plain.equals(List.of("[StatsRader] [0✫] RealName", "[StatsRader] FKDR 4.00  WLR ∞  BBLR 0.00  KDR 0.00",
                "[StatsRader] Wins 7  Finals 12  Beds 0", "[StatsRader] Blacklist: CHEAT X")), "stats and tags in the chat: " + plain);
            check(lines.get(1).contains("§7FKDR §a4.00") && names.get() == 1, "Tab colours; the same name twice is one lookup");
            lookup.start("RealName", FIRST, "§b"); lines = finish(lookup, service);
            check(lines.get(0).endsWith("§bRealName") && names.get() == 1 && stats.get() == 1, "a player in the lobby needs no name lookup, recent stats are reused");
            clock.addAndGet(301000); lookup.start("RealName", FIRST, "§b"); finish(lookup, service);
            check(stats.get() == 2, "old stats are loaded again");
            lookup.start("nobody", null, "§f"); check(finish(lookup, service).get(0).contains("No Minecraft player is called §fnobody"), "unknown name");
            lookup.start("offline", null, "§f"); check(finish(lookup, service).get(0).contains("failed (NET)"), "network problem is named");
            lookup.start("", null, "§f"); check(lookup.poll().equals(List.of(StatsLookup.USAGE)), "usage without a name");
            lookup.start("Hidden", UUID.fromString("00000000-0000-1000-8000-000000000001"), "§a");
            check(lookup.poll().equals(List.of("§8[§aStatsRader§8] §aHidden §7is §enicked§7.")), "nicked player in the lobby");
            hypixel.set(reply(403, "")); clock.addAndGet(301000); lookup.start("RealName", FIRST, "§b"); lines = finish(lookup, service);
            check(lines.size() == 2 && lines.get(0).contains("key expired") && lines.get(1).contains("CHEAT"), "tags still appear when the Hypixel key is rejected: " + lines);
            lookup.start("Slow", SECOND, "§b"); check(lookup.poll().isEmpty(), "nothing is printed while loading");
            clock.addAndGet(StatsLookup.TIMEOUT_MILLIS); lines = lookup.poll();
            check(lines.size() == 2 && lines.get(0).contains("in time") && lines.get(1).contains("no answer in time"), "a slow answer is reported, never as clean: " + lines);
        }
    }
    private static List<String> finish(StatsLookup lookup, StatsService service) throws Exception {
        for (int i = 0; i < 200; i++) {
            List<String> lines = lookup.poll();
            if (!lines.isEmpty()) return lines;
            service.pump(); Thread.sleep(10);
        }
        throw new AssertionError("lookup never finished");
    }
    /** Bursts while the provider reports quota, spreads the last requests, fixed interval without headers. */
    static void quotaPacing() {
        StatsService.Gate gate = new StatsService.Gate();
        check(StatsService.spacing(gate, 0, 1000) == 1000, "no quota headers: fixed interval");
        StatsService.updateGate(gate, new StatsService.Reply(200, "", "150", "42", ""), 5_000);
        check(gate.remaining == 150 && gate.resetAt == 47_000, "Hypixel quota headers are read");
        check(StatsService.spacing(gate, 5_000, 250) == 0, "plenty of quota: no waiting");
        gate.remaining = 5; gate.resetAt = 15_000;
        check(StatsService.spacing(gate, 5_000, 250) == 2_000, "low quota: remaining requests spread until the reset");
        gate.remaining = 5; gate.resetAt = 5_100;
        check(StatsService.spacing(gate, 5_000, 250) == 250, "never faster than the minimum interval");
    }
    /** 16 players: Hypixel stats must not wait for Urchin's slower pace (was at least 16 s). */
    static void fullLobbyLoadsFast(Path base) throws Exception {
        Path root = Files.createTempDirectory(base, "lobby-");
        Properties credentials = new Properties(); credentials.setProperty("hypixelKey", "test-only"); credentials.setProperty("urchinKey", "test-only");
        DisplaySettings.write(root, credentials);
        AtomicInteger hypixelActive = new AtomicInteger(), hypixelPeak = new AtomicInteger(), urchinCalls = new AtomicInteger();
        StatsService service = new StatsService(root, (url, header, key) -> {
            try {
                if (header.equals("API-Key")) {
                    hypixelPeak.accumulateAndGet(hypixelActive.incrementAndGet(), Math::max);
                    Thread.sleep(100);
                    hypixelActive.decrementAndGet();
                    return new StatsService.Reply(200, PLAYER, "250", "300", "");
                }
                urchinCalls.incrementAndGet(); Thread.sleep(50);
                return reply(200, CLEAR);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); return reply(0, ""); }
        }, System::currentTimeMillis, true);
        try {
            UUID[] lobby = new UUID[16];
            for (int i = 0; i < lobby.length; i++) lobby[i] = UUID.randomUUID();
            long start = System.currentTimeMillis(), deadline = start + 2500;
            boolean all = false;
            while (!all && System.currentTimeMillis() < deadline) {
                all = true;
                for (UUID player : lobby) if (!service.suffix(player).contains("FKDR")) all = false;
                Thread.sleep(20);
            }
            long took = System.currentTimeMillis() - start;
            check(all, "all 16 players' Hypixel stats within 2.5 s (took " + took + " ms)");
            check(hypixelPeak.get() <= 4, "at most 4 Hypixel requests at once (peak " + hypixelPeak.get() + ")");
            check(urchinCalls.get() <= 1 + took / 1000 + 1, "Urchin keeps its own 1 s pace (" + urchinCalls.get() + " calls in " + took + " ms)");
        } finally { service.close(); }
    }
    static void independentProviders(Path base) throws Exception {
        Path root = Files.createTempDirectory(base, "parallel-");
        Properties credentials = new Properties(); credentials.setProperty("hypixelKey", "test-only"); credentials.setProperty("urchinKey", "test-only");
        DisplaySettings.write(root, credentials);
        CountDownLatch hypixelEntered = new CountDownLatch(1), urchinEntered = new CountDownLatch(1), release = new CountDownLatch(1);
        StatsService service = new StatsService(root, (url, header, key) -> {
            if (header.equals("API-Key")) hypixelEntered.countDown(); else urchinEntered.countDown();
            try { if (!release.await(3, TimeUnit.SECONDS)) throw new AssertionError("request test timed out"); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); return reply(0, ""); }
            return header.equals("API-Key") ? reply(200, PLAYER) : reply(200, CLEAR);
        }, System::currentTimeMillis, true);
        try {
            service.suffix(FIRST);
            check(hypixelEntered.await(3, TimeUnit.SECONDS) && urchinEntered.await(3, TimeUnit.SECONDS), "Hypixel and Urchin requests start independently");
        } finally { release.countDown(); }
        long deadline = System.currentTimeMillis() + 3000;
        while (System.currentTimeMillis() < deadline && !(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("BL:§8–"))) Thread.sleep(10);
        check(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("BL:§8–"), "parallel provider responses reach the tab cache");
        service.close();
    }
    static void liveCredentials(Path root, AtomicLong clock) throws Exception {
        DisplaySettings.update(root, p -> { p.setProperty("hypixelKey", "old-test-key"); p.setProperty("urchinKey", ""); });
        AtomicInteger requests = new AtomicInteger(), blacklistRequests = new AtomicInteger();
        AtomicReference<String> lastKey = new AtomicReference<>();
        try (StatsService service = new StatsService(root, (url, header, key) -> {
            if (header.equals("API-Key")) {
                requests.incrementAndGet(); lastKey.set(key);
                return key.equals("old-test-key") ? reply(403, "") : reply(200, PLAYER);
            }
            blacklistRequests.incrementAndGet(); return reply(200, CLEAR);
        }, clock::get, false)) {
            service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("AUTH") && service.suffix(FIRST).contains("BL:§8KEY"), "initial missing/invalid credentials");
            DisplaySettings.update(root, p -> p.setProperty("mode", "eight_one")); service.pump();
            service.suffix(FIRST); service.pump();
            check(requests.get() == 1 && service.suffix(FIRST).contains("AUTH"), "mode change cannot bypass rejected key");
            DisplaySettings.update(root, p -> { p.setProperty("hypixelKey", "replacement-test-key"); p.setProperty("urchinKey", "new-urchin-test-key"); p.setProperty("mode", "overall"); });
            service.pump(); service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("BL:§8–"), "key change recovers both providers without restart");
            check("replacement-test-key".equals(lastKey.get()), "new key used for requests");
            DisplaySettings.update(root, p -> p.setProperty("mode", "eight_one"));
            service.pump(); service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("0.00 FKDR") && blacklistRequests.get() == 1, "mode refresh leaves blacklist cache intact");
            int before = requests.get();
            DisplaySettings.update(root, p -> p.setProperty("showWins", "false")); service.pump(); service.suffix(FIRST); service.pump();
            check(requests.get() == before, "category writes do not flush provider cache");
            Files.writeString(root.resolve("settings.properties"), "hypixelKey=\\uZZZZ");
            service.pump(); check(service.suffix(FIRST).contains("0.00 FKDR"), "corrupt file preserves current working configuration");
        }
    }
}
