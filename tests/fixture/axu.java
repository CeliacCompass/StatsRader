import java.util.*;
public class axu {
    protected ave j = ave.A();
    protected avn q = new avn();
    public int l = 427, m = 240;
    protected List<avs> n = new ArrayList<>();
    public void b() { }
    public void c() { }
    public void a(int x, int y, float ticks) { for (avs button : n) button.a(j, x, y); }
    public void a(avn font, String text, int x, int y, int color) { }
    protected void a(avs button) { }
    protected void a(char c, int key) { }
    /** Like Minecraft: the loop reads the list again for every index, also after a button changed it. */
    protected void a(int x, int y, int button) throws java.io.IOException {
        for (int i = 0; i < n.size(); i++) if (n.get(i).k != 200 && n.get(i).c(j, x, y)) a(n.get(i));
    }
    public void e() { }
    public void press(int x, int y) throws java.io.IOException { a(x, y, 0); }
    public void type(char c, int key) { a(c, key); }
    public boolean d() { return true; }
    public void m() { }
    public void click(int id) { for (avs button : n) if (button.k == id) { if (id == 200) a(button); else press(button); return; } throw new AssertionError("button missing: " + id); }
    private void press(avs button) {
        try { press(button.h + 1, button.i + 1); } catch (java.io.IOException e) { throw new AssertionError(e); }
    }
    public List<avs> buttons() { return n; }
    public void key(int key) { a('\0', key); }
}
