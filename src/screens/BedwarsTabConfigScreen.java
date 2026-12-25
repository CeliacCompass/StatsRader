import local.bedwarstab.bridge.Bridge;

/**
 * /config: a start page with one button per area; every area is its own page (a new instance of this screen).
 * The Forge mod has the same pages in ConfigScreen.java – keep both in step.
 * Small GuiScreen compiled against the installed Minecraft 1.8.9 mappings.
 * Obfuscated names used here: axu GuiScreen, avs GuiButton, avw GuiTextField (a(String) setText, b() getText,
 * b(boolean) setFocused, m() isFocused, g() drawTextBox, a(char,int) textboxKeyTyped, a(int,int,int) mouseClicked,
 * a() updateCursorCounter, f(int) setMaxStringLength, g(int) setTextColor).
 */
public final class BedwarsTabConfigScreen extends axu {
    private static final int MAIN = 0, COLUMNS = 1, BLACKLISTS = 2, KEYS = 3, ALERTS = 4, APPEARANCE = 5, ORDER = 6;
    private static final String[] TITLES = {"Settings", "Tab columns", "Blacklists", "API keys", "Lobby alerts", "Appearance", "Column order"};
    private static final String[] HINTS = {"", "", "§8The letter behind a tag shows which list reported it",
        "§8Ctrl+V saves at once · type - to remove", "§8Chat alert for lobby players above a limit", "",
        "§8Click a column, then move it with the buttons or arrow keys"};
    private static final String[] ALERT_LABELS = {"Stars above", "FKDR above"};
    private static final int VALID = 0xE0E0E0, INVALID = 0xFF5555, ROW = 22;
    /** Button ids; the switches use their index in Bridge.config, the slider 200. */
    private static final int DONE = 100, MENU_KEY = 101, BACK = 102, LEFT = 110, RIGHT = 111, RESET = 112, PAGE = 400, COLUMN = 500;
    private static final String CHOOSING = "Menu key: §e> press a key <", CHOOSING_HINT = "§ePress a key · Backspace removes it · Esc cancels";
    private final int page;
    /** True while the menu key button waits for the next key press. */
    private boolean choosingKey;
    private int left, panel, top, statusY;
    /** Page Column order: the visible columns from left to right, and the one that is being moved. */
    private String[] columns = new String[0];
    private String selected;
    private BedwarsTabOpacitySlider opacitySlider;
    /** Text fields of this page: the two alert limits, or one per key. */
    private avw[] fields = new avw[0];
    private String[] fieldLabels = new String[0];

    public BedwarsTabConfigScreen() { this(MAIN); }
    private BedwarsTabConfigScreen(int page) { this.page = page; }

