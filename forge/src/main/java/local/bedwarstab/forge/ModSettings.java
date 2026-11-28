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
    private volatile ServerHosts hosts;
    private String message = "§7Änderungen werden sofort übernommen und gespeichert";

    ModSettings(Path root, ModStats stats) throws IOException {
        this.root = root; this.stats = stats;
        Properties saved = DisplaySettings.read(root);
        nametagStats = Boolean.parseBoolean(saved.getProperty("showNametagStats", "true"));
        background = savedBackground = DisplaySettings.backgroundOpacity(saved);
        hosts = ServerHosts.from(saved);
    }

    boolean nametagStats() { return nametagStats; }
    int background() { return background; }
    ServerHosts hosts() { return hosts; }

    /** Labels for every toggle plus a status line last; id < 0 only reads. */
    synchronized String[] action(int id) {
        Category[] categories = Category.values();
        if (id >= 0 && id < categories.length) {
            DisplaySettings next = stats.displaySettings().toggle(categories[id]);
            try { next.save(root); stats.applyDisplaySettings(next); message = "§aGespeichert – Tab-Anzeige aktualisiert"; }
            catch (IOException e) { message = "§cSpeichern fehlgeschlagen – Auswahl unverändert"; }
        } else if (id == categories.length) {
            boolean next = !nametagStats;
            try { DisplaySettings.update(root, p -> p.setProperty("showNametagStats", Boolean.toString(next))); nametagStats = next; message = "§aNametag-Stats gespeichert"; }
            catch (IOException e) { message = "§cSpeichern fehlgeschlagen – Nametag-Auswahl unverändert"; }
        }
        String[] labels = new String[categories.length + 2];
        for (Category category : categories)
            labels[category.ordinal()] = category.label + ": " + (stats.displaySettings().enabled(category) ? "§aAN" : "§cAUS");
        labels[categories.length] = "Nametag-Stats: " + (nametagStats ? "§aAN" : "§cAUS");
        labels[labels.length - 1] = message;
        return labels;
    }

    /** Live preview while dragging; saved once on release. */
    synchronized void previewBackground(int value) { background = Math.max(0, Math.min(100, value)); }
    synchronized void saveBackground() {
        int next = background;
        if (next == savedBackground) return;
        try { DisplaySettings.update(root, p -> p.setProperty(DisplaySettings.BACKGROUND_OPACITY, Integer.toString(next))); savedBackground = next; message = "§aHintergrund gespeichert"; }
        catch (IOException e) { background = savedBackground; message = "§cSpeichern fehlgeschlagen – Hintergrund zurückgesetzt"; }
    }

    /** Whether a key is saved; the value itself is never returned to the UI. */
    boolean hasKey(String property) {
        try { String value = DisplaySettings.read(root).getProperty(property, ""); return !value.trim().isEmpty(); }
        catch (IOException e) { return false; }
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
