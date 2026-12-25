package local.bedwarstab.forge;

import com.google.common.collect.Ordering;
import java.util.*;
import local.bedwarstab.config.ColumnOrder;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;
import local.bedwarstab.core.ModStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiPlayerTabOverlay;
import net.minecraft.client.gui.ScaledResolution;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.IChatComponent;
import net.minecraft.world.WorldSettings;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/**
 * Replaces the Tab list with the StatsRader table (same layout as the Badlion version) through Forge's
 * PLAYER_LIST overlay event. Falls back to the vanilla list on any problem, so Tab never disappears.
 */
final class TabRenderer {
    private static final int ROW = 13, GAP = 12, PAD = 6;
    private final Minecraft mc = Minecraft.getMinecraft();
    private final ModStats stats;
    private final ModSettings settings;
    private final HypixelGuard guard;

    TabRenderer(ModStats stats, ModSettings settings, HypixelGuard guard) { this.stats = stats; this.settings = settings; this.guard = guard; }

    @SubscribeEvent
    public void onOverlay(RenderGameOverlayEvent.Pre event) {
        if (event.type != RenderGameOverlayEvent.ElementType.PLAYER_LIST || !guard.onHypixel()) return;
        DisplaySettings selection = stats.displaySettings();
        if (!selection.any() || mc.getNetHandler() == null || mc.theWorld == null) return;
        try {
            Scoreboard scoreboard = mc.theWorld.getScoreboard();
            ScoreObjective objective = scoreboard.getObjectiveInDisplaySlot(0);
            List<NetworkPlayerInfo> players = new ArrayList<NetworkPlayerInfo>(mc.getNetHandler().getPlayerInfoMap());
            if (players.isEmpty()) return;
            Collections.sort(players, ordering());
            if (players.size() > 80) players = new ArrayList<NetworkPlayerInfo>(players.subList(0, 80));
            render(event.resolution.getScaledWidth(), event.resolution.getScaledHeight(), scoreboard, objective, players, table(players, selection));
            event.setCanceled(true);
        } catch (RuntimeException | LinkageError failure) {
            StatsRaderMod.LOG.warn("Tab table failed, showing the normal list: {}", failure.getClass().getSimpleName());
        }
    }

    @SuppressWarnings("unchecked")
    private static Ordering<NetworkPlayerInfo> ordering() {
        return (Ordering<NetworkPlayerInfo>) ReflectionHelper.getPrivateValue(GuiPlayerTabOverlay.class, null, "field_175252_a");
    }

    /** Header row plus one row per player: star tag, name, then the categories enabled in /config. */
    private String[][] table(List<NetworkPlayerInfo> players, DisplaySettings selection) {
        List<Category> columns = new ArrayList<Category>();
        for (Category c : new Category[]{Category.FKDR, Category.BBLR, Category.WLR, Category.WINS, Category.FINAL_KILLS,
            Category.FINAL_DEATHS, Category.BEDS_BROKEN, Category.BEDS_LOST, Category.KDR})
            if (selection.enabled(c)) columns.add(c);
        if (selection.enabled(Category.BLACKLIST)) columns.add(Category.BLACKLIST);
        String[][] table = new String[players.size() + 1][columns.size() + 2];
        table[0][0] = "Tag"; table[0][1] = "Name";
        for (int i = 0; i < columns.size(); i++) table[0][i + 2] = ColumnOrder.header(columns.get(i));
        List<Category> fetch = new ArrayList<Category>();
        if (selection.enabled(Category.STARS)) fetch.add(Category.STARS);
        fetch.addAll(columns);
        for (int r = 0; r < players.size(); r++) {
            Arrays.fill(table[r + 1], "§8—");
            UUID uuid = players.get(r).getGameProfile().getId();
            if (uuid == null || uuid.version() != 4) { table[r + 1][0] = "§8NICK/NPC"; continue; }
            String[] values = stats.tableCells(uuid, fetch);
            int offset = selection.enabled(Category.STARS) ? 1 : 0;
            if (offset != 0) table[r + 1][0] = values[0];
            for (int c = 0; c < columns.size(); c++) table[r + 1][c + 2] = values[c + offset];
        }
        return table;
    }

