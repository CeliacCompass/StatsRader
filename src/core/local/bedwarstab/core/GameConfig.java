package local.bedwarstab.core;

import java.lang.reflect.*;
import java.net.URLClassLoader;
import java.nio.file.Path;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;

final class GameConfig {
    private final StatsService service;
    private final Path dataRoot;
    private final URLClassLoader screens;
    private final Method minecraft, display;
    private final Field input;
    private final Method inputText;
    private final Constructor<?> screen;
    private final Field currentScreen, player;
    /** LWJGL Keyboard.isKeyDown / getKeyName; null when the game has no LWJGL keyboard (menu key unavailable). */
    private final Method keyDown, keyName;
    private volatile int menuKey;
    private boolean menuKeyWasDown, menuKeyFailed;
    private int backgroundOpacity, savedOpacity;
    private volatile boolean showNametagStats;
    private static final String READY = "§7Changes are applied and saved immediately";
    private String message = READY;
    GameConfig(ClassLoader game, Path projectRoot, Path dataRoot, StatsService service) throws Exception {
        this.service = service; this.dataRoot = dataRoot;
        backgroundOpacity = savedOpacity = DisplaySettings.backgroundOpacity(DisplaySettings.read(dataRoot));
        showNametagStats = Boolean.parseBoolean(DisplaySettings.read(dataRoot).getProperty("showNametagStats", "true"));
        Class<?> mc = Class.forName("ave", false, game);
        Class<?> gui = Class.forName("axu", false, game);
        Class<?> chat = Class.forName("awv", false, game);
        input = chat.getDeclaredField("a"); input.setAccessible(true);
        inputText = input.getType().getMethod("b");
        minecraft = mc.getMethod("A"); display = mc.getMethod("a", gui);
        currentScreen = mc.getField("m"); player = mc.getField("h");
        menuKey = DisplaySettings.menuKey(DisplaySettings.read(dataRoot));
        Method down = null, name = null;
        try {
            Class<?> keyboard = Class.forName("org.lwjgl.input.Keyboard", false, game);
            down = keyboard.getMethod("isKeyDown", int.class); name = keyboard.getMethod("getKeyName", int.class);
        } catch (ReflectiveOperationException | LinkageError e) { Agent.log("Menu key unavailable: " + e.getClass().getSimpleName()); }
        keyDown = down; keyName = name;
        local.bedwarstab.bridge.Bridge.menuKeyCode = menuKey;
        screens = new URLClassLoader(new java.net.URL[]{projectRoot.resolve("dist/screens.jar").toUri().toURL()}, game);
        try { screen = Class.forName("BedwarsTabConfigScreen", false, screens).getConstructor(); }
        catch (ReflectiveOperationException | LinkageError e) { screens.close(); throw e; }
    }
    static boolean isCommand(String text) {
        return text != null && (text.trim().equalsIgnoreCase("/config") || text.trim().equalsIgnoreCase("/bwconfig"));
    }
    interface Lookup { void run(Object minecraft, String typed, String name) throws ReflectiveOperationException; }
    /** Runs /statsbw; set by the agent once the chat output is ready. */
    volatile Lookup lookup;
    Class<?> uiClass(String name) throws ClassNotFoundException { return Class.forName(name, false, screens); }
    boolean chat(Object chatScreen, int key) {
        if (key != 28 && key != 156) return false;
        boolean recognized = false;
        try {
            String text = (String) inputText.invoke(input.get(chatScreen));
            String name = lookup == null ? null : StatsLookup.nameIn(text);
            recognized = name != null || isCommand(text);
            if (!recognized) return false;
            if (name != null) {
                Object mc = minecraft.invoke(null);
                display.invoke(mc, new Object[]{null}); // closes the chat like a sent message
                lookup.run(mc, text.trim(), name);
                return true;
            }
            display.invoke(minecraft.invoke(null), screen.newInstance());
            return true;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            Agent.log("Local command failed: " + e.getClass().getSimpleName());
            return recognized; // Never send a recognized local command on failure.
        }
    }
    /** -1 only reads, -2 also clears the last status message (a page was opened), other ids are the switches. */
    synchronized String[] action(int id) {
        if (id == -2) message = READY;
        if (id >= 0 && id < Category.values().length) {
            DisplaySettings next = service.displaySettings().toggle(Category.values()[id]);
            try {
                next.save(dataRoot); service.applyDisplaySettings(next);
                message = "§aSaved – Tab display updated";
            } catch (java.io.IOException e) {
                message = "§cSaving failed – selection unchanged";
                Agent.log("Config save failed: " + e.getClass().getSimpleName());
            }
        } else if (id == Category.values().length) {
            boolean next = !showNametagStats;
            try {
                DisplaySettings.update(dataRoot, p -> p.setProperty("showNametagStats", Boolean.toString(next)));
                showNametagStats = next;
                message = "§aNametag stats saved";
            } catch (java.io.IOException e) {
                message = "§cSaving failed – nametag setting unchanged";
                Agent.log("Nametag setting save failed: " + e.getClass().getSimpleName());
            }
        } else if (id > Category.values().length && id <= Category.values().length + StatsService.listCount()) {
            try { service.toggleList(id - Category.values().length - 1); message = "§aBlacklists saved"; }
            catch (java.io.IOException e) {
                message = "§cSaving failed – blacklists unchanged";
                Agent.log("Blacklist setting save failed: " + e.getClass().getSimpleName());
            }
        }
        // Categories, nametag stats, one switch per blacklist, status line.
        String[] labels = new String[Category.values().length + StatsService.listCount() + 2];
        for (int i = 0; i < StatsService.listCount(); i++) labels[Category.values().length + 1 + i] = service.listLabel(i);
        for (Category category : Category.values()) labels[category.ordinal()] = category.label + ": " +
            (service.displaySettings().enabled(category) ? "§aON" : "§cOFF");
        labels[Category.values().length] = "Nametag stats: " + (showNametagStats ? "§aON" : "§cOFF");
        labels[labels.length - 1] = message; return labels;
    }
    /**
     * Typed lobby alert limit from /config: which 0 = stars, 1 = FKDR. Null input only reads. Returns the limit
     * now in effect; the result of a change shows in the menu's status line.
     */
    synchronized String alert(int which, String input) {
        boolean stars = which == 0;
        if (input != null) {
            String current = stars ? service.alertStarsText() : service.alertFkdrText();
            try {
                if (input.trim().equals(current)) { /* unchanged: keep the status line */ }
                else if (service.setAlertThreshold(stars, input)) message = "§aLobby alert limit saved";
                else message = stars ? "§cStars: a whole number from 0 to 100000" : "§cFKDR: a number from 0 to 1000, e.g. 3.5";
            } catch (java.io.IOException e) {
                message = "§cSaving failed – alert limit unchanged";
                Agent.log("Alert limit save failed: " + e.getClass().getSimpleName());
            }
        }
        return stars ? service.alertStarsText() : service.alertFkdrText();
    }
    /** /config menu key: -1 reads the button label, 0 removes the key, 1..255 saves that LWJGL key code. */
    synchronized String menuKey(int action) {
        if (action >= 0 && action <= 255 && action != 1 && action != menuKey) {
            try {
                DisplaySettings.update(dataRoot, p -> {
                    if (action == 0) p.remove(DisplaySettings.MENU_KEY); else p.setProperty(DisplaySettings.MENU_KEY, Integer.toString(action));
                });
                menuKey = action; local.bedwarstab.bridge.Bridge.menuKeyCode = action;
                menuKeyWasDown = true; // the key that was just chosen must be released before it opens the menu
                message = action == 0 ? "§aMenu key removed" : "§aMenu key saved – press " + keyName(action) + " in game to open this menu";
            } catch (java.io.IOException e) {
                message = "§cSaving failed – menu key unchanged";
                Agent.log("Menu key save failed: " + e.getClass().getSimpleName());
            }
        }
        return "Menu key: " + (menuKey == 0 ? "§7none" : "§e" + keyName(menuKey));
    }
    private String keyName(int code) {
        try {
            Object name = keyName == null ? null : keyName.invoke(null, code);
            if (name instanceof String && !((String) name).isEmpty()) return (String) name;
        } catch (ReflectiveOperationException | RuntimeException e) { /* fall back to the code */ }
        return "#" + code;
    }
    /** Every game tick: opens /config when the menu key goes down while playing (no other screen or chat open). */
    void tick(Object mc) {
        int key = menuKey;
        if (key == 0 || keyDown == null) { menuKeyWasDown = false; return; }
        try {
            boolean down = (Boolean) keyDown.invoke(null, key), pressed = down && !menuKeyWasDown;
            menuKeyWasDown = down;
            if (pressed && currentScreen.get(mc) == null && player.get(mc) != null) display.invoke(mc, screen.newInstance());
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            if (!menuKeyFailed) { menuKeyFailed = true; Agent.log("Menu key failed: " + e.getClass().getSimpleName()); }
        }
    }
    /** Typed key; null only reads. Returns the field's label, which never contains the value; null: not saved. */
    synchronized String credential(int which, String input) {
        if (which < 0 || which >= StatsService.credentialCount()) return null;
        if (input != null && !input.trim().isEmpty()) {
            try {
                String problem = service.saveCredential(which, input);
                if (problem != null) { message = "§c" + problem; return null; }
                message = service.credentialSaved(which);
            } catch (java.io.IOException e) {
                message = "§cSaving failed – keys unchanged";
                Agent.log("Key save failed: " + e.getClass().getSimpleName());
                return null;
            }
        }
        return service.credentialLabel(which);
    }
    /** Order of the Tab columns: step -1/1 moves a column, 0 only reads, a null column restores the original order. */
    String[] columns(String column, int step) {
        if (column == null || step != 0) synchronized (this) {
            try { if (service.moveColumn(column, step)) message = "§aColumn order saved"; }
            catch (java.io.IOException e) { message = "§cSaving failed – order unchanged"; Agent.log("Column order save failed: " + e.getClass().getSimpleName()); }
        }
        return service.visibleColumns().toArray(new String[0]);
    }
    boolean nametagEnabled() { return showNametagStats; }
    synchronized int background(int action) {
        if (action >= 0 && action <= 100) backgroundOpacity = action;
        else if (action >= 1000 && action <= 1100) {
            int next = action - 1000;
            try {
                DisplaySettings.update(dataRoot, p -> p.setProperty(DisplaySettings.BACKGROUND_OPACITY, Integer.toString(next)));
                backgroundOpacity = savedOpacity = next;
                message = "§aBackground saved";
            } catch (java.io.IOException e) {
                backgroundOpacity = savedOpacity;
                message = "§cSaving failed – background reset";
                Agent.log("Background save failed: " + e.getClass().getSimpleName());
            }
        }
        return backgroundOpacity;
    }
    void close() { try { screens.close(); } catch (java.io.IOException ignored) { } }
}
