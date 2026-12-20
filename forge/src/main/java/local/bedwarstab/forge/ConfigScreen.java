package local.bedwarstab.forge;

import java.io.IOException;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.GuiScreen;

/** /config: the same toggles, background slider and immediate saving as the Badlion version. */
final class ConfigScreen extends GuiScreen {
    private static final int DONE = 100, KEYS = 101;
    private final ModSettings settings;
    private int top, footerY;
    private OpacitySlider slider;
    private String footer = "";

    ConfigScreen(ModSettings settings) { this.settings = settings; }

    @Override public void initGui() {
        if (slider != null) slider.commit();
        buttonList.clear();
        int panel = Math.min(360, width - 20), column = (panel - 8) / 2, left = (width - panel) / 2;
        String[] labels = settings.action(-1);
        int rows = labels.length / 2;
        // On very small screens (GUI height 240) the rows move 1 px closer and the menu starts higher, so Done stays visible.
        int step = height >= rows * 22 + 96 ? 22 : 21;
        top = Math.max(step == 22 ? 24 : 22, (height - (rows * step + 80)) / 2);
        for (int index = 0; index < labels.length - 1; index++)
            buttonList.add(new GuiButton(index, left + (index % 2) * (column + 8), top + (index / 2) * step, column, 20, labels[index]));
        int sliderY = top + rows * step + 4;
        slider = new OpacitySlider(settings, left, sliderY, panel);
        buttonList.add(slider);
        footerY = sliderY + 32;
        buttonList.add(new GuiButton(KEYS, width / 2 - 152, sliderY + 46, 150, 20, "API keys …"));
        buttonList.add(new GuiButton(DONE, width / 2 + 2, sliderY + 46, 150, 20, "Done"));
        footer = labels[labels.length - 1];
    }

    @Override public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        drawCenteredString(fontRendererObj, "§a§lSTATSRADER §f– Settings", width / 2, top - 20, 0xFFFFFF);
        drawCenteredString(fontRendererObj, footer, width / 2, footerY, 0xAAAAAA);
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override protected void actionPerformed(GuiButton button) {
        if (button.id == OpacitySlider.ID) return;
        if (button.id == DONE) { mc.displayGuiScreen(null); return; }
        if (button.id == KEYS) { mc.displayGuiScreen(new KeysScreen(this, settings)); return; }
        String[] labels = settings.action(button.id);
        for (GuiButton item : buttonList) if (item.id >= 0 && item.id < labels.length - 1) item.displayString = labels[item.id];
        footer = labels[labels.length - 1];
    }

    @Override protected void keyTyped(char character, int key) throws IOException {
        if (key == 1) mc.displayGuiScreen(null);
    }

    @Override public boolean doesGuiPauseGame() { return false; }

    @Override public void onGuiClosed() { if (slider != null) slider.commit(); }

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