    private void render(int screenWidth, int screenHeight, Scoreboard scoreboard, ScoreObjective objective,
                        List<NetworkPlayerInfo> players, String[][] supplied) {
        FontRenderer font = mc.fontRendererObj;
        GuiPlayerTabOverlay vanilla = mc.ingameGUI.getTabList();
        boolean score = objective != null;
        // Ping and HP are added to the supplied columns, then everything is put into the order chosen in /config.
        int ping = supplied[0].length, scoreColumn = ping + 1, columns = ping + (score ? 2 : 1);
        String[][] cells = new String[supplied.length][];
        for (int r = 0; r < cells.length; r++) cells[r] = Arrays.copyOf(supplied[r], columns);
        cells[0][ping] = "Ping";
        if (score) cells[0][scoreColumn] = "HP";
        for (int r = 1; r < cells.length; r++) {
            NetworkPlayerInfo player = players.get(r - 1);
            boolean spectator = player.getGameType() == WorldSettings.GameType.SPECTATOR;
            cells[r][1] = (spectator ? "§7§o" : "") + vanilla.getPlayerName(player);
            if (score) cells[r][scoreColumn] = spectator ? "§8—" : "§e" + scoreboard.getValueFromObjective(player.getGameProfile().getName(), objective).getScorePoints();
            cells[r][ping] = player.getResponseTime() < 0 ? "§8?" : "§7" + player.getResponseTime();
        }
        int name = arrange(cells, settings.columns("", 0));
        int[] widths = new int[columns];
        for (int c = 0; c < columns; c++) {
            int cap = c == name ? 190 : "Blacklist".equals(cells[0][c]) ? 170 : 86; // the blacklist cell can hold several tags
            for (int r = 0; r < cells.length; r++) {
                cells[r][c] = fit(font, cells[r][c] == null ? "§8—" : cells[r][c], cap);
                widths[c] = Math.max(widths[c], font.getStringWidth(cells[r][c]) + (c == name ? 11 : 0));
            }
            widths[c] += PAD * 2;
        }
        List<String> header = lines(vanilla, "header", "field_175256_i", font, Math.max(240, screenWidth - 30));
        List<String> footer = lines(vanilla, "footer", "field_175255_h", font, Math.max(240, screenWidth - 30));
        int textWidth = 0;
        for (String line : header) textWidth = Math.max(textWidth, font.getStringWidth(line) + 12);
        for (String line : footer) textWidth = Math.max(textWidth, font.getStringWidth(line) + 12);
        int panelWidth = 0;
        for (int w : widths) panelWidth += w;
        int overhead = (header.size() + footer.size()) * 11 + 12;
        int panels = 1, rows = players.size();
        float scale = 0;
        // The most readable arrangement that keeps up to the vanilla limit of 80 players visible.
        for (int candidate = 1; candidate <= Math.min(4, players.size()); candidate++) {
            int candidateRows = (players.size() + candidate - 1) / candidate;
            int candidateWidth = Math.max(textWidth, panelWidth * candidate + GAP * (candidate - 1));
            float candidateScale = Math.min(1f, Math.min((screenWidth - 20f) / candidateWidth,
                (screenHeight - 30f) / ((candidateRows + 1) * ROW + overhead)));
            if (candidateScale > scale + .001f) { scale = candidateScale; panels = candidate; rows = candidateRows; }
        }
        int bodyWidth = panelWidth * panels + GAP * (panels - 1);
        int totalWidth = Math.max(textWidth, bodyWidth);
        int height = (rows + 1) * ROW + overhead;
        int strength = settings.background();
        GlStateManager.pushMatrix();
        try {
            GlStateManager.translate((screenWidth - totalWidth * scale) / 2f, 10f, 0f);
            GlStateManager.scale(scale, scale, 1f);
            background(-2, -2, totalWidth + 2, height + 2, 0xDD0A0A0A, strength);
            int y = 4;
            for (String line : header) { font.drawStringWithShadow(line, (totalWidth - font.getStringWidth(line)) / 2, y, 0xEDEDED); y += 11; }
            if (!header.isEmpty()) y += 3;
            int tableTop = y, left = (totalWidth - bodyWidth) / 2;
            for (int panel = 0; panel < panels; panel++) {
                int px = left + panel * (panelWidth + GAP);
                background(px, tableTop, px + panelWidth, tableTop + ROW, 0xF0181818, strength);
                background(px, tableTop + ROW - 1, px + panelWidth, tableTop + ROW, 0xFF2CF5A0, strength);
                drawCells(font, cells[0], name, widths, px, tableTop + 2, true, null, strength);
                for (int row = 0; row < rows; row++) {
                    int index = panel * rows + row;
                    if (index >= players.size()) break;
                    int ry = tableTop + (row + 1) * ROW;
                    background(px, ry, px + panelWidth, ry + ROW, row % 2 == 0 ? 0x90161616 : 0x900E0E0E, strength);
                    drawCells(font, cells[index + 1], name, widths, px, ry + 2, false, players.get(index), strength);
                }
            }
            y = tableTop + (rows + 1) * ROW + 4;
            for (String line : footer) { font.drawStringWithShadow(line, (totalWidth - font.getStringWidth(line)) / 2, y, 0xA3A3A3); y += 11; }
        } finally {
            GlStateManager.color(1f, 1f, 1f, 1f);
            GlStateManager.popMatrix();
        }
    }
    /** Sorts the columns of every row by the given header names (others stay first); returns the name column. */
    static int arrange(String[][] cells, String[] order) {
        final List<String> wanted = Arrays.asList(order), headers = Arrays.asList(cells[0].clone());
        Integer[] source = new Integer[headers.size()];
        for (int c = 0; c < source.length; c++) source[c] = c;
        Arrays.sort(source, Comparator.comparingInt((Integer c) -> wanted.indexOf(headers.get(c))));
        for (int r = 0; r < cells.length; r++) {
            String[] row = cells[r].clone();
            for (int c = 0; c < source.length; c++) cells[r][c] = row[source[c]];
        }
        return Arrays.asList(cells[0]).indexOf("Name");
    }
    private void drawCells(FontRenderer font, String[] cells, int name, int[] widths, int x, int y, boolean header, NetworkPlayerInfo player, int strength) {
        for (int c = 0; c < cells.length; c++) {
            if (c > 0) background(x, y - 1, x + 1, y + ROW - 2, 0x18FFFFFF, strength);
            int tx = c == name ? x + PAD + 11 : x + widths[c] - PAD - font.getStringWidth(cells[c]);
            if (c == name && player != null) {
                GlStateManager.color(1f, 1f, 1f, 1f);
                mc.getTextureManager().bindTexture(player.getLocationSkin());
                Gui.drawScaledCustomSizeModalRect(x + PAD, y, 8f, 8f, 8, 8, 8, 8, 64f, 64f);
                Gui.drawScaledCustomSizeModalRect(x + PAD, y, 40f, 8f, 8, 8, 8, 8, 64f, 64f);
            }
            font.drawStringWithShadow(cells[c], tx, y, header ? 0x9A9A9A : 0xF5F5F5);
            x += widths[c];
        }
    }
    /** Same opacity rule as the Badlion version: 100 % keeps the original alpha, 0 % hides the panels. */
    private static void background(int x1, int y1, int x2, int y2, int color, int strength) {
        int alpha = Math.round((color >>> 24) * Math.max(0, Math.min(100, strength)) / 100f);
        if (alpha != 0) Gui.drawRect(x1, y1, x2, y2, (color & 0xFFFFFF) | (alpha << 24));
    }
    private static String fit(FontRenderer font, String value, int width) {
        return font.getStringWidth(value) <= width ? value : font.trimStringToWidth(value, width - font.getStringWidth("…")) + "§r…";
    }
    private static List<String> lines(GuiPlayerTabOverlay overlay, String name, String srg, FontRenderer font, int width) {
        IChatComponent component = ReflectionHelper.getPrivateValue(GuiPlayerTabOverlay.class, overlay, name, srg);
        return component == null ? Collections.<String>emptyList() : font.listFormattedStringToWidth(component.getFormattedText(), width);
    }
}
