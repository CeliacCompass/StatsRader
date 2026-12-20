package local.bedwarstab.core;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;

/** API calls happen exclusively on a daemon worker, never in the render loop. */
public final class StatsService implements AutoCloseable {
    private static final long[] WIN_COLORS = {150, 300, 450, 1500, 2250, 4500, 7500, 15000, 30000};
    private static final long[] FINAL_DEATH_COLORS = {500, 1000, 2500, 5000, 7500, 15000, 25000, 50000, 100000};
    private static final long[] BED_COLORS = {250, 500, 1250, 2500, 3750, 7500, 12500, 25000, 50000};
    private static final String[] TIER_COLORS = {"§f", "§a", "§2", "§e", "§6", "§c", "§4", "§d", "§5"};
    private volatile String hypixelKey, urchinKey;
    private volatile String mode;
    private final Path settingsRoot;
    private volatile DisplaySettings display;
    private final ScheduledExecutorService worker;
    private final ThreadPoolExecutor hypixelRequests, urchinRequests;
    private final boolean scheduled;
    private final LinkedHashMap<UUID, Entry> cache = new LinkedHashMap<>(64, .75f, true);
    private final LinkedBlockingQueue<UUID> queue = new LinkedBlockingQueue<>(512);
    private final Gate hypixel = new Gate(), urchin = new Gate();
    private volatile boolean closed;
    private long nextCredentialCheck;
    private final Transport transport;
    private final LongSupplier clock;
    private final Set<HttpURLConnection> connections = ConcurrentHashMap.newKeySet();
    @FunctionalInterface interface Transport { Reply fetch(String address, String header, String key); }

