package local.bedwarstab.forge;

import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

/**
 * /config: a start page with one button per area; every area is its own page (a new instance of this screen).
 * The Badlion version has the same pages in BedwarsTabConfigScreen.java – keep both in step.
 */
final class ConfigScreen extends GuiScreen {
    private static final int MAIN = 0, COLUMNS = 1, BLACKLISTS = 2, KEYS = 3, ALERTS = 4, APPEARANCE = 5, ORDER = 6;
    private static final String[] TITLES = {"Settings", "Tab columns", "Blacklists", "API keys", "Lobby alerts", "Appearance", "Column order"};
    private static final String[] HINTS = {"", "", "§8The letter behind a tag shows which list reported it",
        "§8Ctrl+V saves at once · type - to remove", "§8Chat alert for lobby players above a limit", "",
        "§8Click a column, then move it with the buttons or arrow keys"};
    private static final String[] ALERT_LABELS = {"Stars above", "FKDR above"};
    private static final int VALID = 0xE0E0E0, INVALID = 0xFF5555, ROW = 22;
    /** Button ids; the switches use their index in ModSettings.action, the slider 200. */
    private static final int DONE = 100, MENU_KEY = 101, BACK = 102, LEFT = 110, RIGHT = 111, RESET = 112, PAGE = 400, COLUMN = 500;
    private static final String CHOOSING = "Menu key: §e> press a key <", CHOOSING_HINT = "§ePress a key · Backspace removes it · Esc cancels";
    private final ModSettings settings;
    private final int page;
    /** True while the menu key button waits for the next key press. */
    private boolean choosingKey;
    private int left, panel, top, statusY;
    /** Page Column order: the visible columns from left to right, and the one that is being moved. */
    private String[] columns = new String[0];
    private String selected;
    private OpacitySlider opacitySlider;
    /** Text fields of this page: the two alert limits, or one per key. */
    private GuiTextField[] fields = new GuiTextField[0];
    private String[] fieldLabels = new String[0];