    public void b() {
        if (opacitySlider != null) opacitySlider.commit();
        n.clear();
        panel = Math.min(360, l - 20);
        left = (l - panel) / 2;
        String[] labels = Bridge.config(-1);
        int nametag = nametagIndex(labels), rows;
        if (page == KEYS) { fieldLabels = keyLabels(); rows = fieldLabels.length; }
        else if (page == ALERTS) { fieldLabels = ALERT_LABELS; rows = 2; }
        else if (page == COLUMNS) rows = (nametag + 1) / 2;
        else if (page == BLACKLISTS) rows = 1 + (labels.length - nametag - 1) / 2;
        else if (page == ORDER) { columns = Bridge.columns("", 0); rows = (columns.length + 3) / 4 + 1; }
        else rows = 3;
        top = Math.max(30, (m - rows * ROW - 32) / 2);
        if (page == MAIN) {
            for (int target = COLUMNS; target <= APPEARANCE; target++) grid(PAGE + target, target - 1, TITLES[target] + " …");
            grid(MENU_KEY, 5, choosingKey ? CHOOSING : Bridge.menuKey(-1));
        } else if (page == COLUMNS) {
            for (int index = 0; index < nametag; index++) grid(index, index, labels[index]);
            grid(PAGE + ORDER, nametag, TITLES[ORDER] + " …");
        } else if (page == ORDER) {
            int quarter = (panel - 12) / 4, third = (panel - 8) / 3, y = top + (rows - 1) * ROW;
            for (int index = 0; index < columns.length; index++)
                n.add(new avs(COLUMN + index, left + (index % 4) * (quarter + 4), top + (index / 4) * ROW, quarter, 20, ""));
            n.add(new avs(LEFT, left, y, third, 20, "« Left"));
            n.add(new avs(RIGHT, left + third + 4, y, third, 20, "Right »"));
            n.add(new avs(RESET, left + 2 * (third + 4), y, third, 20, "Reset"));
            columnLabels();
        } else if (page == BLACKLISTS) {
            // First the column itself (also on the page Tab columns), then one switch per list.
            for (int index = 0; index < nametag; index++) if (labels[index].startsWith("Blacklist"))
                n.add(new avs(index, left, top, panel, 20, labels[index]));
            for (int index = nametag + 1; index < labels.length - 1; index++) grid(index, index - nametag + 1, labels[index]);
        } else if (page == APPEARANCE && nametag < labels.length) {
            n.add(new avs(nametag, left, top, panel, 20, labels[nametag]));
            opacitySlider = new BedwarsTabOpacitySlider(left, top + ROW + 4, panel); n.add(opacitySlider);
        }
        fields();
        statusY = top + rows * ROW + 4;
        int half = (panel - 8) / 2;
        if (page == MAIN) n.add(new avs(DONE, left, statusY + 26, panel, 20, "Done"));
        else {
            n.add(new avs(BACK, left, statusY + 26, half, 20, "Back"));
            n.add(new avs(DONE, left + half + 8, statusY + 26, half, 20, "Done"));
        }
    }
    /** Shows the current order on the buttons; the selected column is green. */
    private void columnLabels() {
        for (avs item : n) {
            if (item.k >= COLUMN && item.k < COLUMN + columns.length) {
                String column = columns[item.k - COLUMN];
                item.j = column.equals(selected) ? "§a" + column : column;
            }
            if (item.k == LEFT) item.l = selected != null && !selected.equals(columns[0]);
            if (item.k == RIGHT) item.l = selected != null && !selected.equals(columns[columns.length - 1]);
        }
    }
    private void move(String column, int step) { columns = Bridge.columns(column, step); columnLabels(); }
    /** Two buttons per row. */
    private void grid(int id, int slot, String label) {
        int half = (panel - 8) / 2;
        n.add(new avs(id, left + (slot % 2) * (half + 8), top + (slot / 2) * ROW, half, 20, label));
    }
    private void fields() {
        avw[] old = fields;
        fields = new avw[page == KEYS || page == ALERTS ? fieldLabels.length : 0];
        int label = page == KEYS ? 104 : 76;
        for (int which = 0; which < fields.length; which++) {
            avw field = new avw(300 + which, q, left + label, top + which * ROW + 1, panel - label - 1, 18);
            field.f(page == KEYS ? 600 : 7);
            field.a(which < old.length ? old[which].b() : page == KEYS ? "" : Bridge.alert(which, null));
            if (which < old.length) field.b(old[which].m());
            fields[which] = field;
            color(which, valid(which));
        }
    }
    /** The switches are: Tab columns, nametag stats, one per blacklist; the status line is last. */
    private static int nametagIndex(String[] labels) {
        for (int index = 0; index < labels.length; index++) if (labels[index].startsWith("Nametag")) return index;
        return labels.length;
    }
    private static String[] keyLabels() {
        java.util.List<String> labels = new java.util.ArrayList<String>();
        for (String label; (label = Bridge.credential(labels.size(), null)) != null; ) labels.add(label);
        return labels.toArray(new String[0]);
    }

    public void a(int mouseX, int mouseY, float partialTicks) {
        c();
        a(q, "§a§lSTATSRADER §f– " + TITLES[page], l / 2, top - 18, 0xFFFFFF);
        String[] current = Bridge.config(-1);
        a(q, choosingKey ? CHOOSING_HINT : current[current.length - 1], l / 2, statusY, 0xAAAAAA);
        a(q, HINTS[page], l / 2, statusY + 12, 0xAAAAAA);
        super.a(mouseX, mouseY, partialTicks);
        for (int which = 0; which < fields.length; which++) {
            q.a(fieldLabels[which], (float) left, (float) (top + which * ROW + 6), 0xE0E0E0);
            fields[which].g();
        }
    }
    protected void a(avs button) {
        if (button.k == 200) return;
        if (button.k == DONE) { close(); return; }
        if (button.k == BACK) { open(parent()); return; }
        if (button.k >= COLUMN) { selected = columns[button.k - COLUMN]; columnLabels(); return; }
        if (button.k == LEFT || button.k == RIGHT) { move(selected, button.k == LEFT ? -1 : 1); return; }
        if (button.k == RESET) { move(null, 0); return; }
        if (button.k >= PAGE) { Bridge.config(-2); open(button.k - PAGE); return; }
        if (button.k == MENU_KEY) { choosingKey = true; button.j = CHOOSING; return; }
        String[] labels = Bridge.config(button.k);
        for (avs item : n) if (item.k >= 0 && item.k < labels.length - 1) item.j = labels[item.k];
    }
    private int parent() { return page == ORDER ? COLUMNS : MAIN; }
    private void open(int next) { commitAll(); j.a(new BedwarsTabConfigScreen(next)); }
    private void close() { commitAll(); j.a((axu) null); }