    /**
     * Per-provider pacing. {@code remaining}/{@code resetAt} come from the provider's own RateLimit headers;
     * -1 means the provider does not send them, and a fixed interval is used instead.
     */
    static final class Gate { volatile long until; long nextRequestAt; volatile boolean invalidKey; int remaining = -1; long resetAt; }
    /** Below this many requests left in the provider's window, the rest is spread evenly until the reset. */
    static final int QUOTA_RESERVE = 10;
    /** Lobby alert thresholds (settings alertStars / alertFkdr); a player must be strictly above one of them. */
    static final long DEFAULT_ALERT_STARS = 400, DEFAULT_ALERT_FKDR_HUNDREDTHS = 500;
    private volatile long alertStars = DEFAULT_ALERT_STARS, alertFkdrHundredths = DEFAULT_ALERT_FKDR_HUNDREDTHS;
    static final class Entry {
        volatile String bw = "§8BW:…", blacklist = " §8U:…";
        ParsedStats stats;
        volatile long statsDue, blacklistDue, seen = System.currentTimeMillis();
        boolean queued;
        boolean alertWanted;
        int pendingRequests;
    }
    public StatsService(Path root) throws IOException {
        this(root, null, System::currentTimeMillis, true);
    }
    StatsService(Path root, Transport transport, LongSupplier clock, boolean schedule) throws IOException {
        this.settingsRoot = root;
        this.clock = clock;
        this.scheduled = schedule;
        this.transport = transport == null ? this::fetch : transport;
        Properties p = DisplaySettings.read(root);
        hypixelKey = p.getProperty("hypixelKey", "").trim();
        urchinKey = p.getProperty("urchinKey", "").trim();
        mode = validMode(p.getProperty("mode", "overall"));
        applyAlertThresholds(p);
        display = DisplaySettings.from(p);
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "BedwarsTab-API"); thread.setDaemon(true); return thread;
        });
        // Separate workers per provider: a request waiting for Urchin's slower pace never holds up Hypixel stats.
        hypixelRequests = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(32), r -> { Thread thread = new Thread(r, "BedwarsTab-Hypixel"); thread.setDaemon(true); return thread; });
        urchinRequests = new ThreadPoolExecutor(2, 2, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(32), r -> { Thread thread = new Thread(r, "BedwarsTab-Urchin"); thread.setDaemon(true); return thread; });
        if (schedule) worker.scheduleWithFixedDelay(this::dispatch, 100, 100, TimeUnit.MILLISECONDS);
    }
    static String validMode(String value) {
        return Arrays.asList("overall", "eight_one", "eight_two", "four_three", "four_four", "two_four").contains(value) ? value : "overall";
    }
    public String suffix(UUID uuid) {
        synchronized (cache) {
            DisplaySettings selected = display;
            if (closed || !selected.any()) return "";
            Entry entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            long now = clock.getAsLong(); entry.seen = now;
            if (!entry.queued && ((selected.anyStats() && now >= entry.statsDue) ||
                (selected.enabled(Category.BLACKLIST) && now >= entry.blacklistDue))) entry.queued = queue.offer(uuid);
            return " §8│ " + (selected.anyStats() ? entry.bw : "") +
                (selected.enabled(Category.BLACKLIST) ? entry.blacklist : "") + "§r";
        }
    }
    /** Request Bedwars counters for an in-game alert, even when their tab columns are hidden. */
    void requestAlertStats(UUID uuid) {
        if (uuid == null || uuid.version() != 4) return;
        synchronized (cache) {
            if (closed) return;
            Entry entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            entry.seen = clock.getAsLong();
            entry.alertWanted = true;
            if (entry.stats == null && !entry.queued && entry.statsDue != Long.MAX_VALUE && clock.getAsLong() >= entry.statsDue)
                entry.queued = queue.offer(uuid);
        }
    }
    /** Queue player stats for rendering without ever waiting on the render thread. */
    String nametagStats(UUID uuid) {
        if (uuid == null || uuid.version() != 4) return "§8NICK";
        Entry entry;
        synchronized (cache) {
            if (closed) return null;
            entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            long now = clock.getAsLong(); entry.seen = now; entry.alertWanted = true;
            if (!entry.queued && now >= entry.statsDue && entry.statsDue != Long.MAX_VALUE)
                entry.queued = queue.offer(uuid);
            if (entry.stats != null && entry.stats.status == null) {
                String stars = entry.stats.fields.get(Category.STARS);
                String fkdr = entry.stats.fields.get(Category.FKDR);
                return stars == null || fkdr == null ? "§cERROR" : stars + " §8│ " + fkdr;
            }
            if (entry.stats != null && entry.stats.status != null) {
                String status = entry.stats.status.toUpperCase(Locale.ROOT);
                return status.contains("NICK") ? "§8NICK" : "§cERROR";
            }
            if (!entry.bw.equals("§8BW:…")) {
                if (entry.bw.toUpperCase(Locale.ROOT).contains("NICK")) return "§8NICK";
                if (entry.statsDue != 0) return "§cERROR";
            }
            return null; // Loading state is deliberately hidden.
        }
    }
    AlertStats alertStats(UUID uuid) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            if (entry == null || entry.stats == null || entry.stats.status != null) return null;
            ParsedStats stats = entry.stats;
            return new AlertStats(stats.stars, stats.finalKills, stats.finalDeaths, alertStars, alertFkdrHundredths);
        }
    }
    /** A credential-free status for explaining why a lobby alert has not appeared yet. */
    String alertState(UUID uuid) {
        // Hypixel gives nicked players a UUID that is not version 4 and NPCs a version-2 UUID. Neither is ever
        // requested from the API, so without this they would stay "pending" forever and a nick never be reported.
        if (uuid != null && uuid.version() == 2) return "npc";
        if (uuid != null && uuid.version() != 4) return "nick_or_unavailable";
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            if (entry == null || entry.statsDue == 0 || entry.queued || entry.pendingRequests > 0) return "pending";
            if (entry.stats != null && entry.stats.status == null) return "ready";
            if (entry.stats != null && entry.stats.status != null) {
                String result = entry.stats.status.toUpperCase(Locale.ROOT);
                if (result.contains("NICK")) return "nick_or_unavailable";
                if (result.contains("AUTH")) return "api_auth_error";
                if (result.contains("KEY")) return "api_key_missing";
                if (result.contains("LIMIT")) return "api_rate_limited";
                if (result.contains("NET")) return "api_network_error";
                if (result.contains("HTTP")) return "api_http_error";
                if (result.contains("?")) return "api_response_error";
            }
            String status = entry.bw == null ? "" : entry.bw.toUpperCase(Locale.ROOT);
            if (status.contains("AUTH")) return "api_auth_error";
            if (status.contains("KEY")) return "api_key_missing";
            if (status.contains("LIMIT")) return "api_rate_limited";
            if (status.contains("NICK")) return "nick_or_unavailable";
            if (status.contains("NET")) return "api_network_error";
            if (status.contains("HTTP")) return "api_http_error";
            if (status.contains("?")) return "api_response_error";
            return "pending";
        }
    }
    /** Java 8 compatible value class (shared with the Forge 1.8.9 mod). */
    static final class AlertStats {
        final long stars, finalKills, finalDeaths, starsAbove, fkdrHundredthsAbove;
        AlertStats(long stars, long finalKills, long finalDeaths) {
            this(stars, finalKills, finalDeaths, DEFAULT_ALERT_STARS, DEFAULT_ALERT_FKDR_HUNDREDTHS);
        }
        AlertStats(long stars, long finalKills, long finalDeaths, long starsAbove, long fkdrHundredthsAbove) {
            this.stars = stars; this.finalKills = finalKills; this.finalDeaths = finalDeaths;
            this.starsAbove = starsAbove; this.fkdrHundredthsAbove = fkdrHundredthsAbove;
        }
        long stars() { return stars; }
        long finalKills() { return finalKills; }
        long finalDeaths() { return finalDeaths; }
        boolean qualifies() {
            // finals / deaths > threshold, compared exactly as finals * 100 > deaths * (threshold * 100).
            return stars > starsAbove || java.math.BigInteger.valueOf(finalKills).multiply(java.math.BigInteger.valueOf(100))
                .compareTo(java.math.BigInteger.valueOf(finalDeaths).multiply(java.math.BigInteger.valueOf(fkdrHundredthsAbove))) > 0;
        }
        String fkdr() { return ratio(finalKills, finalDeaths); }
        /** "FKDR/[stars✫]" in exactly the Tab list's colours: FKDR colour steps and the prestige colours. */
        String coloredText() { return fkdrColor(finalKills, finalDeaths) + fkdr() + "§7/" + Prestige.format(stars); }
    }
    /** Where worker events go: agent.log in the Badlion agent, the Forge log in the mod. Values never include keys. */
    static volatile java.util.function.Consumer<String> logger;
    private static void log(String message) { java.util.function.Consumer<String> target = logger; if (target != null) target.accept(message); }
    private static String urlEncode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }
    DisplaySettings displaySettings() { return display; }
    /** Cells carry values only; category labels are rendered once in the table header. */
    String[] tableCells(UUID uuid, List<Category> columns) {
        synchronized (cache) {
            String[] cells = new String[columns.size()];
            if (uuid == null || uuid.version() != 4) { Arrays.fill(cells, "§8—"); return cells; }
            suffix(uuid); // Queue the same bounded, asynchronous requests used by the legacy display.
            Entry entry = cache.get(uuid);
            for (int i = 0; i < columns.size(); i++) {
                Category c = columns.get(i);
                if (entry == null) cells[i] = "§8…";
                else if (c == Category.BLACKLIST) cells[i] = entry.blacklist.trim().replace("U:", "").replace("[", "").replace("]", "");
                else if (entry.stats != null && entry.stats.status == null) {
                    String value = entry.stats.fields.getOrDefault(c, "§8—");
                    int unit = value.indexOf(' ');
                    cells[i] = unit < 0 ? value : value.substring(0, unit);
                } else cells[i] = (entry.stats == null ? entry.bw : entry.stats.status).replace("BW:", "");
            }
            return cells;
        }
    }
    void applyDisplaySettings(DisplaySettings selection) {
        synchronized (cache) {
            display = selection;
            for (Entry entry : cache.values()) if (entry.stats != null)
                entry.bw = entry.stats.format(selection);
        }
    }
    void pump() {
        if (closed) return;
        reloadCredentials();
        UUID uuid = queue.poll();
        if (uuid == null || closed) return;
        Entry entry;
        synchronized (cache) { entry = cache.get(uuid); }
        if (entry == null) return;
        processPlayer(uuid, entry);
        synchronized (cache) { entry.queued = false; }
    }
    private void dispatch() {
        if (closed) return;
        long now = clock.getAsLong();
        if (now >= nextCredentialCheck) { reloadCredentials(); nextCredentialCheck = now + 1000; }
        // Up to 8 players per tick, so a full lobby is requested at once and each provider paces itself.
        for (int i = 0; i < 8 && hypixelRequests.getQueue().remainingCapacity() > 0; i++) {
            UUID uuid = queue.poll();
            if (uuid == null) return;
            Entry entry;
            boolean stats, tags;
            synchronized (cache) {
                entry = cache.get(uuid);
                if (entry == null) continue;
                now = clock.getAsLong();
                boolean recent = now - entry.seen <= 15000;
                stats = recent && (display.anyStats() || entry.alertWanted) && now >= entry.statsDue;
                // Tags wait for a free Urchin slot; the player is queued again by the next Tab render.
                tags = recent && display.enabled(Category.BLACKLIST) && now >= entry.blacklistDue
                    && urchinRequests.getQueue().remainingCapacity() > 0;
                int count = (stats ? 1 : 0) + (tags ? 1 : 0);
                if (count == 0) { entry.queued = false; continue; }
                entry.pendingRequests = count;
            }
            if (stats) submitRequest(uuid, entry, true);
            if (tags) submitRequest(uuid, entry, false);
        }
    }
    private void submitRequest(UUID uuid, Entry entry, boolean stats) {
        try {
            (stats ? hypixelRequests : urchinRequests).execute(() -> {
                try {
                    if (stats) fetchStats(uuid, entry);
                    else fetchUrchin(uuid, entry);
                } finally {
                    synchronized (cache) {
                        if (--entry.pendingRequests <= 0) entry.queued = false;
                    }
                }
            });
        } catch (RejectedExecutionException rejected) {
            synchronized (cache) { entry.pendingRequests = 0; entry.queued = false; }
        }
    }
    private void processPlayer(UUID uuid, Entry entry) {
        if (closed || clock.getAsLong() - entry.seen > 15000) return;
        if ((display.anyStats() || entry.alertWanted) && clock.getAsLong() >= entry.statsDue) fetchStats(uuid, entry);
        if (!closed && display.enabled(Category.BLACKLIST) && clock.getAsLong() >= entry.blacklistDue) fetchUrchin(uuid, entry);
    }
    private void fetchStats(UUID uuid, Entry entry) {
        long now = clock.getAsLong();
        if (closed || now - entry.seen > 15000 || (!display.anyStats() && !entry.alertWanted) || now < entry.statsDue) return;
        String key = hypixelKey, selectedMode = mode;
        if (key.isEmpty()) { statsStatus(entry, "§8BW:KEY"); entry.statsDue = Long.MAX_VALUE; return; }
        if (hypixel.invalidKey) { statsStatus(entry, "§cBW:AUTH"); entry.statsDue = Long.MAX_VALUE; return; }
        if (now < hypixel.until) { statsStatus(entry, "§eBW:LIMIT"); entry.statsDue = hypixel.until; return; }
        try {
            if (!awaitPermit(hypixel, 250)) return;
            Reply r = transport.fetch("https://api.hypixel.net/v2/player?uuid=" + uuid.toString().replace("-", ""), "API-Key", key);
            if (closed) return;
            long completed = clock.getAsLong(); updateGate(hypixel, r, completed);
            if (!key.equals(hypixelKey)) return;
            synchronized (cache) {
                entry.stats = r.code == 200 ? parseValues(r.body, selectedMode) : null;
                entry.bw = entry.stats != null ? entry.stats.format(display) : "§eBW:" + label(r.code);
            }
            entry.statsDue = nextDue(r, entry.stats != null && entry.stats.status == null, hypixel, completed);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!closed) { statsStatus(entry, "§eBW:?"); entry.statsDue = clock.getAsLong() + 60000; log("Hypixel worker: " + e.getClass().getSimpleName()); }
        }
    }
    private void fetchUrchin(UUID uuid, Entry entry) {
        long now = clock.getAsLong();
        if (closed || now - entry.seen > 15000 || !display.enabled(Category.BLACKLIST) || now < entry.blacklistDue) return;
        String key = urchinKey;
        if (key.isEmpty()) { entry.blacklist = " §8U:KEY"; entry.blacklistDue = Long.MAX_VALUE; return; }
        if (urchin.invalidKey) { entry.blacklist = " §cU:AUTH"; entry.blacklistDue = Long.MAX_VALUE; return; }
        if (now < urchin.until) { entry.blacklist = " §eU:LIMIT"; entry.blacklistDue = urchin.until; return; }
        try {
            if (!awaitPermit(urchin, 1000)) return;
            String address = "https://urchin.ws/player/" + uuid + "?key=" + urlEncode(key) + "&sources=GAME";
            Reply r = transport.fetch(address, "", "");
            if (closed) return;
            long completed = clock.getAsLong(); updateGate(urchin, r, completed);
            if (!key.equals(urchinKey)) return;
            entry.blacklist = r.code == 200 ? parseUrchinTags(r.body) : r.code == 404 ? " §8U:–" : " §eU:" + label(r.code);
            long cacheMillis = r.code == 200 || r.code == 404 ? 300000 : 60000;
            entry.blacklistDue = urchin.invalidKey ? Long.MAX_VALUE : Math.max(completed + cacheMillis, urchin.until);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!closed) { entry.blacklist = " §eU:?"; entry.blacklistDue = clock.getAsLong() + 60000; log("Urchin worker: " + e.getClass().getSimpleName()); }
        }
    }
    private boolean awaitPermit(Gate gate, long fallbackMillis) throws InterruptedException {
        if (!scheduled) return true;
        synchronized (gate) {
            while (!closed && !gate.invalidKey) {
                long now = clock.getAsLong();
                long ready = Math.max(gate.until, gate.nextRequestAt);
                if (now >= ready) {
                    gate.nextRequestAt = now + spacing(gate, now, fallbackMillis);
                    // Local estimate for parallel requests; the next reply's header corrects it.
                    if (gate.remaining > 0) gate.remaining--;
                    return true;
                }
                gate.wait(Math.max(1, ready - now));
            }
        }
        return false;
    }
    /**
     * Requests go out immediately while the provider reports plenty of quota left; the last ones are spread
     * evenly until its window resets, so the limit is never hit. Without quota headers: a fixed interval.
     */
    static long spacing(Gate gate, long now, long fallbackMillis) {
        if (gate.remaining < 0) return fallbackMillis;
        if (gate.remaining > QUOTA_RESERVE) return 0;
        long window = Math.max(0, gate.resetAt - now);
        return Math.max(fallbackMillis, window / Math.max(1, gate.remaining));
    }
    /** Runs only on the API worker, so old requests finish before credentials and gates change. */
    private void reloadCredentials() {
        try {
            Properties p = DisplaySettings.read(settingsRoot);
            String newHypixel = p.getProperty("hypixelKey", "").trim();
            String newUrchin = p.getProperty("urchinKey", "").trim();
            String newMode = validMode(p.getProperty("mode", "overall"));
            applyAlertThresholds(p); // takes effect with the next alert check, no stats reload needed
            boolean hypixelChanged = !newHypixel.equals(hypixelKey), urchinChanged = !newUrchin.equals(urchinKey);
            boolean modeChanged = !newMode.equals(mode);
            if (!hypixelChanged && !urchinChanged && !modeChanged) return;
            synchronized (cache) {
                hypixelKey = newHypixel; urchinKey = newUrchin; mode = newMode;
                // A display/mode change must not defeat a provider's rate limit or invalid-key gate.
                if (hypixelChanged) synchronized (hypixel) { hypixel.invalidKey = false; hypixel.until = 0; hypixel.notifyAll(); }
                if (urchinChanged) synchronized (urchin) { urchin.invalidKey = false; urchin.until = 0; urchin.notifyAll(); }
                for (Entry entry : cache.values()) {
                    if (hypixelChanged || modeChanged) { entry.stats = null; entry.bw = "§8BW:…"; entry.statsDue = 0; }
                    if (urchinChanged) { entry.blacklist = " §8U:…"; entry.blacklistDue = 0; }
                }
            }
            log("API settings reloaded (values omitted)");
        } catch (IOException | RuntimeException ignored) { /* Retain working credentials if a file read fails. */ }
    }
    /** Start of every StatsRader chat line, so it is clear the message is local and comes from StatsRader. */
    static final String CHAT_PREFIX = "§8[§aStatsRader§8] ";
    /**
     * The colour a player's name has in the Tab list: the last colour code of the team prefix, else the colour
     * named by the team (Hypixel's "Red", "Blue", …), else white.
     */
    static String teamColor(String registeredName, String prefix) {
        String code = null;
        if (prefix != null) for (int i = 0; i + 1 < prefix.length(); i++)
            if (prefix.charAt(i) == '§' && "0123456789abcdef".indexOf(Character.toLowerCase(prefix.charAt(i + 1))) >= 0)
                code = "§" + Character.toLowerCase(prefix.charAt(i + 1));
        if (code != null) return code;
        String name = registeredName == null ? "" : registeredName.toLowerCase(Locale.ROOT);
        String[] colors = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};
        String[] codes = {"§c", "§9", "§a", "§e", "§b", "§f", "§d", "§7"};
        for (int i = 0; i < colors.length; i++) if (name.contains(colors[i])) return codes[i];
        return "§f";
    }
    /** Presets the in-game /config steps through; FKDR in hundredths. */
    static final long[] ALERT_STAR_STEPS = {100, 200, 300, 400, 500, 750, 1000, 1500};
    static final long[] ALERT_FKDR_STEPS = {100, 200, 300, 400, 500, 600, 800, 1000};
    /** The next preset above the current value, back to the first after the last. */
    static long nextStep(long[] steps, long current) {
        for (long step : steps) if (step > current) return step;
        return steps[0];
    }
    static String formatFkdr(long hundredths) {
        return java.math.BigDecimal.valueOf(hundredths, 2).stripTrailingZeros().toPlainString();
    }
    String alertStarsLabel() { return "Alert above stars: §e" + alertStars; }
    String alertFkdrLabel() { return "Alert above FKDR: §e" + formatFkdr(alertFkdrHundredths); }
    /** /config button: step the star (true) or FKDR (false) limit to the next preset, save it and apply it at once. */
    void cycleAlertThreshold(boolean stars) throws IOException {
        if (stars) {
            final long next = nextStep(ALERT_STAR_STEPS, alertStars);
            DisplaySettings.update(settingsRoot, p -> p.setProperty("alertStars", Long.toString(next)));
            alertStars = next;
        } else {
            final long next = nextStep(ALERT_FKDR_STEPS, alertFkdrHundredths);
            DisplaySettings.update(settingsRoot, p -> p.setProperty("alertFkdr", formatFkdr(next)));
            alertFkdrHundredths = next;
        }
    }
    private void applyAlertThresholds(Properties p) {
        alertStars = alertStars(p.getProperty("alertStars"));
        alertFkdrHundredths = alertFkdrHundredths(p.getProperty("alertFkdr"));
    }
    /** Whole stars 0–100000; anything else falls back to the default. */
    static long alertStars(String value) {
        try {
            long stars = Long.parseLong(value == null ? "" : value.trim());
            return stars >= 0 && stars <= 100000 ? stars : DEFAULT_ALERT_STARS;
        } catch (NumberFormatException e) { return DEFAULT_ALERT_STARS; }
    }
    /** FKDR 0–1000 with up to two decimals ("5", "3.5", "2,25"), stored in hundredths; otherwise the default. */
    static long alertFkdrHundredths(String value) {
        try {
            java.math.BigDecimal fkdr = new java.math.BigDecimal(value == null ? "" : value.trim().replace(',', '.'));
            if (fkdr.signum() < 0 || fkdr.compareTo(java.math.BigDecimal.valueOf(1000)) > 0 || fkdr.scale() > 2) return DEFAULT_ALERT_FKDR_HUNDREDTHS;
            return fkdr.movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) { return DEFAULT_ALERT_FKDR_HUNDREDTHS; }
    }
    static String label(int code) {
        if (code == 401 || code == 403) return "AUTH";
        if (code == 429) return "LIMIT";
        if (code == 0) return "NET";
        return "HTTP" + code;
    }
    private void statsStatus(Entry entry, String message) {
        synchronized (cache) { entry.stats = null; entry.bw = message; }
    }
    static void updateGate(Gate gate, Reply r) {
        updateGate(gate, r, System.currentTimeMillis());
    }
    static void updateGate(Gate gate, Reply r, long now) {
        synchronized (gate) {
            if (r.code == 401 || r.code == 403) gate.invalidKey = true;
            if (r.code == 429 || "0".equals(r.remaining)) {
                long seconds = 60;
                String delay = r.retryAfter.isEmpty() ? r.reset : r.retryAfter;
                try { seconds = Math.max(1, Long.parseLong(delay)); }
                catch (NumberFormatException ignored) {
                    try { seconds = Math.max(1, (java.time.ZonedDateTime.parse(delay, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now + 999) / 1000); }
                    catch (java.time.DateTimeException alsoIgnored) { }
                }
                gate.until = now + Math.min(seconds, 86400) * 1000;
            }
            // Quota left and seconds until the window resets (Hypixel's RateLimit-* headers).
            try { if (!r.remaining.isEmpty()) gate.remaining = Math.max(0, Integer.parseInt(r.remaining.trim())); } catch (NumberFormatException ignored) { }
            try { if (!r.reset.isEmpty()) gate.resetAt = now + Math.max(0, Long.parseLong(r.reset.trim())) * 1000; } catch (NumberFormatException ignored) { }
            gate.notifyAll();
        }
    }
    private static long nextDue(Reply r, boolean valid, Gate gate, long now) {
        if (gate.invalidKey) return Long.MAX_VALUE;
        return Math.max(now + (r.code == 200 && valid ? 300000 : 60000), gate.until);
    }
    static final class Reply {
        final int code; final String body, remaining, reset, retryAfter;
        Reply(int code, String body, String remaining, String reset, String retryAfter) {
            this.code = code; this.body = body; this.remaining = remaining; this.reset = reset; this.retryAfter = retryAfter;
        }
        int code() { return code; }
        String body() { return body; }
        String remaining() { return remaining; }
        String reset() { return reset; }
        String retryAfter() { return retryAfter; }
    }
    private Reply fetch(String address, String header, String key) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(address).toURL().openConnection();
            synchronized (connections) {
                if (closed) return new Reply(0, "", "", "", "");
                connections.add(conn);
            }
            conn.setConnectTimeout(5000); conn.setReadTimeout(5000); conn.setInstanceFollowRedirects(false);
            if (!header.isEmpty()) conn.setRequestProperty(header, key);
            conn.setRequestProperty("User-Agent", "StatsRader/0.4");
            conn.setRequestProperty("Accept", "application/json");
            int code = conn.getResponseCode();
            String body = "";
            if (code == 200) {
                try (InputStream stream = conn.getInputStream()) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192]; long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    int count;
                    while ((count = stream.read(chunk)) != -1) {
                        if (closed || System.nanoTime() > deadline || buffer.size() + count > 2 * 1024 * 1024) return new Reply(0, "", "", "", "");
                        buffer.write(chunk, 0, count);
                    }
                    body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            return new Reply(code, body, header(conn, "RateLimit-Remaining"), header(conn, "RateLimit-Reset"), header(conn, "Retry-After"));
        } catch (IOException | RuntimeException e) { return new Reply(0, "", "", "", ""); }
        finally { if (conn != null) { connections.remove(conn); conn.disconnect(); } }
    }
    private static String header(HttpURLConnection connection, String name) {
        String value = connection.getHeaderField(name); return value == null ? "" : value;
    }
    public static String parseBedwars(String json, String mode, boolean showWins) {
        DisplaySettings settings = DisplaySettings.defaults();
        if (!showWins) settings = settings.toggle(Category.WINS);
        return parseBedwars(json, mode, settings);
    }
    public static String parseBedwars(String json, String mode, DisplaySettings settings) {
        if (!settings.anyStats()) return "";
        return parseValues(json, mode).format(settings);
    }
    /** Store only formatted counters, not complete Hypixel profiles, in the cache. */
    private static final class ParsedStats {
        final Map<Category, String> fields; final String status; final long stars, finalKills, finalDeaths;
        ParsedStats(Map<Category, String> fields, String status, long stars, long finalKills, long finalDeaths) {
            this.fields = fields; this.status = status; this.stars = stars; this.finalKills = finalKills; this.finalDeaths = finalDeaths;
        }
        String format(DisplaySettings settings) {
            if (!settings.anyStats()) return "";
            if (status != null) return status;
            List<String> visible = new ArrayList<>();
            for (Category c : Category.values()) if (settings.enabled(c) && fields.containsKey(c)) visible.add(fields.get(c));
            return String.join(" ", visible);
        }
    }
    private static ParsedStats unavailable(String message) { return new ParsedStats(Collections.emptyMap(), message, 0, 0, 0); }
    private static ParsedStats parseValues(String json, String mode) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!success(root)) return unavailable("§eBW:?");
            if (!root.has("player") || root.get("player").isJsonNull()) return unavailable("§8BW:NICK/?");
            JsonObject player = root.getAsJsonObject("player");
            JsonObject bw = object(object(player, "stats"), "Bedwars");
            String prefix = validMode(mode).equals("overall") ? "" : validMode(mode) + "_";
            long kills = number(bw, prefix + "final_kills_bedwars");
            long deaths = number(bw, prefix + "final_deaths_bedwars");
            long wins = number(bw, prefix + "wins_bedwars");
            long losses = number(bw, prefix + "losses_bedwars");
            long bedsBroken = number(bw, prefix + "beds_broken_bedwars");
            long bedsLost = number(bw, prefix + "beds_lost_bedwars");
            long normalKills = number(bw, prefix + "kills_bedwars");
            long normalDeaths = number(bw, prefix + "deaths_bedwars");
            JsonObject achievements = object(player, "achievements");
            long stars = achievements.has("bedwars_level") ? number(achievements, "bedwars_level") : level(number(bw, "Experience"));
            String color = fkdrColor(kills, deaths);
            Map<Category, String> fields = new EnumMap<>(Category.class);
            fields.put(Category.STARS, Prestige.format(stars));
            fields.put(Category.FKDR, color + ratio(kills, deaths) + " FKDR");
            fields.put(Category.WINS, countColor(Category.WINS, wins) + compact(wins) + " W");
            fields.put(Category.WLR, wlrColor(wins, losses) + ratio(wins, losses) + " WLR");
            fields.put(Category.FINAL_KILLS, "§b" + compact(kills) + " FK");
            fields.put(Category.FINAL_DEATHS, countColor(Category.FINAL_DEATHS, deaths) + compact(deaths) + " FD");
            fields.put(Category.BEDS_BROKEN, countColor(Category.BEDS_BROKEN, bedsBroken) + compact(bedsBroken) + " BB");
            fields.put(Category.BEDS_LOST, countColor(Category.BEDS_LOST, bedsLost) + compact(bedsLost) + " BLost");
            fields.put(Category.KDR, kdrColor(normalKills, normalDeaths) + ratio(normalKills, normalDeaths) + " KDR");
            fields.put(Category.BBLR, bblrColor(bedsBroken, bedsLost) + ratio(bedsBroken, bedsLost) + " BBLR");
            return new ParsedStats(Collections.unmodifiableMap(new LinkedHashMap<>(fields)), null, stars, kills, deaths);
        } catch (RuntimeException e) { return unavailable("§eBW:?"); }
    }
    /** Display only the category, never the free-form reason or reporting player's name. */
    public static String parseUrchinTags(String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!root.has("tags") || !root.get("tags").isJsonArray()) return " §eU:?";
            JsonArray tags = root.getAsJsonArray("tags");
            if (tags.isEmpty()) return " §8U:–";
            JsonElement first = tags.get(0);
            if (!first.isJsonObject()) return " §eU:?";
            JsonElement rawType = first.getAsJsonObject().get("type");
            if (rawType == null || !rawType.isJsonPrimitive() || !rawType.getAsJsonPrimitive().isString()) return " §eU:?";
            String type = rawType.getAsString().trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9_ -]", "");
            if (type.isEmpty()) return " §eU:?";
            String label;
            if (type.contains("CHEAT") || type.contains("HACK")) label = "CHEAT";
            else if (type.contains("SNIP")) label = "SNIPER";
            else if (type.contains("CAUTION")) label = "CAUTION";
            else if (type.contains("BOT")) label = "BOT";
            else if (type.contains("ALT") || type.contains("ACCOUNT")) label = "ALT";
            else if (type.contains("INFO")) label = "INFO";
            else label = "TAG";
            return " §c§l[U:" + label + "]§r";
        } catch (RuntimeException e) { return " §eU:?"; }
    }
    static JsonObject object(JsonObject parent, String key) {
        if (!parent.has(key)) return new JsonObject();
        if (!parent.get(key).isJsonObject()) throw new IllegalArgumentException("Invalid object field");
        return parent.getAsJsonObject(key);
    }
    private static boolean success(JsonObject root) {
        return root.has("success") && root.get("success").isJsonPrimitive() && root.getAsJsonPrimitive("success").isBoolean() && root.get("success").getAsBoolean();
    }
    static long number(JsonObject parent, String key) {
        if (!parent.has(key)) return 0;
        JsonElement value = parent.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Invalid numeric field");
        long number = value.getAsBigDecimal().longValueExact();
        if (number < 0) throw new IllegalArgumentException("Negative counter");
        return number;
    }
    static String compact(long n) { return n >= 10000 ? String.format(Locale.ROOT, "%.1fk", n / 1000d) : Long.toString(n); }
    static String countColor(Category category, long count) {
        long[] thresholds;
        switch (category) {
            case WINS: thresholds = WIN_COLORS; break;
            case FINAL_DEATHS: thresholds = FINAL_DEATH_COLORS; break;
            case BEDS_BROKEN: case BEDS_LOST: thresholds = BED_COLORS; break;
            default: throw new IllegalArgumentException("Unsupported count color category");
        }
        for (int tier = thresholds.length - 1; tier >= 0; tier--)
            if (count >= thresholds[tier]) return TIER_COLORS[tier];
        return "§7";
    }
    static String kdrColor(long kills, long deaths) {
        if (deaths == 0) return kills == 0 ? "§7" : "§5";
        int tenths = java.math.BigInteger.valueOf(kills).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(deaths)).min(java.math.BigInteger.valueOf(80)).intValue();
        if (tenths >= 80) return "§5";
        if (tenths >= 70) return "§d";
        if (tenths >= 60) return "§4";
        if (tenths >= 50) return "§c";
        if (tenths >= 40) return "§6";
        if (tenths >= 30) return "§e";
        if (tenths >= 20) return "§2";
        if (tenths >= 10) return "§a";
        if (tenths >= 5) return "§f";
        return "§7";
    }
    static String fkdrColor(long kills, long deaths) {
        // Integer thresholds use the exact ratio, without display rounding or floating-point drift.
        long ratio = deaths == 0 ? (kills == 0 ? 0 : Long.MAX_VALUE) : kills / deaths;
        if (ratio >= 100) return "§5";
        if (ratio >= 50) return "§d";
        if (ratio >= 30) return "§4";
        if (ratio >= 20) return "§c";
        if (ratio >= 10) return "§6";
        if (ratio >= 7) return "§e";
        if (ratio >= 5) return "§2";
        if (ratio >= 3) return "§a";
        if (ratio >= 1) return "§f";
        return "§7";
    }
    static String wlrColor(long wins, long losses) {
        if (losses == 0) return wins == 0 ? "§7" : "§5";
        // Compare exact tenths without floating-point rounding or overflowing long counters.
        int tenths = java.math.BigInteger.valueOf(wins).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(losses)).min(java.math.BigInteger.valueOf(300)).intValue();
        if (tenths >= 300) return "§5";
        if (tenths >= 150) return "§d";
        if (tenths >= 90) return "§4";
        if (tenths >= 60) return "§c";
        if (tenths >= 30) return "§6";
        if (tenths >= 21) return "§e";
        if (tenths >= 15) return "§2";
        if (tenths >= 9) return "§a";
        if (tenths >= 3) return "§f";
        return "§7";
    }
    static String bblrColor(long broken, long lost) {
        if (lost == 0) return broken == 0 ? "§7" : "§5";
        int tenths = java.math.BigInteger.valueOf(broken).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(lost)).min(java.math.BigInteger.valueOf(200)).intValue();
        if (tenths >= 200) return "§5";
        if (tenths >= 100) return "§d";
        if (tenths >= 60) return "§4";
        if (tenths >= 40) return "§c";
        if (tenths >= 20) return "§6";
        if (tenths >= 14) return "§e";
        if (tenths >= 10) return "§2";
        if (tenths >= 6) return "§a";
        if (tenths >= 2) return "§f";
        return "§7";
    }
    static String ratio(long numerator, long denominator) {
        return denominator == 0 ? (numerator == 0 ? "0.00" : "∞") : String.format(Locale.ROOT, "%.2f", (double) numerator / denominator);
    }
    static long level(long xp) {
        long level = (xp / 487000) * 100; xp %= 487000;
        for (long cost : new long[] {500, 1000, 2000, 3500}) { if (xp < cost) return level; xp -= cost; level++; }
        return level + xp / 5000;
    }
    public void close() {
        closed = true; worker.shutdownNow(); hypixelRequests.shutdownNow(); urchinRequests.shutdownNow(); queue.clear();
        synchronized (hypixel) { hypixel.notifyAll(); }
        synchronized (urchin) { urchin.notifyAll(); }
        synchronized (connections) { for (HttpURLConnection connection : connections) connection.disconnect(); connections.clear(); }
        synchronized (cache) { cache.clear(); }
    }
}
