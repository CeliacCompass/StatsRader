/** GuiTextField stand-in: keeps text, focus, colour and position like the real field. */
public class avw {
    public static String clipboard = "";
    public String text = "";
    public int x, y, width, height, color = 0xE0E0E0, max = 32;
    public boolean focused;
    public avw() { }
    public avw(int id, avn font, int x, int y, int width, int height) { this.x = x; this.y = y; this.width = width; this.height = height; }
    public String b() { return text; }
    public void a(String value) { text = value.length() > max ? value.substring(0, max) : value; }
    public void b(boolean value) { focused = value; }
    public boolean m() { return focused; }
    public void f(int value) { max = value; }
    public void g(int value) { color = value; }
    public void g() { }
    public void a() { }
    public void a(int mouseX, int mouseY, int button) { focused = mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height; }
    public boolean a(char character, int key) {
        if (!focused) return false;
        if (character == 22) { a(text + clipboard); return true; } // Ctrl+V
        if (key == 14) { if (!text.isEmpty()) text = text.substring(0, text.length() - 1); return true; }
        if (character >= ' ' && text.length() < max) { text += character; return true; }
        return false;
    }
}
