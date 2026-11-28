import java.nio.file.*;

/**
 * Runs as an ordinary Java program with the account-wide JAVA_TOOL_OPTIONS entry. The StatsRader agent is loaded
 * by the JVM but must leave this program completely alone: no startup thread and no log file.
 */
public class AutostartIgnoreTest {
    public static void main(String[] args) throws Exception {
        if (!Boolean.getBoolean("bedwarstab.autostart")) throw new AssertionError("test must run with the autostart entry");
        Thread.sleep(300);
        boolean thread = Thread.getAllStackTraces().keySet().stream().anyMatch(t -> t.getName().equals("BedwarsTab-Startup"));
        if (thread) throw new AssertionError("agent started its Minecraft watcher in a non-Minecraft program");
        Path data = Path.of(System.getProperty("bedwarstab.dataDir"));
        if (Files.exists(data.resolve("startup-" + ProcessHandle.current().pid() + ".log"))) throw new AssertionError("agent wrote a log for a non-Minecraft program");
        System.out.println("PASS: account-wide start option leaves other Java programs untouched");
    }
}
