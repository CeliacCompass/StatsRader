package local.bedwarstab.config;
import java.nio.file.Path;

public final class DataPaths {
    private DataPaths() { }
    public static Path directory() {
        String override = System.getProperty("bedwarstab.dataDir");
        if (override != null) return java.nio.file.Paths.get(override).toAbsolutePath();
        String local = System.getenv("LOCALAPPDATA");
        if (local == null || local.trim().isEmpty()) throw new IllegalStateException("Windows LOCALAPPDATA is missing");
        return java.nio.file.Paths.get(local, "BedwarsTab");
    }
}
