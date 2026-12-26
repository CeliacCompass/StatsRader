import java.nio.file.*;
import local.bedwarstab.Boot;

public class IntegrationTest {
    static String order(axu menu) {
        return menu.buttons().stream().filter(b -> b.k >= 500).map(b -> b.j.replaceAll("§.", "")).collect(java.util.stream.Collectors.joining(","));
    }
    static avw[] fields(axu menu) throws Exception {
        var field = menu.getClass().getDeclaredField("fields"); field.setAccessible(true); return (avw[]) field.get(menu);
    }
    /** The menu key button: choose, cancel, remove, and open/close /config with the key while playing. */
    static void menuKey(awv chat, Path settings) throws Exception {
        Class<?> bridge = Class.forName("local.bedwarstab.bridge.Bridge", false, null);
        var tick = bridge.getMethod("tick", Object.class);
        java.util.function.Supplier<String> label = () -> ave.A().m.buttons().stream().filter(b -> b.k == 101).findFirst().orElseThrow().j;
        chat.submit("/config", 28); axu menu = ave.A().m;
        if (!label.get().contains("none")) throw new AssertionError("menu key starts unset: " + label.get());
        menu.click(101);
        if (!label.get().contains("press")) throw new AssertionError("menu key button does not wait for a key");
        menu.key(1);
        if (ave.A().m != menu || !label.get().contains("none")) throw new AssertionError("Escape must only cancel choosing the key");
        menu.click(101); menu.key(37);
        if (!label.get().contains("K") || !Files.readString(settings).contains("menuKey=37")) throw new AssertionError("menu key K not saved: " + label.get());
        menu.key(37);
        if (ave.A().m != null) throw new AssertionError("menu key does not close the menu");
        org.lwjgl.input.Keyboard.down[37] = true; tick.invoke(null, ave.A());
        if (ave.A().m != null) throw new AssertionError("held key reopened the menu");
        org.lwjgl.input.Keyboard.down[37] = false; tick.invoke(null, ave.A());
        org.lwjgl.input.Keyboard.down[37] = true; tick.invoke(null, ave.A());
        menu = ave.A().m;
        if (menu == null || !menu.getClass().getName().equals("BedwarsTabConfigScreen")) throw new AssertionError("menu key did not open /config");
        tick.invoke(null, ave.A());
        if (ave.A().m != menu) throw new AssertionError("holding the key changed the menu");
        menu.key(1);
        awv typing = new awv(); ave.A().a(typing);
        org.lwjgl.input.Keyboard.down[37] = false; tick.invoke(null, ave.A());
        org.lwjgl.input.Keyboard.down[37] = true; tick.invoke(null, ave.A());
        if (ave.A().m != typing) throw new AssertionError("menu key opened /config while the chat was open");
        ave.A().a((axu) null); org.lwjgl.input.Keyboard.down[37] = false;
        chat.submit("/config", 28); menu = ave.A().m;
        menu.click(101); menu.key(14);
        if (!label.get().contains("none") || Files.readString(settings).contains("menuKey")) throw new AssertionError("Backspace did not remove the menu key");
        menu.key(1);
        org.lwjgl.input.Keyboard.down[37] = true; tick.invoke(null, ave.A()); org.lwjgl.input.Keyboard.down[37] = false;
        if (ave.A().m != null) throw new AssertionError("removed menu key still opens the menu");
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("bedwarstab.dataDir", Path.of(args[0], "state").toString());
        awh tab = new awh(); bdc player = new bdc();
        if (!tab.a(player).equals("Player")) throw new AssertionError("initial state");
        Boot.agentmain("attach|" + args[0], TestAgent.instrumentation);
        if (!tab.a(player).contains("BW:")) throw new AssertionError("callback not reached");
        Path otherRelease = Files.createDirectory(Path.of(args[0], "other-release"));
        try { Boot.agentmain("attach|" + otherRelease, TestAgent.instrumentation); throw new AssertionError("mixed release accepted"); }
        catch (IllegalStateException expected) { if (!expected.getMessage().contains("Restart Minecraft")) throw expected; }
        if (!tab.a(player).contains("BW:")) throw new AssertionError("failed version switch disrupted active hook");
        Thread.sleep(1400);
        String result = tab.a(player);
        if (!result.contains("BW:KEY") || !result.contains("BL:§8KEY")) throw new AssertionError("missing keys status: " + result);
        if (!tab.a(null).equals("null")) throw new AssertionError("null render safety");
        awv chat = new awv();
        chat.submit("/party list", 28);
        if (chat.forwarded != 1) throw new AssertionError("normal command swallowed");
        chat.submit("/config", 30);
        if (chat.typed != 1 || ave.A().m != null) throw new AssertionError("menu opened before Enter");
        chat.submit(" /CoNfIg ", 28);
        axu menu = ave.A().m;
        if (chat.forwarded != 1 || menu == null || !menu.getClass().getName().equals("BedwarsTabConfigScreen")) throw new AssertionError("/config did not open locally");
        if (menu.d() || menu.buttons().size() != 7) throw new AssertionError("menu buttons/pause behavior: " + menu.buttons().size());
        // Every page: opens, stays on screen without overlaps at all sizes, Back returns to the start page.
        int[] buttonCount = {7, 14, 5, 2, 2, 4}, fieldCount = {0, 0, 0, 3, 2, 0};
        for (int page = 0; page < buttonCount.length; page++) {
            if (page > 0) { menu.click(400 + page); menu = ave.A().m; }
            for (int[] resolution : new int[][]{{320,240},{427,240},{854,480}}) {
                menu.l = resolution[0]; menu.m = resolution[1]; menu.b();
                avw[] typed = fields(menu);
                if (menu.buttons().size() != buttonCount[page] || typed.length != fieldCount[page]) throw new AssertionError("page " + page + ": " + menu.buttons().size() + " buttons, " + typed.length + " fields");
                java.util.List<java.awt.Rectangle> boxes = new java.util.ArrayList<>();
                for (avs button : menu.buttons()) boxes.add(new java.awt.Rectangle(button.h, button.i, button.width, button.height));
                for (avw field : typed) boxes.add(new java.awt.Rectangle(field.x, field.y, field.width, field.height));
                for (int a = 0; a < boxes.size(); a++) {
                    if (!new java.awt.Rectangle(menu.l, menu.m).contains(boxes.get(a))) throw new AssertionError("page " + page + " off-screen at " + resolution[0]);
                    for (int b = 0; b < a; b++) if (boxes.get(a).intersects(boxes.get(b))) throw new AssertionError("page " + page + " overlaps at " + resolution[0]);
                }
                menu.a(0, 0, 0f);
            }
            if (page > 0) { menu.click(102); menu = ave.A().m; if (menu.buttons().size() != 7) throw new AssertionError("Back does not return to the start page"); }
        }
        // Column order: select a column, move it with a button and the arrow keys, reset; Back leads to Tab columns.
        menu.click(401); menu = ave.A().m; menu.click(406); menu = ave.A().m;
        for (int[] resolution : new int[][]{{320,240},{427,240},{854,480}}) {
            menu.l = resolution[0]; menu.m = resolution[1]; menu.b(); menu.a(0, 0, 0f);
            for (avs a : menu.buttons()) for (avs b : menu.buttons()) {
                if (a.h < 0 || a.i < 0 || a.h + a.width > menu.l || a.i + a.height > menu.m) throw new AssertionError("column order off-screen");
                if (a != b && new java.awt.Rectangle(a.h, a.i, a.width, a.height).intersects(new java.awt.Rectangle(b.h, b.i, b.width, b.height))) throw new AssertionError("column order overlaps");
            }
        }
        if (!order(menu).equals("Tag,Name,FKDR,BBLR,Wins,Ping,Blacklist,HP")) throw new AssertionError("default column order: " + order(menu));
        menu.click(110); if (!order(menu).startsWith("Tag,Name")) throw new AssertionError("moved without a selection");
        menu.click(507); menu.click(110); menu.key(203); menu.key(203);
        if (!order(menu).equals("Tag,Name,FKDR,BBLR,HP,Wins,Ping,Blacklist") || !Files.readString(Path.of(args[0], "state/settings.properties")).contains("columnOrder=Tag,Name,FKDR,BBLR,WLR,HP,Wins,")) throw new AssertionError("column not moved or saved: " + order(menu));
        menu.click(500); menu.click(110); menu.key(203);
        if (!order(menu).startsWith("Tag,Name")) throw new AssertionError("moved past the edge");
        menu.click(112); if (!order(menu).endsWith("Ping,Blacklist,HP")) throw new AssertionError("reset");
        menu.click(102); menu = ave.A().m; if (menu.buttons().size() != 14) throw new AssertionError("Back from column order");
        menu.key(1); menu = ave.A().m;
        // Keys: a paste is saved and hidden at once, an invalid key stays for correcting, "-" removes.
        Path keyFile = Path.of(args[0], "state/settings.properties");
        menu.click(403); menu = ave.A().m;
        avw[] keys = fields(menu);
        menu.press(keys[2].x + 1, keys[2].y + 1); avw.clipboard = "test-xadia-key"; menu.type((char) 22, 47);
        if (!keys[2].b().isEmpty() || !Files.readString(keyFile).contains("xadiaKey=test-xadia-key")) throw new AssertionError("pasted key not saved or still visible");
        for (char ch : "abc".toCharArray()) menu.type(ch, 0);
        menu.key(1); menu = ave.A().m; // leaving the page saves too
        if (menu.buttons().size() != 7 || !Files.readString(keyFile).contains("xadiaKey=abc")) throw new AssertionError("Escape must save and go back one page");
        menu.click(403); menu = ave.A().m; keys = fields(menu);
        menu.press(keys[2].x + 1, keys[2].y + 1); menu.type('-', 0); menu.type('\r', 28);
        menu.press(keys[1].x + 1, keys[1].y + 1); avw.clipboard = "http://not-encrypted.example"; menu.type((char) 22, 47);
        if (keys[1].color != 0xFF5555 || Files.readString(keyFile).contains("not-encrypted") || Files.readString(keyFile).contains("xadiaKey")) throw new AssertionError("invalid key accepted or key not removed");
        menu.key(1); menu = ave.A().m; menu.click(404); menu = ave.A().m;
        // Alert limits are typed: click a field, type, Enter saves; letters are ignored, invalid values are not saved.
        var bridge = Class.forName("local.bedwarstab.bridge.Bridge", false, null).getMethod("alert", int.class, String.class);
        avw[] fields = fields(menu);
        if (!fields[0].b().equals("400") || !fields[1].b().equals("5")) throw new AssertionError("alert fields show the defaults: " + fields[0].b() + "/" + fields[1].b());
        menu.press(fields[0].x + 1, fields[0].y + 1);
        if (!fields[0].m()) throw new AssertionError("click focuses the stars field");
        for (int i = 0; i < 3; i++) menu.type('\0', 14);
        for (char c : "3a0x0".toCharArray()) menu.type(c, 0);
        menu.type('\r', 28);
        Path settingsFile = Path.of(args[0], "state/settings.properties");
        if (!bridge.invoke(null, 0, null).equals("300") || !Files.readString(settingsFile).contains("alertStars=300")) throw new AssertionError("typed star limit not saved: " + fields[0].b());
        menu.press(fields[1].x + 1, fields[1].y + 1); menu.type('\0', 14);
        for (char c : "3,5".toCharArray()) menu.type(c, 0);
        menu.press(0, 0); // clicking elsewhere also saves
        if (!bridge.invoke(null, 1, null).equals("3.5") || !fields[1].b().equals("3.5")) throw new AssertionError("typed FKDR limit not saved: " + fields[1].b());
        menu.press(fields[0].x + 1, fields[0].y + 1);
        for (char c : "999".toCharArray()) menu.type(c, 0); // 300999 is above 100000
        if (fields[0].color != 0xFF5555) throw new AssertionError("invalid limit is not marked red");
        menu.type('\r', 28);
        if (!bridge.invoke(null, 0, null).equals("300") || !fields[0].b().equals("300999")) throw new AssertionError("invalid limit was saved or cleared");
        for (int i = 0; i < 3; i++) menu.type('\0', 14);
        menu.type('\r', 28);
        var opacity = Class.forName("local.bedwarstab.bridge.Bridge", false, null).getMethod("background", int.class);
        if (!opacity.invoke(null, -1).equals(100)) throw new AssertionError("default background changed");
        menu.click(102); menu = ave.A().m; menu.click(405); menu = ave.A().m;
        avs slider = menu.buttons().stream().filter(b -> b.k == 200).findFirst().orElseThrow();
        if (!slider.c(ave.A(), slider.h + 5, slider.i + 20) || !opacity.invoke(null, -1).equals(0)) throw new AssertionError("slider press must preview immediately");
        Path settings = Path.of(args[0], "state/settings.properties");
        if (Files.exists(settings) && Files.readString(settings).contains("backgroundOpacity")) throw new AssertionError("preview wrote to disk before release");
        slider.a(ave.A(), slider.h + slider.width / 2, slider.i + 20);
        if (!opacity.invoke(null, -1).equals(50)) throw new AssertionError("slider drag midpoint");
        slider.a(slider.h + slider.width + 100, slider.i);
        if (!opacity.invoke(null, -1).equals(100) || !Files.readString(settings).contains("backgroundOpacity=100")) throw new AssertionError("slider right endpoint/save");
        slider.c(ave.A(), slider.h + 5, slider.i + 20); slider.a(slider.h - 100, slider.i);
        if (!opacity.invoke(null, -1).equals(0) || !Files.readString(settings).contains("backgroundOpacity=0")) throw new AssertionError("slider left clamp/save");
        slider.c(ave.A(), slider.h + slider.width / 2, slider.i + 20);
        menu.key(1); ave.A().m.key(1); // Closing while holding the slider also commits the live preview.
        if (!Files.readString(settings).contains("backgroundOpacity=50")) throw new AssertionError("Escape lost slider change");
        chat.submit("/config", 28); menu = ave.A().m; menu.click(405); menu = ave.A().m;
        if (!menu.buttons().stream().filter(b -> b.k == 200).findFirst().orElseThrow().j.contains("50 %")) throw new AssertionError("reopened menu forgot opacity");
        // Disable the four default columns, then verify the live callback has no suffix.
        menu.click(102); menu = ave.A().m; menu.click(401); menu = ave.A().m;
        for (int category : new int[]{0, 1, 2, 9, 10}) menu.click(category);
        if (!tab.a(player).equals("Player")) throw new AssertionError("disabled categories still visible");
        java.util.Properties saved = new java.util.Properties();
        try (var reader = Files.newBufferedReader(Path.of(args[0], "state/settings.properties"))) { saved.load(reader); }
        if (!"false".equals(saved.getProperty("showStars")) || !"false".equals(saved.getProperty("showBlacklist")) || !"50".equals(saved.getProperty("backgroundOpacity"))) throw new AssertionError("selection/opacity not preserved");
        menu.click(102); menu = ave.A().m; menu.click(402); menu = ave.A().m; // the same switch is on the page Blacklists
        menu.click(9);
        if (tab.a(player).contains("BW:") || !tab.a(player).contains("BL:")) throw new AssertionError("blacklist-only selection");
        menu.click(100); if (ave.A().m != null) throw new AssertionError("Done did not close");
        chat.submit("/bwconfig", 156); if (ave.A().m == null || chat.forwarded != 1) throw new AssertionError("alias/numpad Enter");
        ave.A().m.key(1); if (ave.A().m != null) throw new AssertionError("Escape did not close");
        menuKey(chat, Path.of(args[0], "state/settings.properties"));
        // /statsbw is handled locally: the chat closes and nothing is forwarded to the server.
        int before = ave.A().q.d().messages.size();
        ave.A().a((axu) chat); chat.submit("/statsbw", 28);
        if (chat.forwarded != 1 || ave.A().m != null) throw new AssertionError("/statsbw was sent to the server or left the chat open");
        for (int i = 0; i < 40 && ave.A().q.d().messages.size() == before; i++) { ave.A().s(); Thread.sleep(50); }
        if (!ave.A().q.d().messages.get(before).contains("Usage: §f/statsbw")) throw new AssertionError("/statsbw answer missing in the chat");
        Boot.agentmain("attach|" + args[0], TestAgent.instrumentation);
        if (!opacity.invoke(null, -1).equals(50)) throw new AssertionError("agent reload forgot saved opacity");
        String second = tab.a(player);
        if (second.contains("BW:") || !second.contains("BL:") || second.indexOf("BL:") != second.lastIndexOf("BL:")) throw new AssertionError("reload/persisted selection");
        Boot.agentmain("detach|" + args[0], TestAgent.instrumentation);
        if (Class.forName("local.bedwarstab.bridge.Bridge", false, null).getField("tickHandler").get(null) != null) throw new AssertionError("tick callback not removed");
        if (!tab.a(player).equals("Player")) throw new AssertionError("detach did not restore original method");
        chat.submit("/config", 28); if (chat.forwarded != 2) throw new AssertionError("chat hook not removed");
        // Fail after one class has been transformed; rollback must restore both hooks.
        java.util.concurrent.atomic.AtomicInteger transforms = new java.util.concurrent.atomic.AtomicInteger();
        java.lang.instrument.Instrumentation failing = (java.lang.instrument.Instrumentation) java.lang.reflect.Proxy.newProxyInstance(
            IntegrationTest.class.getClassLoader(), new Class<?>[]{java.lang.instrument.Instrumentation.class}, (proxy, method, arguments) -> {
                if (method.getName().equals("retransformClasses") && transforms.incrementAndGet() == 2) throw new VerifyError("simulated incompatible bytecode");
                try { return method.invoke(TestAgent.instrumentation, arguments); }
                catch (java.lang.reflect.InvocationTargetException error) { throw error.getCause(); }
            });
        try { Boot.agentmain("attach|" + args[0], failing); throw new AssertionError("failed transform accepted"); }
        catch (IllegalStateException expected) { if (!(expected.getCause() instanceof VerifyError)) throw expected; }
        if (!tab.a(player).equals("Player")) throw new AssertionError("failed activation left Tab hook");
        chat.submit("/config", 28);
        if (chat.forwarded != 3 || ave.A().m != null) throw new AssertionError("failed activation left chat hook");
        Boot.agentmain("attach|" + args[0], TestAgent.instrumentation);
        if (!tab.a(player).contains("BL:")) throw new AssertionError("cannot recover after failed activation");
        Boot.agentmain("detach|" + args[0], TestAgent.instrumentation);
        System.out.println("PASS: isolated loading, Tab/chat hooks, local /config, real screen class, toggles, persistence, reload, rollback and detach in test JVM");
    }
}
