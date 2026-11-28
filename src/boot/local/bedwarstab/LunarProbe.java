package local.bedwarstab;

import java.lang.instrument.Instrumentation;
import java.lang.management.ManagementFactory;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/**
 * Research only: observes a Lunar Client 1.8.9 game once and writes lunar-probe-<pid>.txt, so StatsRader support
 * for Lunar can be designed from facts. Never transforms or calls game classes.
 *
 * Privacy: records class names and JVM flags only. Program arguments (which carry the login token) are never read.
 */
final class LunarProbe {
    private LunarProbe() { }

    static boolean isLunar189(String command) {
        return command.startsWith("com.moonsworth.lunar.genesis.Genesis") && command.contains("1.8");
    }

    static void start(Instrumentation instrumentation, Path directory) {
        Thread thread = new Thread(() -> {
            try {
                Thread.sleep(90_000); // let Lunar finish loading Minecraft and reach the main menu
                Files.createDirectories(directory);
                Files.write(directory.resolve("lunar-probe-" + ProcessHandle.current().pid() + ".txt"),
                    report(instrumentation), StandardCharsets.UTF_8);
            } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            catch (Exception | LinkageError ignored) { }
        }, "StatsRader-LunarProbe");
        thread.setDaemon(true); thread.start();
    }

    private static List<String> report(Instrumentation instrumentation) {
        List<String> lines = new ArrayList<>();
        lines.add("# StatsRader Lunar probe: class names and JVM flags only, no program arguments");
        lines.add("java.version=" + System.getProperty("java.version"));
        // JVM flags only; -D values are reduced to their names in case a launcher passes secrets that way.
        for (String flag : ManagementFactory.getRuntimeMXBean().getInputArguments()) {
            if (flag.startsWith("-XX:") || flag.startsWith("-javaagent") || flag.startsWith("--add-") || flag.startsWith("-Xm"))
                lines.add("jvm.flag=" + flag.replaceAll("(?i)(-javaagent:)[^=]*", "$1<path>"));
            else if (flag.startsWith("-D")) lines.add("jvm.property=" + flag.split("=", 2)[0]);
        }
        Class<?>[] loaded = instrumentation.getAllLoadedClasses();
        lines.add("classes.loaded=" + loaded.length);
        Map<String, Integer> packages = new TreeMap<>();
        Set<String> interesting = new TreeSet<>();
        for (Class<?> type : loaded) {
            String name = type.getName();
            int dot = name.lastIndexOf('.');
            String pkg = dot < 0 ? "<default>" : name.substring(0, Math.min(dot, nthDot(name, 3)));
            packages.merge(pkg, 1, Integer::sum);
            String simple = name.substring(dot + 1);
            if (name.startsWith("net.minecraft.client.Minecraft") || simple.contains("PlayerTab") || simple.contains("TabOverlay") ||
                simple.contains("GuiChat") || simple.contains("GuiIngame") || simple.contains("NetworkPlayerInfo") || simple.contains("FontRenderer") ||
                simple.contains("RenderManager") || simple.equals("ave") || simple.equals("awh") || simple.equals("awv") || simple.equals("bdc"))
                interesting.add(name + " @ " + loaderName(type));
        }
        packages.entrySet().stream().sorted((a, b) -> b.getValue() - a.getValue()).limit(40)
            .forEach(e -> lines.add("package." + e.getKey() + "=" + e.getValue()));
        interesting.stream().limit(200).forEach(name -> lines.add("candidate=" + name));
        // Member names of the classes StatsRader hooks on Badlion, to learn Lunar's method/field naming.
        // getDeclared* only reads metadata; no class is initialised and no game code runs.
        Set<String> wanted = Set.of("net.minecraft.client.Minecraft", "net.minecraft.client.gui.GuiPlayerTabOverlay",
            "net.minecraft.client.gui.GuiChat", "net.minecraft.client.gui.GuiNewChat", "net.minecraft.client.gui.GuiIngame",
            "net.minecraft.client.gui.GuiScreen", "net.minecraft.client.gui.FontRenderer", "net.minecraft.client.network.NetworkPlayerInfo",
            "net.minecraft.client.network.NetHandlerPlayClient", "net.minecraft.client.multiplayer.ServerData",
            "net.minecraft.client.multiplayer.WorldClient", "net.minecraft.world.World", "net.minecraft.entity.Entity",
            "net.minecraft.client.entity.EntityPlayerSP", "net.minecraft.client.renderer.EntityRenderer",
            "net.minecraft.client.renderer.entity.RenderManager", "net.minecraft.client.renderer.entity.Render",
            "net.minecraft.client.renderer.entity.RendererLivingEntity", "net.minecraft.client.renderer.entity.RenderPlayer",
            "net.minecraft.scoreboard.Scoreboard", "net.minecraft.scoreboard.ScorePlayerTeam", "net.minecraft.scoreboard.ScoreObjective",
            "net.minecraft.scoreboard.Score", "net.minecraft.client.renderer.GlStateManager");
        for (Class<?> type : loaded) {
            if (!wanted.contains(type.getName())) continue;
            lines.add("class=" + type.getName() + " extends " + (type.getSuperclass() == null ? "-" : type.getSuperclass().getName()));
            try {
                for (java.lang.reflect.Field field : type.getDeclaredFields())
                    lines.add("  field " + field.getName() + " : " + field.getType().getName());
                for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
                    StringJoiner params = new StringJoiner(",");
                    for (Class<?> p : method.getParameterTypes()) params.add(p.getName());
                    lines.add("  method " + method.getName() + "(" + params + ") : " + method.getReturnType().getName());
                }
            } catch (Throwable e) { lines.add("  members unavailable: " + e.getClass().getSimpleName()); }
        }
        return lines;
    }
    private static int nthDot(String name, int n) {
        int index = -1;
        for (int i = 0; i < n; i++) { int next = name.indexOf('.', index + 1); if (next < 0) return name.length(); index = next; }
        return index;
    }
    private static String loaderName(Class<?> type) {
        ClassLoader loader = type.getClassLoader();
        return loader == null ? "bootstrap" : loader.getClass().getName();
    }
}
