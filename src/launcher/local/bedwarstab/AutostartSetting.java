package local.bedwarstab;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

/**
 * Optional account-wide setting: keeps the StatsRader entry in the user's JAVA_TOOL_OPTIONS, so Badlion started
 * from its own shortcut loads the agent too and Inject works without starting Badlion from this app.
 *
 * Only the StatsRader entry is added or removed; other content of the variable is kept. The value is handed to
 * PowerShell through an environment variable, never inside the command text. Windows is notified of the change,
 * so programs started afterwards see it (an already running Badlion must be closed completely first).
 */
final class AutostartSetting {
    static final String VARIABLE = "JAVA_TOOL_OPTIONS";
    private static final String VALUE = "STATSRADER_VALUE";
    private AutostartSetting() { }

    static boolean enabled() throws IOException { return BadlionStartup.hasAutostart(read()); }
    static void enable(Path distribution) throws IOException { write(BadlionStartup.autostartOptions(distribution, read())); }
    static void disable() throws IOException { write(BadlionStartup.withoutOwnEntry(read())); }
    /** Points an enabled setting at this app version; returns true when it had to be changed. */
    static boolean refresh(Path distribution) throws IOException {
        String current = read();
        if (!BadlionStartup.hasAutostart(current)) return false;
        String updated = BadlionStartup.autostartOptions(distribution, current);
        if (updated.equals(current)) return false;
        write(updated); return true;
    }

    private static String read() throws IOException { return read(VARIABLE); }
    private static void write(String value) throws IOException { write(VARIABLE, value); }

    /** Variable name is a constant chosen by this code, never user input. */
    static String read(String variable) throws IOException {
        return powershell("[Console]::OutputEncoding = [Text.Encoding]::UTF8; " +
            "[Console]::Out.Write([Environment]::GetEnvironmentVariable('" + variable + "', 'User'))", null).replace(String.valueOf((char) 0xFEFF), "").trim();
    }
    /** An empty value deletes the variable instead of leaving an empty one behind. */
    static void write(String variable, String value) throws IOException {
        powershell("$v = $env:" + VALUE + "; if ([string]::IsNullOrWhiteSpace($v)) { $v = $null }; " +
            "[Environment]::SetEnvironmentVariable('" + variable + "', $v, 'User')", value);
    }
    private static String powershell(String script, String value) throws IOException {
        String windows = System.getenv("SystemRoot");
        if (windows == null) throw new IOException("Nur unter Windows verfügbar");
        ProcessBuilder builder = new ProcessBuilder(Path.of(windows, "System32", "WindowsPowerShell", "v1.0", "powershell.exe").toString(),
            "-NoProfile", "-NonInteractive", "-ExecutionPolicy", "Bypass", "-Command", script);
        builder.environment().put(VALUE, value == null ? "" : value);
        builder.redirectErrorStream(true);
        Process process = builder.start();
        try {
            byte[] output = process.getInputStream().readAllBytes();
            if (!process.waitFor(30, TimeUnit.SECONDS)) { process.destroyForcibly(); throw new IOException("Windows hat nicht rechtzeitig geantwortet"); }
            if (process.exitValue() != 0) throw new IOException("Windows-Einstellung konnte nicht geändert werden");
            return new String(output, StandardCharsets.UTF_8);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt(); process.destroyForcibly(); throw new IOException("Abgebrochen", e);
        }
    }
}