    ConfigScreen(ModSettings settings) { this(settings, MAIN); }
    private ConfigScreen(ModSettings settings, int page) { this.settings = settings; this.page = page; }

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(page == KEYS || page == ALERTS);
        if (opacitySlider != null) opacitySlider.commit();
        buttonList.clear();
        panel = Math.min(360, width - 20);
        left = (width - panel) / 2;
        String[] labels = settings.action(-1);
        int nametag = nametagIndex(labels), rows;
        if (page == KEYS) { fieldLabels = keyLabels(); rows = fieldLabels.length; }
        else if (page == ALERTS) { fieldLabels = ALERT_LABELS; rows = 2; }
        else if (page == COLUMNS) rows = (nametag + 1) / 2;
        else if (page == BLACKLISTS) rows = 1 + (labels.length - nametag - 1) / 2;
        else if (page == ORDER) { columns = settings.columns("", 0); rows = (columns.length + 3) / 4 + 1; }
        else rows = 3;
        top = Math.max(30, (height - rows * ROW - 32) / 2);
        if (page == MAIN) {
            for (int target = COLUMNS; target <= APPEARANCE; target++) grid(PAGE + target, target - 1, TITLES[target] + " …");
            grid(MENU_KEY, 5, choosingKey ? CHOOSING : settings.menuKey(-1));
        } else if (page == COLUMNS) {
            for (int index = 0; index < nametag; index++) grid(index, index, labels[index]);
            grid(PAGE + ORDER, nametag, TITLES[ORDER] + " …");
        } else if (page == ORDER) {
            int quarter = (panel - 12) / 4, third = (panel - 8) / 3, y = top + (rows - 1) * ROW;
            for (int index = 0; index < columns.length; index++)
                buttonList.add(new GuiButton(COLUMN + index, left + (index % 4) * (quarter + 4), top + (index / 4) * ROW, quarter, 20, ""));
            buttonList.add(new GuiButton(LEFT, left, y, third, 20, "« Left"));
            buttonList.add(new GuiButton(RIGHT, left + third + 4, y, third, 20, "Right »"));
            buttonList.add(new GuiButton(RESET, left + 2 * (third + 4), y, third, 20, "Reset"));
            columnLabels();
        } else if (page == BLACKLISTS) {
            // First the column itself (also on the page Tab columns), then one switch per list.
            for (int index = 0; index < nametag; index++) if (labels[index].startsWith("Blacklist"))
                buttonList.add(new GuiButton(index, left, top, panel, 20, labels[index]));
            for (int index = nametag + 1; index < labels.length - 1; index++) grid(index, index - nametag + 1, labels[index]);
        } else if (page == APPEARANCE && nametag < labels.length) {
            buttonList.add(new GuiButton(nametag, left, top, panel, 20, labels[nametag]));
            opacitySlider = new OpacitySlider(settings, left, top + ROW + 4, panel); buttonList.add(opacitySlider);
        }
        fields();
        statusY = top + rows * ROW + 4;
        int half = (panel - 8) / 2;
        if (page == MAIN) buttonList.add(new GuiButton(DONE, left, statusY + 26, panel, 20, "Done"));
        else {
            buttonList.add(new GuiButton(BACK, left, statusY + 26, half, 20, "Back"));
            buttonList.add(new GuiButton(DONE, left + half + 8, statusY + 26, half, 20, "Done"));
        }
    }
    /** Shows the current order on the buttons; the selected column is green. */
    private void columnLabels() {
        for (GuiButton item : buttonList) {
            if (item.id >= COLUMN && item.id < COLUMN + columns.length) {
                String column = columns[item.id - COLUMN];
                item.displayString = column.equals(selected) ? "§a" + column : column;
            }
            if (item.id == LEFT) item.enabled = selected != null && !selected.equals(columns[0]);
            if (item.id == RIGHT) item.enabled = selected != null && !selected.equals(columns[columns.length - 1]);
        }
    }
    private void move(String column, int step) { columns = settings.columns(column, step); columnLabels(); }
    /** Two buttons per row. */
    private void grid(int id, int slot, String label) {
        int half = (panel - 8) / 2;
        buttonList.add(new GuiButton(id, left + (slot % 2) * (half + 8), top + (slot / 2) * ROW, half, 20, label));
    }
    private void fields() {
        GuiTextField[] old = fields;
        fields = new GuiTextField[page == KEYS || page == ALERTS ? fieldLabels.length : 0];
        int label = page == KEYS ? 104 : 76;
        for (int which = 0; which < fields.length; which++) {
            GuiTextField field = new GuiTextField(300 + which, fontRendererObj, left + label, top + which * ROW + 1, panel - label - 1, 18);
            field.setMaxStringLength(page == KEYS ? 600 : 7);
            field.setText(which < old.length ? old[which].getText() : page == KEYS ? "" : settings.alert(which, null));
            if (which < old.length) field.setFocused(old[which].isFocused());
            fields[which] = field;
            color(which, valid(which));
        }
    }
    /** The switches are: Tab columns, nametag stats, one per blacklist; the status line is last. */
    private static int nametagIndex(String[] labels) {
        for (int index = 0; index < labels.length; index++) if (labels[index].startsWith("Nametag")) return index;
        return labels.length;
    }
    private String[] keyLabels() {
        java.util.List<String> labels = new java.util.ArrayList<String>();
        for (String label; (label = settings.credential(labels.size(), null)) != null; ) labels.add(label);
        return labels.toArray(new String[0]);
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "§a§lSTATSRADER §f– " + TITLES[page], width / 2, top - 18, 0xFFFFFF);
        String[] current = settings.action(-1);
        drawCenteredString(fontRendererObj, choosingKey ? CHOOSING_HINT : current[current.length - 1], width / 2, statusY, 0xAAAAAA);
        drawCenteredString(fontRendererObj, HINTS[page], width / 2, statusY + 12, 0xAAAAAA);
        super.drawScreen(mouseX, mouseY, partialTicks);
        for (int which = 0; which < fields.length; which++) {
            fontRendererObj.drawStringWithShadow(fieldLabels[which], (float) left, (float) (top + which * ROW + 6), 0xE0E0E0);
            fields[which].drawTextBox();
        }
    }
    @Override protected void actionPerformed(GuiButton button) {
        if (button.id == 200) return;
        if (button.id == DONE) { close(); return; }
        if (button.id == BACK) { open(parent()); return; }
        if (button.id >= COLUMN) { selected = columns[button.id - COLUMN]; columnLabels(); return; }
        if (button.id == LEFT || button.id == RIGHT) { move(selected, button.id == LEFT ? -1 : 1); return; }
        if (button.id == RESET) { move(null, 0); return; }
        if (button.id >= PAGE) { settings.action(-2); open(button.id - PAGE); return; }
        if (button.id == MENU_KEY) { choosingKey = true; button.displayString = CHOOSING; return; }
        String[] labels = settings.action(button.id);
        for (GuiButton item : buttonList) if (item.id >= 0 && item.id < labels.length - 1) item.displayString = labels[item.id];
    }
    private int parent() { return page == ORDER ? COLUMNS : MAIN; }
    private void open(int next) { commitAll(); mc.displayGuiScreen(new ConfigScreen(settings, next)); }
    private void close() { commitAll(); mc.displayGuiScreen(null); }

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        if (choosingKey) { choosingKey = false; menuKeyLabel(); } // a click cancels choosing (the key button starts it again)
        super.mouseClicked(mouseX, mouseY, button);
        for (int which = 0; which < fields.length; which++) {
            boolean wasFocused = fields[which].isFocused();
            fields[which].mouseClicked(mouseX, mouseY, button);
            if (wasFocused && !fields[which].isFocused()) commit(which); // clicking elsewhere saves the typed value
        }
    }
    @Override protected void keyTyped(char character, int key) throws IOException {
        if (choosingKey) {
            // Esc cancels, Backspace or Delete removes the key, any other key becomes the menu key.
            if (key == 14 || key == 211) settings.menuKey(0);
            else if (key > 1 && key <= 255) settings.menuKey(key);
            else if (key != 1) return; // keys without a code (some layouts) are ignored
            choosingKey = false; menuKeyLabel(); return;
        }
        if (key == 1) { if (page == MAIN) close(); else open(parent()); return; } // Esc goes back one step
        if (page == ORDER && selected != null && (key == 203 || key == 205)) { move(selected, key == 203 ? -1 : 1); return; }
        int focused = -1;
        for (int which = 0; which < fields.length; which++) if (fields[which].isFocused()) focused = which;
        if (focused < 0) {
            if (key != 0 && key == settings.menuKeyCode()) close(); // the menu key also closes the menu
            return;
        }
        if (key == 28 || key == 156) { if (commit(focused)) fields[focused].setFocused(false); return; }
        if (key == 15) { // Tab: save and move to the next field
            commit(focused); fields[focused].setFocused(false); fields[(focused + 1) % fields.length].setFocused(true); return;
        }
        // Limits: only digits, a decimal point or comma, and editing keys; letters never reach the field.
        if (page == ALERTS && character >= ' ' && "0123456789.,".indexOf(character) < 0) return;
        int before = fields[focused].getText().length();
        fields[focused].textboxKeyTyped(character, key);
        color(focused, valid(focused));
        // A pasted key is saved and hidden at once, so it does not stay visible on a stream.
        if (page == KEYS && fields[focused].getText().length() >= before + 8) commit(focused);
    }
    /** Same rules as the settings: stars 0–100000, FKDR 0–1000 with at most two decimals. Keys are checked when saving. */
    private boolean valid(int which) {
        if (page == KEYS) return true;
        String text = fields[which].getText().trim().replace(',', '.');
        return which == 0 ? text.matches("[0-9]{1,6}") && Long.parseLong(text) <= 100000
            : text.matches("[0-9]{1,4}([.][0-9]{1,2})?") && Double.parseDouble(text) <= 1000;
    }
    /** Normal colour for a value that will be saved, red for one that will not. */
    private void color(int which, boolean good) { fields[which].setTextColor(good ? VALID : INVALID); }
    /** Saves a field; an invalid value is not saved and stays, in red, for correcting. */
    private boolean commit(int which) {
        String typed = fields[which].getText();
        if (page == KEYS) {
            if (typed.trim().isEmpty()) return true; // an empty field keeps the saved key
            String label = settings.credential(which, typed);
            color(which, label != null);
            if (label == null) return false;
            fieldLabels[which] = label; fields[which].setText(""); // never keep a key visible after saving
            return true;
        }
        String saved = settings.alert(which, typed);
        boolean good = valid(which);
        if (good) fields[which].setText(saved); // shown as saved ("5.0" becomes "5")
        color(which, good);
        return true;
    }
    private void commitAll() { for (int which = 0; which < fields.length; which++) commit(which); }
    private void menuKeyLabel() { for (GuiButton item : buttonList) if (item.id == MENU_KEY) item.displayString = settings.menuKey(-1); }
    @Override public void updateScreen() { for (GuiTextField field : fields) field.updateCursorCounter(); }
    @Override public boolean doesGuiPauseGame() { return false; } // The menu does not pause the game.
    @Override public void onGuiClosed() { Keyboard.enableRepeatEvents(false); commitAll(); if (opacitySlider != null) opacitySlider.commit(); }

    /** Continuous preview while dragging, a single save on release. */
    static final class OpacitySlider extends GuiButton {
        static final int ID = 200;
        private final ModSettings settings;
        private boolean dragging;

        OpacitySlider(ModSettings settings, int x, int y, int width) {
            super(ID, x, y, width, 28, "");
            this.settings = settings; label();
        }
        private void label() {
            int value = settings.background();
            displayString = "Background: " + (value == 0 ? "Transparent" : value == 100 ? "Default (100 %)" : value + " %");
        }
        private void update(int mouseX) {
            settings.previewBackground(Math.round((mouseX - xPosition - 5) * 100f / Math.max(1, width - 10)));
            label();
        }
        @Override public boolean mousePressed(Minecraft mc, int mouseX, int mouseY) {
            if (!super.mousePressed(mc, mouseX, mouseY)) return false;
            dragging = true; update(mouseX); return true;
        }
        @Override public void drawButton(Minecraft mc, int mouseX, int mouseY) {
            if (!visible) return;
            if (dragging) update(mouseX);
            int value = settings.background();
            Gui.drawRect(xPosition, yPosition, xPosition + width, yPosition + height, 0xDD151515);
            int knob = xPosition + 5 + Math.round((width - 10) * value / 100f);
            Gui.drawRect(xPosition + 5, yPosition + 20, xPosition + width - 5, yPosition + 23, 0xFF3A3A3A);
            Gui.drawRect(xPosition + 5, yPosition + 20, knob, yPosition + 23, 0xFF2CF5A0);
            Gui.drawRect(knob - 3, yPosition + 17, knob + 3, yPosition + 26, dragging ? 0xFFFFFFFF : 0xFFD4D4D4);
            mc.fontRendererObj.drawStringWithShadow(displayString,
                xPosition + (width - mc.fontRendererObj.getStringWidth(displayString)) / 2, yPosition + 3, 0xF5F5F5);
        }
        @Override public void mouseReleased(int mouseX, int mouseY) {
            if (dragging) update(mouseX);
            commit();
        }
        void commit() {
            if (!dragging) return;
            dragging = false;
            settings.saveBackground(); label();
        }
    }
}
