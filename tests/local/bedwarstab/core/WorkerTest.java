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
            if (!url.startsWith("https://urchin.ws/player/") || !url.endsWith("&sources=GAME")) throw new AssertionError("Urchin request must use the UUID endpoint and only GAME tags");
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
            check(service.suffix(FIRST).contains("BW:AUTH") && service.suffix(FIRST).contains("U:–"), "Hypixel auth failure does not suppress Urchin tags");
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
        quotaPacing();
        fullLobbyLoadsFast(root.getParent());
        System.out.println("PASS: " + checks + " worker lifecycle, cache and provider recovery checks (fake transport; no network)");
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
        while (System.currentTimeMillis() < deadline && !(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("U:–"))) Thread.sleep(10);
        check(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("U:–"), "parallel provider responses reach the tab cache");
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
            check(service.suffix(FIRST).contains("AUTH") && service.suffix(FIRST).contains("U:KEY"), "initial missing/invalid credentials");
            DisplaySettings.update(root, p -> p.setProperty("mode", "eight_one")); service.pump();
            service.suffix(FIRST); service.pump();
            check(requests.get() == 1 && service.suffix(FIRST).contains("AUTH"), "mode change cannot bypass rejected key");
            DisplaySettings.update(root, p -> { p.setProperty("hypixelKey", "replacement-test-key"); p.setProperty("urchinKey", "new-urchin-test-key"); p.setProperty("mode", "overall"); });
            service.pump(); service.suffix(FIRST); service.pump();
            check(service.suffix(FIRST).contains("4.00 FKDR") && service.suffix(FIRST).contains("U:–"), "key change recovers both providers without restart");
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
