package local.bedwarstab.forge;

import java.io.IOException;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;
import net.minecraft.client.gui.GuiTextField;
import org.lwjgl.input.Keyboard;

/**
 * Enter the Hypixel and Urchin keys in game. A saved key is never shown again (safe for streams and screenshots);
 * an empty field keeps the saved key. Stored only in the local settings file shared with the desktop app.
 */
final class KeysScreen extends GuiScreen {
    private static final int SAVE = 0, BACK = 1;
    private final GuiScreen parent;
    private final ModSettings settings;
    private GuiTextField hypixel, urchin;
    private int top;
    private String status = "";
    private boolean hasHypixel, hasUrchin;

    KeysScreen(GuiScreen parent, ModSettings settings) { this.parent = parent; this.settings = settings; }

    @Override public void initGui() {
        Keyboard.enableRepeatEvents(true);
        int fieldWidth = Math.min(300, width - 40), left = (width - fieldWidth) / 2;
        top = Math.max(20, height / 2 - 80);
        hypixel = field(left, top + 30, fieldWidth);
        urchin = field(left, top + 80, fieldWidth);
        hypixel.setFocused(true);
        refreshState();
        buttonList.clear();
        buttonList.add(new GuiButton(SAVE, width / 2 - 102, top + 120, 100, 20, "Speichern"));
        buttonList.add(new GuiButton(BACK, width / 2 + 2, top + 120, 100, 20, "Zurück"));
    }
    private GuiTextField field(int x, int y, int fieldWidth) {
        GuiTextField field = new GuiTextField(0, fontRendererObj, x, y, fieldWidth, 20);
        field.setMaxStringLength(80);
        return field;
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "§a§lSTATSRADER §f– API-Keys", width / 2, top, 0xFFFFFF);
        drawString(fontRendererObj, "Hypixel API-Key " + state(hasHypixel), hypixel.xPosition, hypixel.yPosition - 11, 0xE6F4EF);
        drawString(fontRendererObj, "Urchin API-Key §7(optional) " + state(hasUrchin), urchin.xPosition, urchin.yPosition - 11, 0xE6F4EF);
        hypixel.drawTextBox();
        urchin.drawTextBox();
        drawCenteredString(fontRendererObj, status.isEmpty() ? "§7Key einfügen (Strg+V). Leeres Feld = gespeicherten Key behalten." : status,
            width / 2, top + 148, 0xAAAAAA);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }
    private void refreshState() { hasHypixel = settings.hasKey("hypixelKey"); hasUrchin = settings.hasKey("urchinKey"); }
    private static String state(boolean saved) { return saved ? "§a✓ gespeichert" : "§cfehlt"; }

    @Override protected void actionPerformed(GuiButton button) {
        if (button.id == BACK) { mc.displayGuiScreen(parent); return; }
        if (button.id == SAVE) save();
    }

    private void save() {
        String hypixelKey = hypixel.getText().trim(), urchinKey = urchin.getText().trim();
        if (hypixelKey.isEmpty() && urchinKey.isEmpty()) { status = "§eNichts eingegeben – gespeicherte Keys bleiben unverändert"; return; }
        if (hypixelKey.contains(" ") || urchinKey.contains(" ")) { status = "§cEin Key darf keine Leerzeichen enthalten"; return; }
        try {
            if (!hypixelKey.isEmpty()) settings.setKey("hypixelKey", hypixelKey);
            if (!urchinKey.isEmpty()) settings.setKey("urchinKey", urchinKey);
            hypixel.setText(""); urchin.setText(""); // never keep a key visible after saving
            refreshState();
            status = "§aGespeichert – Stats werden mit dem neuen Key geladen";
        } catch (IOException e) {
            status = "§cSpeichern fehlgeschlagen";
        }
    }

    @Override protected void keyTyped(char character, int key) throws IOException {
        if (key == Keyboard.KEY_ESCAPE) { mc.displayGuiScreen(parent); return; }
        if (key == Keyboard.KEY_TAB) { boolean first = hypixel.isFocused(); hypixel.setFocused(!first); urchin.setFocused(first); return; }
        if (key == Keyboard.KEY_RETURN || key == Keyboard.KEY_NUMPADENTER) { save(); return; }
        hypixel.textboxKeyTyped(character, key);
        urchin.textboxKeyTyped(character, key);
    }

    @Override protected void mouseClicked(int mouseX, int mouseY, int button) throws IOException {
        super.mouseClicked(mouseX, mouseY, button);
        hypixel.mouseClicked(mouseX, mouseY, button);
        urchin.mouseClicked(mouseX, mouseY, button);
    }

    @Override public void updateScreen() { hypixel.updateCursorCounter(); urchin.updateCursorCounter(); }
    @Override public void onGuiClosed() { Keyboard.enableRepeatEvents(false); }
    @Override public boolean doesGuiPauseGame() { return false; }
}
