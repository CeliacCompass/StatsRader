package local.bedwarstab.core;

import java.lang.instrument.Instrumentation;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;
import local.bedwarstab.bridge.Bridge;
import local.bedwarstab.config.DataPaths;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.ServerHosts;
import local.bedwarstab.config.DisplaySettings.Category;

public final class Agent {
    private static TabTransformer transformer;
    private static ChatTransformer chatTransformer;
    private static TickTransformer tickTransformer;
    private static NameTagTransformer nameTagTransformer;
    private static AutoWho autoWho;
    private static RuntimeDiagnostics diagnostics;
    private static GameLoop gameLoop;
    private static GameConfig gameConfig;
    private static volatile StatsService service;
    private static Path root;
    private static Instrumentation inst;
    private static volatile ServerGuard serverGuard;
    private static final List<Class<?>> patched = new ArrayList<>();
    private static final Object logLock = new Object();
    static volatile String tabOutcome = "not_requested";
    static volatile String nametagOutcome = "not_seen";
    static int nameTagTransformerChanged() { return nameTagTransformer == null ? 0 : nameTagTransformer.changed.get(); }
    private static volatile WorldNameTags worldNameTags;
    /** Release folder name; matches the Build= line in VERSION.txt so a runtime file can be tied to an EXE. */
    static volatile String buildId = "unknown";
    static Map<String, String> nameTagClassStates() { return nameTagTransformer == null ? Map.of() : Map.copyOf(nameTagTransformer.classStates); }
    static String worldNameTagOutcome() { WorldNameTags w = worldNameTags; return w == null ? "unavailable" : w.outcome; }
    static String worldNameTagRenderer() { WorldNameTags w = worldNameTags; return w == null ? "unknown" : w.playerRenderer; }
    private static final ClassValue<Method> profileGetters = new ClassValue<>() {
        protected Method computeValue(Class<?> type) {
            for (Method method : type.getMethods()) {
                if (method.getParameterCount() == 0 && method.getReturnType().getName().equals("com.mojang.authlib.GameProfile")) return method;
            }
            throw new IllegalArgumentException("No GameProfile accessor");
        }
    };
    public static synchronized void run(String command, String directory, Instrumentation instrumentation) throws Exception {
        root = DataPaths.directory(); inst = instrumentation;
        Path release = Path.of(directory).getFileName();
        buildId = release == null ? "unknown" : release.toString();
        if (command.equals("detach")) { stop(); status("inactive", "Extension deactivated"); return; }
        if (transformer != null || chatTransformer != null || tickTransformer != null || nameTagTransformer != null || service != null || !patched.isEmpty()) stop();
        tabOutcome = "not_requested";
        try {
            if (!inst.isRetransformClassesSupported()) throw new IllegalStateException("This JVM does not allow class retransformation");
            StatsService.logger = Agent::log;
            service = new StatsService(root);
            ServerHosts hosts = ServerHosts.from(DisplaySettings.read(root));
            ClassLoader gameLoader = null;
            for (Class<?> type : inst.getAllLoadedClasses()) if (TabTransformer.target(type.getName().replace('.', '/'))) {
                gameLoader = type.getClassLoader(); break;
            }
            if (gameLoader == null) throw new IllegalStateException("No Minecraft Tab class found");
            gameConfig = new GameConfig(gameLoader, Path.of(directory), root, service);
            autoWho = new AutoWho(gameLoader, hosts, service);
            transformer = new TabTransformer();
            chatTransformer = new ChatTransformer();
            tickTransformer = new TickTransformer();
            nameTagTransformer = new NameTagTransformer();
            inst.addTransformer(transformer, true);
            inst.addTransformer(chatTransformer, true);
            inst.addTransformer(tickTransformer, true);
            inst.addTransformer(nameTagTransformer, true);
            for (Class<?> type : inst.getAllLoadedClasses()) {
                if (TabTransformer.target(type.getName().replace('.', '/')) && inst.isModifiableClass(type)) {
                    serverGuard = new ServerGuard(type.getClassLoader(), hosts);
                    patched.add(type);
                    inst.retransformClasses(type);
                }
                if (ChatTransformer.target(type.getName().replace('.', '/')) && inst.isModifiableClass(type)) {
                    patched.add(type); inst.retransformClasses(type);
                }
                if (TickTransformer.target(type.getName()) && inst.isModifiableClass(type)) {
                    patched.add(type); inst.retransformClasses(type);
                }
                if (NameTagTransformer.target(type.getName().replace('.', '/')) && inst.isModifiableClass(type)) {
                    patched.add(type); inst.retransformClasses(type);
                }
            }
            if (transformer.changed.get() == 0) throw new IllegalStateException("No compatible Minecraft 1.8.9 Tab class found");
            if (chatTransformer.changed.get() == 0) throw new IllegalStateException("No compatible chat class for /config found");
            if (tickTransformer.changed.get() == 0) throw new IllegalStateException("No compatible game tick for auto /who found");
            if (nameTagTransformer.changed.get() == 0) log("Optional nametag renderer hook not available; Tab, chat and /config stay active");
            Bridge.decorator = Agent::decorate;
            Bridge.tableHandler = Agent::table;
            Bridge.configHandler = gameConfig::action;
            Bridge.backgroundHandler = gameConfig::background;
            Bridge.chatHandler = gameConfig::chat;
            Bridge.alertHandler = gameConfig::alert;
            Bridge.credentialHandler = gameConfig::credential;
            // The menu key is checked every tick as well; a failing auto /who never blocks it.
            AutoWho who = autoWho; GameConfig config = gameConfig;
            Bridge.tickHandler = minecraft -> { try { who.tick(minecraft); } finally { config.tick(minecraft); } };
            Bridge.menuKeyHandler = gameConfig::menuKey;
            Bridge.nametagHandler = Agent::nametag;
            try {
                worldNameTags = new WorldNameTags(gameLoader);
                WorldNameTags world = worldNameTags;
                Bridge.worldNametagHandler = world::render;
            } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
                worldNameTags = null;
                log("World-pass nametag renderer unavailable: " + e.getClass().getSimpleName());
            }
            gameLoop = new GameLoop(gameLoader, gameConfig); gameLoop.start();
            diagnostics = new RuntimeDiagnostics(inst, gameLoader, root, gameLoop, autoWho); diagnostics.start();
            status("installed", "Hooks installed; actual calls are recorded in runtime-<PID>.properties");
            log("Hooks installed; transformed classes=" + patched.size() + "; runtime callbacks not yet verified");
            log("Nametag hooks: " + nameTagTransformer.classStates + "; world pass " + (worldNameTags == null ? "unavailable" : "ready"));
        } catch (Exception | LinkageError e) {
            try { stop(); } catch (Exception | LinkageError cleanup) { e.addSuppressed(cleanup); }
            status("error", e.getClass().getSimpleName() + ": " + e.getMessage());
            log("Activation failed: " + e.getClass().getSimpleName() + ": " + e.getMessage()); throw e;
        }
    }
    private static String decorate(String original, Object info) {
        try {
            if (serverGuard == null || !serverGuard.isHypixel()) { tabOutcome = "server_not_allowed"; return original; }
            Object profile = profileGetters.get(info.getClass()).invoke(info);
            UUID uuid = (UUID) profile.getClass().getMethod("getId").invoke(profile);
            if (uuid == null) { tabOutcome = "missing_uuid"; return original; }
            StatsService current = service;
            if (current == null) { tabOutcome = "service_inactive"; return original; }
            if (!current.displaySettings().any()) { tabOutcome = "all_categories_hidden"; return original; }
            if (uuid.version() != 4) { tabOutcome = "nick_or_npc"; return original + " §8[NICK/NPC]"; }
            String suffix = current.suffix(uuid);
            tabOutcome = suffix.isEmpty() ? "empty_suffix" : "suffix_added";
            return original + suffix;
        } catch (ReflectiveOperationException | RuntimeException e) { tabOutcome = "profile_error:" + e.getClass().getSimpleName(); return original; }
    }
    private static String nametag(Object[] args) {
        if (args == null || args.length != 7) { nametagOutcome = "bad_arguments"; return null; }
        return statsLine(args[1]);
    }
    private static String statsLine(Object entity) {
        try {
            if (serverGuard == null || !serverGuard.isHypixel()) { nametagOutcome = "server_blocked"; return null; }
            GameConfig config = gameConfig; StatsService current = service;
            if (config == null || current == null) { nametagOutcome = "inactive"; return null; }
            if (!config.nametagEnabled()) { nametagOutcome = "disabled"; return null; }
            boolean player = false;
            for (Class<?> type = entity.getClass(); type != null; type = type.getSuperclass())
                if (type.getName().equals("bet") || type.getName().equals("net.minecraft.entity.player.EntityPlayer")) { player = true; break; }
            if (!player) { nametagOutcome = "not_player:" + entity.getClass().getName(); return null; }
            UUID uuid = null;
            for (String method : new String[]{"aK", "getUniqueID", "func_110124_au"}) try {
                uuid = (UUID) entity.getClass().getMethod(method).invoke(entity); break;
            } catch (NoSuchMethodException ignored) { }
            // Hypixel NPCs use version-2 UUIDs; they get no stats line instead of a misleading NICK label.
            if (uuid != null && uuid.version() == 2) { nametagOutcome = "npc"; return null; }
            String line = current.nametagStats(uuid);
            nametagOutcome = line == null ? "stats_pending" : line.contains("NICK") ? "nick" : line.contains("ERROR") ? "api_error" : "stats_ready";
            return line;
        } catch (ReflectiveOperationException | RuntimeException e) {
            nametagOutcome = "callback_error:" + e.getClass().getSimpleName();
            log("Nametag stats callback failed: " + e.getClass().getSimpleName()); return "§cERROR";
        }
    }
    private static String[][] table(Object[] players) {
        StatsService current = service;
        if (current == null || serverGuard == null || !serverGuard.isHypixel()) return null;
        DisplaySettings selection = current.displaySettings();
        if (!selection.any()) return null;
        List<Category> columns = new ArrayList<>();
        for (Category c : new Category[]{Category.FKDR, Category.BBLR, Category.WLR, Category.WINS,
            Category.FINAL_KILLS, Category.FINAL_DEATHS, Category.BEDS_BROKEN, Category.BEDS_LOST, Category.KDR})
            if (selection.enabled(c)) columns.add(c);
        if (selection.enabled(Category.BLACKLIST)) columns.add(Category.BLACKLIST);
        String[][] table = new String[players.length + 1][columns.size() + 2];
        table[0][0] = "Tag"; table[0][1] = "Name";
        for (int i = 0; i < columns.size(); i++) table[0][i + 2] = switch (columns.get(i)) {
            case WINS -> "Wins"; case FINAL_KILLS -> "Finals"; case FINAL_DEATHS -> "F. Deaths";
            case BEDS_BROKEN -> "Beds"; case BEDS_LOST -> "B. Lost"; case BLACKLIST -> "Blacklist";
            default -> columns.get(i).name();
        };
        List<Category> fetch = new ArrayList<>();
        if (selection.enabled(Category.STARS)) fetch.add(Category.STARS);
        fetch.addAll(columns);
        for (int r = 0; r < players.length; r++) {
            Arrays.fill(table[r + 1], "§8—");
            try {
                Object profile = profileGetters.get(players[r].getClass()).invoke(players[r]);
                UUID uuid = (UUID) profile.getClass().getMethod("getId").invoke(profile);
                if (uuid == null || uuid.version() != 4) { table[r + 1][0] = "§8NICK/NPC"; continue; }
                String[] values = current.tableCells(uuid, fetch);
                int offset = selection.enabled(Category.STARS) ? 1 : 0;
                if (offset != 0) table[r + 1][0] = values[0];
                for (int c = 0; c < columns.size(); c++) table[r + 1][c + 2] = values[c + offset];
            } catch (ReflectiveOperationException | RuntimeException ignored) { table[r + 1][0] = "§8?"; }
        }
        tabOutcome = "table_added";
        return table;
    }
    private static void stop() throws Exception {
        if (diagnostics != null) { diagnostics.close(); diagnostics = null; }
        if (gameLoop != null) { gameLoop.close(); gameLoop = null; }
        Bridge.decorator = null;
        Bridge.tableHandler = null;
        Bridge.chatHandler = null; Bridge.configHandler = null; Bridge.alertHandler = null; Bridge.credentialHandler = null;
        Bridge.backgroundHandler = null;
        Bridge.tickHandler = null;
        Bridge.menuKeyHandler = null; Bridge.menuKeyCode = 0;
        Bridge.nametagHandler = null;
        Bridge.worldNametagHandler = null;
        worldNameTags = null;
        Bridge.resetNametagDedup();
        if (autoWho != null) { autoWho.close(); autoWho = null; }
        if (gameConfig != null) { gameConfig.close(); gameConfig = null; }
        if (service != null) { service.close(); service = null; }
        if (chatTransformer != null) { inst.removeTransformer(chatTransformer); chatTransformer = null; }
        if (tickTransformer != null) { inst.removeTransformer(tickTransformer); tickTransformer = null; }
        if (nameTagTransformer != null) { inst.removeTransformer(nameTagTransformer); nameTagTransformer = null; }
        if (transformer != null) {
            inst.removeTransformer(transformer); transformer = null;
        }
        Exception failure = null;
        for (Iterator<Class<?>> iterator = patched.iterator(); iterator.hasNext();) {
            Class<?> type = iterator.next();
            try { inst.retransformClasses(type); iterator.remove(); }
            catch (Exception | LinkageError e) {
                if (failure == null) failure = new Exception("Hook could not be removed completely; restart the game", e);
                else failure.addSuppressed(e);
            }
        }
        serverGuard = null;
        if (failure != null) throw failure;
    }
    static void log(String message) {
        synchronized (logLock) {
        if (root == null) return;
        try {
            Files.createDirectories(root);
            Files.writeString(root.resolve("agent.log"), Instant.now() + " " + message + "\n",
                StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (Exception ignored) { }
        }
    }
    static void status(String state, String message) {
        try {
            Properties p = new Properties(); p.setProperty("state", state); p.setProperty("message", message);
            p.setProperty("pid", Long.toString(ProcessHandle.current().pid()));
            Files.createDirectories(root);
            try (var out = Files.newBufferedWriter(root.resolve("status.properties"))) { p.store(out, "Bedwars Tab status"); }
        } catch (Exception ignored) { }
    }
}
