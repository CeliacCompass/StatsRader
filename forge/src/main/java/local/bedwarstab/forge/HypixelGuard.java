package local.bedwarstab.forge;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;

/** StatsRader only acts on Hypixel and on the proxy addresses saved in the shared settings (e.g. free.stopthelag.lol). */
final class HypixelGuard {
    private final ModSettings settings;
    HypixelGuard(ModSettings settings) { this.settings = settings; }

    boolean onHypixel() {
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.isSingleplayer() || mc.theWorld == null) return false;
        ServerData server = mc.getCurrentServerData();
        return server != null && settings.hosts().allows(server.serverIP);
    }
}
