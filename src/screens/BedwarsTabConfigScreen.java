import local.bedwarstab.bridge.Bridge;

/**
 * Small GuiScreen compiled against the installed Minecraft 1.8.9 mappings.
 * Obfuscated names used here: axu GuiScreen, avs GuiButton, avw GuiTextField (a(String) setText, b() getText,
 * b(boolean) setFocused, m() isFocused, g() drawTextBox, a(char,int) textboxKeyTyped, a(int,int,int) mouseClicked,
 * a() updateCursorCounter, f(int) setMaxStringLength, g(int) setTextColor).
 */
public final class BedwarsTabConfigScreen extends axu {
    private static final int VALID = 0xE0E0E0, INVALID = 0xFF5555, LABEL = 76;
    private static final String[] ALERT_LABELS = {"Alert stars >", "Alert FKDR >"};
    private static final int MENU_KEY = 101;
    private static final String CHOOSING = "Menu key: §e> press a key <", CHOOSING_HINT = "§ePress a key · Backspace removes it · Esc cancels";
    /** True while the menu key button waits for the next key press. */
    private boolean choosingKey;
    private int top;
    private int footerY;
    private int alertY;
    private int left, column;
    private BedwarsTabOpacitySlider opacitySlider;
    private final avw[] alertFields = new avw[2];
    private String footer = "";
    public void b() {
        if (opacitySlider != null) opacitySlider.commit();
        n.clear();
        int width = Math.min(360, l - 20);
        column = (width - 8) / 2;
        left = (l - width) / 2;
        String[] labels = Bridge.config(-1);
        int buttons = labels.length - 1;
        int rows = (buttons + 1) / 2 + 1; // toggles plus one row with the two alert limit fields
        // On very small screens (GUI height 240) the rows move 1 px closer and the menu starts higher, so Done stays visible.
        int step = m >= rows * 22 + 96 ? 22 : 21;
        top = Math.max(step == 22 ? 24 : 22, (m - (rows * step + 80)) / 2);
        for (int index = 0; index < buttons; index++)
            n.add(new avs(index, left + (index % 2) * (column + 8), top + (index / 2) * step, column, 20, labels[index]));
        alertY = top + (rows - 1) * step;
        for (int which = 0; which < 2; which++) {
            avw old = alertFields[which];
            avw field = new avw(300 + which, q, left + which * (column + 8) + LABEL, alertY, column - LABEL, 20);
            field.f(7);
            field.a(old != null ? old.b() : Bridge.alert(which, null));
            if (old != null) field.b(old.m());
            alertFields[which] = field;
            color(which);
        }
        int sliderY = top + rows * step + 4;
        opacitySlider = new BedwarsTabOpacitySlider(left, sliderY, width); n.add(opacitySlider);
        footerY = sliderY + 32;
        // Last row: the key that opens this menu in game, and Done.
        n.add(new avs(MENU_KEY, left, sliderY + 46, column, 20, choosingKey ? CHOOSING : Bridge.menuKey(-1)));
        n.add(new avs(100, left + column + 8, sliderY + 46, column, 20, "Done"));
        footer = labels[labels.length - 1];
    }
    public void a(int mouseX, int mouseY, float partialTicks) {
        c();
        a(q, "§a§lSTATSRADER §f– Settings", l / 2, top - 20, 0xFFFFFF);
        String[] current = Bridge.config(-1); footer = choosingKey ? CHOOSING_HINT : current[current.length - 1];
        a(q, footer, l / 2, footerY, 0xAAAAAA);
        for (int which = 0; which < 2; which++)
            a(q, ALERT_LABELS[which], left + which * (column + 8) + LABEL / 2, alertY + 6, 0xE0E0E0);
        super.a(mouseX, mouseY, partialTicks);
        for (avw field : alertFields) if (field != null) field.g();
    }
    protected void a(avs button) {
        if (button.k == 200) return;
        if (button.k == 100) { commitAll(); j.a((axu) null); return; }
        if (button.k == MENU_KEY) { commitAll(); choosingKey = true; button.j = CHOOSING; return; }
        choosingKey = false; menuKeyLabel();
        String[] labels = Bridge.config(button.k);
        for (avs item : n) if (item.k >= 0 && item.k < labels.length - 1) item.j = labels[item.k];
        footer = labels[labels.length - 1];
    }
    protected void a(int mouseX, int mouseY, int button) { // Badlion's GuiScreen declares no IOException here
        if (choosingKey) { choosingKey = false; menuKeyLabel(); } // a click cancels choosing (the key button starts it again)
        super.a(mouseX, mouseY, button);
        for (int which = 0; which < 2; which++) {
            avw field = alertFields[which];
            if (field == null) continue;
            boolean wasFocused = field.m();
            field.a(mouseX, mouseY, button);
            if (wasFocused && !field.m()) commit(which); // clicking elsewhere saves the typed value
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
        if (key == 1) { commitAll(); j.a((axu) null); return; }
        int focused = alertFields[0] != null && alertFields[0].m() ? 0 : alertFields[1] != null && alertFields[1].m() ? 1 : -1;
        if (focused < 0) {
            if (key != 0 && key == Bridge.menuKeyCode) { commitAll(); j.a((axu) null); } // the menu key also closes the menu
            return;
        }
        if (key == 28 || key == 156) { commit(focused); alertFields[focused].b(false); return; }
        if (key == 15) { // Tab: save and move to the other field
            commit(focused); alertFields[focused].b(false); alertFields[1 - focused].b(true); return;
        }
        // Only digits, a decimal point or comma, and editing keys; letters never reach the field.
        if (character >= ' ' && "0123456789.,".indexOf(character) < 0) return;
        alertFields[focused].a(character, key);
        color(focused);
    }
    /** Same rules as the settings: stars 0–100000, FKDR 0–1000 with at most two decimals. */
    private static boolean valid(int which, String typed) {
        String text = typed.trim().replace(',', '.');
        return which == 0 ? text.matches("[0-9]{1,6}") && Long.parseLong(text) <= 100000
            : text.matches("[0-9]{1,4}([.][0-9]{1,2})?") && Double.parseDouble(text) <= 1000;
    }
    /** Normal colour for a value that will be saved, red for one that will not. */
    private void color(int which) {
        alertFields[which].g(valid(which, alertFields[which].b()) ? VALID : INVALID);
    }
    private void commit(int which) {
        avw field = alertFields[which];
        if (field == null) return;
        String saved = Bridge.alert(which, field.b());
        // A valid value is then shown as saved ("5.0" becomes "5"); an invalid one stays, in red, for correcting.
        if (valid(which, field.b())) field.a(saved);
        color(which);
    }
    private void commitAll() { commit(0); commit(1); }
    private void menuKeyLabel() { for (avs item : n) if (item.k == MENU_KEY) item.j = Bridge.menuKey(-1); }
    public void e() { for (avw field : alertFields) if (field != null) field.a(); }
    public boolean d() { return false; } // The menu does not pause the game.
    public void m() { commitAll(); if (opacitySlider != null) opacitySlider.commit(); super.m(); }
}
