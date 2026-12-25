package local.bedwarstab.forge;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Properties;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;
import local.bedwarstab.config.ServerHosts;
import local.bedwarstab.core.ModStats;

/**
 * Settings shared with the desktop app: the same settings.properties in %LOCALAPPDATA%\BedwarsTab, so keys and
 * choices made in either place apply to both. Same /config behaviour as the Badlion version.
 */
final class ModSettings {
    private final Path root;
    private final ModStats stats;
    private volatile boolean nametagStats;
    private volatile int background, savedBackground;
    private volatile int menuKey;
    private volatile ServerHosts hosts;
    private static final String READY = "§7Changes are applied and saved immediately";
    private String message = READY;

    ModSettings(Path root, ModStats stats) throws IOException {
        this.root = root; this.stats = stats;
        Properties saved = DisplaySettings.read(root);
        nametagStats = Boolean.parseBoolean(saved.getProperty("showNametagStats", "true"));
        background = savedBackground = DisplaySettings.backgroundOpacity(saved);
        menuKey = DisplaySettings.menuKey(saved);
        hosts = ServerHosts.from(saved);
    }

    boolean nametagStats() { return nametagStats; }
    int background() { return background; }
    ServerHosts hosts() { return hosts; }

    /** Labels for every toggle plus a status line last; -1 only reads, -2 also clears the last message (a page was opened). */
    synchronized String[] action(int id) {
        if (id == -2) message = READY;
        Category[] categories = Category.values();
        if (id >= 0 && id < categories.length) {
            DisplaySettings next = stats.displaySettings().toggle(categories[id]);
            try { next.save(root); stats.applyDisplaySettings(next); message = "§aSaved – Tab display updated"; }
            catch (IOException e) { message = "§cSaving failed – selection unchanged"; }
        } else if (id == categories.length) {
            boolean next = !nametagStats;
            try { DisplaySettings.update(root, p -> p.setProperty("showNametagStats", Boolean.toString(next))); nametagStats = next; message = "§aNametag stats saved"; }
            catch (IOException e) { message = "§cSaving failed – nametag setting unchanged"; }
        } else if (id > categories.length && id <= categories.length + ModStats.listCount()) {
            try { stats.toggleList(id - categories.length - 1); message = "§aBlacklists saved"; }
            catch (IOException e) { message = "§cSaving failed – blacklists unchanged"; }
        }
        // Categories, nametag stats, one switch per blacklist, status line.
        String[] labels = new String[categories.length + ModStats.listCount() + 2];
        for (int i = 0; i < ModStats.listCount(); i++) labels[categories.length + 1 + i] = stats.listLabel(i);
        for (Category category : categories)
            labels[category.ordinal()] = category.label + ": " + (stats.displaySettings().enabled(category) ? "§aON" : "§cOFF");
        labels[categories.length] = "Nametag stats: " + (nametagStats ? "§aON" : "§cOFF");
        labels[labels.length - 1] = message;
        return labels;
    }

    /** Typed lobby alert limit (which 0 = stars, 1 = FKDR); null only reads. Returns the limit now in effect. */
    synchronized String alert(int which, String input) {
        boolean stars = which == 0;
        if (input != null && !input.trim().equals(stats.alertText(stars))) {
            try {
                if (stats.setAlertThreshold(stars, input)) message = "§aLobby alert limit saved";
                else message = stars ? "§cStars: a whole number from 0 to 100000" : "§cFKDR: a number from 0 to 1000, e.g. 3.5";
            } catch (IOException e) { message = "§cSaving failed – alert limit unchanged"; }
        }
        return stats.alertText(stars);
    }

    /** Order of the Tab columns: step -1/1 moves a column, 0 only reads, a null column restores the original order. */
    String[] columns(String column, int step) {
        if (column == null || step != 0) synchronized (this) {
            try { if (stats.moveColumn(column, step)) message = "§aColumn order saved"; }
            catch (IOException e) { message = "§cSaving failed – order unchanged"; }
        }
        return stats.visibleColumns().toArray(new String[0]);
    }

    /** Typed key (0 = Hypixel, then the blacklists); null only reads. Returns the label, never the value; null: not saved. */
    synchronized String credential(int which, String input) {
        if (which < 0 || which >= ModStats.credentialCount()) return null;
        if (input != null && !input.trim().isEmpty()) {
            try {
                String problem = stats.saveCredential(which, input);
                if (problem != null) { message = "§c" + problem; return null; }
                message = stats.credentialSaved(which);
            } catch (IOException e) { message = "§cSaving failed – keys unchanged"; return null; }
        }
        return stats.credentialLabel(which);
    }

    /** LWJGL code of the key that opens /config in game; 0 when none is set. */
    int menuKeyCode() { return menuKey; }
    /** /config menu key button: -1 reads the label, 0 removes the key, 2..255 saves that LWJGL key code. */
    synchronized String menuKey(int action) {
        if (action >= 0 && action <= 255 && action != 1 && action != menuKey) {
            try {
                DisplaySettings.update(root, p -> {
                    if (action == 0) p.remove(DisplaySettings.MENU_KEY); else p.setProperty(DisplaySettings.MENU_KEY, Integer.toString(action));
                });
                menuKey = action;
                message = action == 0 ? "§aMenu key removed" : "§aMenu key saved – press " + keyName(action) + " in game to open this menu";
            } catch (IOException e) { message = "§cSaving failed – menu key unchanged"; }
        }
        return "Menu key: " + (menuKey == 0 ? "§7none" : "§e" + keyName(menuKey));
    }
    private static String keyName(int code) {
        String name = org.lwjgl.input.Keyboard.getKeyName(code);
        return name == null || name.isEmpty() ? "#" + code : name;
    }

    /** Live preview while dragging; saved once on release. */
    synchronized void previewBackground(int value) { background = Math.max(0, Math.min(100, value)); }
    synchronized void saveBackground() {
        int next = background;
        if (next == savedBackground) return;
        try { DisplaySettings.update(root, p -> p.setProperty(DisplaySettings.BACKGROUND_OPACITY, Integer.toString(next))); savedBackground = next; message = "§aBackground saved"; }
        catch (IOException e) { background = savedBackground; message = "§cSaving failed – background reset"; }
    }

    /** For players without the desktop app. The value is stored only in the local settings file. */
    void setKey(String property, String value) throws IOException {
        DisplaySettings.update(root, p -> { if (value.isEmpty()) p.remove(property); else p.setProperty(property, value); });
    }
    void setMode(String mode) throws IOException {
        DisplaySettings.update(root, p -> p.setProperty("mode", mode));
    }
    void addServer(String host) throws IOException {
        DisplaySettings.update(root, p -> p.setProperty("hypixelAliases", ServerHosts.parse(
            p.getProperty("hypixelAliases", "") + "," + ServerHosts.normalize(host)).setting()));
        hosts = ServerHosts.from(DisplaySettings.read(root));
    }
}
