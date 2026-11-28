package local.bedwarstab.forge;

import java.nio.file.Path;
import java.nio.file.Paths;
import local.bedwarstab.config.DataPaths;
import local.bedwarstab.core.ModStats;
import net.minecraft.client.Minecraft;
import net.minecraftforge.client.ClientCommandHandler;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

/** StatsRader for Forge 1.8.9: client-only, so servers never need it. */
@Mod(modid = StatsRaderMod.ID, name = "StatsRader", version = StatsRaderMod.VERSION,
    clientSideOnly = true, acceptedMinecraftVersions = "[1.8.9]")
public final class StatsRaderMod {
    public static final String ID = "statsrader";
    public static final String VERSION = "0.4.0";
    static final Logger LOG = LogManager.getLogger("StatsRader");
    private ModSettings settings;
    private volatile boolean openConfig;

    @Mod.EventHandler
    public void init(FMLInitializationEvent event) {
        try {
            Path root = dataRoot();
            final ModStats stats = new ModStats(root, LOG::info);
            settings = new ModSettings(root, stats);
            HypixelGuard guard = new HypixelGuard(settings);
            // Each feature starts on its own: one that fails leaves the others (and /config) working.
            feature("Tab table", () -> MinecraftForge.EVENT_BUS.register(new TabRenderer(stats, settings, guard)));
            feature("nametag stats", () -> MinecraftForge.EVENT_BUS.register(new NametagRenderer(stats, settings, guard)));
            feature("auto /who and alerts", () -> MinecraftForge.EVENT_BUS.register(new MatchWatcher(stats, guard)));
            MinecraftForge.EVENT_BUS.register(this);
            ClientCommandHandler.instance.registerCommand(new StatsRaderCommand(settings, () -> openConfig = true));
            Runtime.getRuntime().addShutdownHook(new Thread(stats::close, "StatsRader-Shutdown"));
            LOG.info("StatsRader {} loaded; settings in {}", VERSION, root);
        } catch (Exception | LinkageError e) {
            // Never break the game: without settings the mod simply stays inactive.
            LOG.error("StatsRader could not start and stays inactive", e);
        }
    }

    private static void feature(String name, Runnable start) {
        try { start.run(); }
        catch (RuntimeException | LinkageError e) { LOG.error("StatsRader feature unavailable: " + name, e); }
    }

    /** Same folder as the desktop app on Windows, so keys and choices are shared; a home folder elsewhere. */
    private static Path dataRoot() {
        String local = System.getenv("LOCALAPPDATA");
        return local != null && !local.trim().isEmpty() ? DataPaths.directory() : Paths.get(System.getProperty("user.home"), ".statsrader");
    }

    /** Commands run while the chat is still closing; open the settings one tick later so they stay open. */
    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !openConfig) return;
        openConfig = false;
        Minecraft.getMinecraft().displayGuiScreen(new ConfigScreen(settings));
    }
}