    protected void a(int mouseX, int mouseY, int button) { // Badlion's GuiScreen declares no IOException here
        if (choosingKey) { choosingKey = false; menuKeyLabel(); } // a click cancels choosing (the key button starts it again)
        super.a(mouseX, mouseY, button);
        for (int which = 0; which < fields.length; which++) {
            boolean wasFocused = fields[which].m();
            fields[which].a(mouseX, mouseY, button);
            if (wasFocused && !fields[which].m()) commit(which); // clicking elsewhere saves the typed value
        }
    }
    protected void a(char character, int key) {
        if (choosingKey) {
            // Esc cancels, Backspace or Delete removes the key, any other key becomes the menu key.
            if (key == 14 || key == 211) Bridge.menuKey(0);
            else if (key > 1 && key <= 255) Bridge.menuKey(key);
            else if (key != 1) return; // keys without a code (some layouts) are ignored
            choosingKey = false; menuKeyLabel(); return;
        }
        if (key == 1) { if (page == MAIN) close(); else open(parent()); return; } // Esc goes back one step
        if (page == ORDER && selected != null && (key == 203 || key == 205)) { move(selected, key == 203 ? -1 : 1); return; }
        int focused = -1;
        for (int which = 0; which < fields.length; which++) if (fields[which].m()) focused = which;
        if (focused < 0) {
            if (key != 0 && key == Bridge.menuKeyCode) close(); // the menu key also closes the menu
            return;
        }
        if (key == 28 || key == 156) { if (commit(focused)) fields[focused].b(false); return; }
        if (key == 15) { // Tab: save and move to the next field
            commit(focused); fields[focused].b(false); fields[(focused + 1) % fields.length].b(true); return;
        }
        // Limits: only digits, a decimal point or comma, and editing keys; letters never reach the field.
        if (page == ALERTS && character >= ' ' && "0123456789.,".indexOf(character) < 0) return;
        int before = fields[focused].b().length();
        fields[focused].a(character, key);
        color(focused, valid(focused));
        // A pasted key is saved and hidden at once, so it does not stay visible on a stream.
        if (page == KEYS && fields[focused].b().length() >= before + 8) commit(focused);
    }
    /** Same rules as the settings: stars 0–100000, FKDR 0–1000 with at most two decimals. Keys are checked when saving. */
    private boolean valid(int which) {
        if (page == KEYS) return true;
        String text = fields[which].b().trim().replace(',', '.');
        return which == 0 ? text.matches("[0-9]{1,6}") && Long.parseLong(text) <= 100000
            : text.matches("[0-9]{1,4}([.][0-9]{1,2})?") && Double.parseDouble(text) <= 1000;
    }
    /** Normal colour for a value that will be saved, red for one that will not. */
    private void color(int which, boolean good) { fields[which].g(good ? VALID : INVALID); }
    /** Saves a field; an invalid value is not saved and stays, in red, for correcting. */
    private boolean commit(int which) {
        String typed = fields[which].b();
        if (page == KEYS) {
            if (typed.trim().isEmpty()) return true; // an empty field keeps the saved key
            String label = Bridge.credential(which, typed);
            color(which, label != null);
            if (label == null) return false;
            fieldLabels[which] = label; fields[which].a(""); // never keep a key visible after saving
            return true;
        }
        String saved = Bridge.alert(which, typed);
        boolean good = valid(which);
        if (good) fields[which].a(saved); // shown as saved ("5.0" becomes "5")
        color(which, good);
        return true;
    }
    private void commitAll() { for (int which = 0; which < fields.length; which++) commit(which); }
    private void menuKeyLabel() { for (avs item : n) if (item.k == MENU_KEY) item.j = Bridge.menuKey(-1); }
    public void e() { for (avw field : fields) field.a(); }
    public boolean d() { return false; } // The menu does not pause the game.
    public void m() { commitAll(); if (opacitySlider != null) opacitySlider.commit(); super.m(); }
}
