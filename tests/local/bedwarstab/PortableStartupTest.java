package local.bedwarstab;

import java.nio.file.*;
import java.util.*;
import local.bedwarstab.config.DisplaySettings;

/** No Badlion process is started; checks portable path handling and local discovery. */
public class PortableStartupTest {
    public static void main(String[] args) throws Exception {
        Path test = Files.createTempDirectory(Path.of(args[0]), "portable startup ü ");
        Path root = test.resolve("App Version ü"); Files.createDirectories(root.resolve("dist"));
        for (String file : List.of("agent.jar", "core.jar", "bridge.jar", "screens.jar")) Files.createFile(root.resolve("dist/" + file));
        String options = BadlionStartup.startupOptions(root, "-Duser.option=yes");
        if (!options.startsWith("-Duser.option=yes ") || !options.contains("\"-Dbedwarstab.manualActivation=true\"") ||
            !options.endsWith("=" + root.toRealPath() + "\"")) throw new AssertionError("portable startup options not quoted/preserved");
        Path badlion = test.resolve("Custom install/Badlion Client.exe"); Files.createDirectories(badlion.getParent()); Files.createFile(badlion);
        Path settings = test.resolve("settings");
        DisplaySettings.update(settings, p -> { p.setProperty("badlionLauncher", badlion.toString()); p.setProperty("hypixelKey", "fake-test-key"); });
        if (!badlion.equals(BadlionStartup.find(settings))) throw new AssertionError("custom installation lookup");
        if (BadlionStartup.validExecutable(root.resolve("dist/agent.jar"))) throw new AssertionError("wrong executable accepted");
        if (!BadlionStartup.isClientProcess("C:\\Custom\\Badlion Client.exe") ||
            !BadlionStartup.isClientProcess("C:\\Data\\Badlion Client\\jdk-17\\bin\\javaw.exe") ||
            BadlionStartup.isClientProcess("C:\\OtherApp\\javaw.exe")) throw new AssertionError("existing-client detection");
        if (!"fake-test-key".equals(DisplaySettings.read(settings).getProperty("hypixelKey"))) throw new AssertionError("discovery modified keys");
        try { BadlionStartup.startupOptions(test, null); throw new AssertionError("incomplete package accepted"); }
        catch (java.io.IOException expected) { }

        // Account-wide setting: our entry is added once, replaced on updates and removed without touching other content.
        String other = "-Duser.option=yes \"-javaagent:C:\\Other Tool\\agent.jar\"";
        String autostart = BadlionStartup.autostartOptions(root, other);
        if (!autostart.startsWith(other + " ") || !BadlionStartup.hasAutostart(autostart)) throw new AssertionError("autostart entry not appended");
        if (!BadlionStartup.autostartOptions(root, autostart).equals(autostart)) throw new AssertionError("autostart entry duplicated");
        if (!BadlionStartup.withoutOwnEntry(autostart).equals(other)) throw new AssertionError("disabling removed foreign content");
        if (!BadlionStartup.withoutOwnEntry(BadlionStartup.autostartOptions(root, null)).isEmpty()) throw new AssertionError("disabling left our entry");
        String viaButton = BadlionStartup.startupOptions(root, autostart);
        if (BadlionStartup.hasAutostart(viaButton) || viaButton.split("bedwarstab.manualActivation", -1).length != 2 || !viaButton.startsWith(other))
            throw new AssertionError("app start with the setting enabled must load the agent exactly once");
        // The agent ignores every Java program except Badlion's Minecraft 1.8.9.
        if (!Boot.isMinecraft189("net.minecraft.client.main.Main --version 1.8.9 --gameDir C:\\mc", "C:\\x\\BLClient.jar") ||
            !Boot.isMinecraft189("net.minecraft.client.main.Main --username x", "C:\\versions\\BLClient\\PRODUCTION4\\1.8.9\\BLClient.jar") ||
            Boot.isMinecraft189("net.minecraft.client.main.Main --version 1.21.1", "C:\\versions\\BLClient\\PRODUCTION4\\1.21.1\\BLClient.jar") ||
            Boot.isMinecraft189("com.intellij.idea.Main", "C:\\idea\\lib\\app.jar") ||
            Boot.isMinecraft189("", "")) throw new AssertionError("Minecraft 1.8.9 detection");
        if (!LunarProbe.isLunar189("com.moonsworth.lunar.genesis.Genesis --version 1.8.9 --launcherVersion 3") ||
            LunarProbe.isLunar189("com.moonsworth.lunar.genesis.Genesis --version 1.21.4") ||
            LunarProbe.isLunar189("net.minecraft.client.main.Main --version 1.8.9")) throw new AssertionError("Lunar 1.8.9 detection");
        // Java 8 programs (e.g. Forge 1.8.9) load agent.jar too: the entry point must be Java 8 bytecode and skip them.
        if (PremainGate.supported("1.8") || PremainGate.supported("11") || !PremainGate.supported("17") || !PremainGate.supported("21") ||
            PremainGate.supported(null) || PremainGate.supported("x")) throw new AssertionError("Java version gate");
        try (java.util.jar.JarFile agent = new java.util.jar.JarFile(Path.of(args[0], "dist", "agent.jar").toFile())) {
            if (!"local.bedwarstab.PremainGate".equals(agent.getManifest().getMainAttributes().getValue("Premain-Class")))
                throw new AssertionError("agent.jar must start through the Java 8 gate");
            byte[] gate = agent.getInputStream(agent.getJarEntry("local/bedwarstab/PremainGate.class")).readAllBytes();
            if (((gate[6] & 0xFF) << 8 | (gate[7] & 0xFF)) != 52) throw new AssertionError("gate is not Java 8 bytecode");
        }
        // A running Minecraft started without StatsRader is recognised before Inject fails.
        Path data = Files.createDirectories(test.resolve("game data"));
        java.time.Instant now = java.time.Instant.now(), started = now.minusSeconds(60);
        long pid = 999_999_001L;
        if (Launcher.link(data, pid, now.minusSeconds(3), now) != Launcher.GameLink.STARTING) throw new AssertionError("fresh game reported too early");
        if (Launcher.link(data, pid, started, now) != Launcher.GameLink.WITHOUT_STATSRADER) throw new AssertionError("game without StatsRader not recognised");
        Path log = data.resolve("startup-" + pid + ".log"); Files.writeString(log, "Startup agent loaded");
        Files.setLastModifiedTime(log, java.nio.file.attribute.FileTime.from(started.minusSeconds(3600)));
        if (Launcher.link(data, pid, started, now) != Launcher.GameLink.WITHOUT_STATSRADER) throw new AssertionError("old log of a reused PID counted");
        Files.setLastModifiedTime(log, java.nio.file.attribute.FileTime.from(started.plusSeconds(1)));
        if (Launcher.link(data, pid, started, now) != Launcher.GameLink.STARTING) throw new AssertionError("game with StatsRader still loading misreported");
        System.out.println("PASS: portable startup paths, custom Badlion discovery, existing-client detection, settings preservation, account-wide start option and game link state");
    }
}
