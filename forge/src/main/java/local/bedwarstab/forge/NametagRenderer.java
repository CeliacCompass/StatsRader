package local.bedwarstab.forge;

import java.lang.reflect.Method;
import java.util.UUID;
import local.bedwarstab.core.ModStats;
import net.minecraft.client.entity.EntityOtherPlayerMP;
import net.minecraft.client.renderer.entity.Render;
import net.minecraft.client.renderer.entity.RendererLivingEntity;
import net.minecraft.entity.Entity;
import net.minecraft.entity.EntityLivingBase;
import net.minecraftforge.client.event.RenderLivingEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/**
 * Draws stars and FKDR as an extra line below a player's normal nametag, without changing the nametag itself.
 * Uses Minecraft's own visibility rule (canRenderName), so invisible players and hidden team names never get a
 * line: the mod must not reveal anything the game hides.
 */
final class NametagRenderer {
    private final ModStats stats;
    private final ModSettings settings;
    private final HypixelGuard guard;
    private final Method canRenderName, renderLivingLabel;

    NametagRenderer(ModStats stats, ModSettings settings, HypixelGuard guard) {
        this.stats = stats; this.settings = settings; this.guard = guard;
        // Development names first, then the SRG names of the released game (checked against the 1.8.9 srg mappings).
        canRenderName = ReflectionHelper.findMethod(RendererLivingEntity.class, null,
            new String[]{"canRenderName", "func_177070_b"}, EntityLivingBase.class);
        renderLivingLabel = ReflectionHelper.findMethod(Render.class, null,
            new String[]{"renderLivingLabel", "func_147906_a"}, Entity.class, String.class, double.class, double.class, double.class, int.class);
    }

    @SubscribeEvent
    public void onName(RenderLivingEvent.Specials.Post<EntityLivingBase> event) {
        if (!(event.entity instanceof EntityOtherPlayerMP) || !settings.nametagStats() || !guard.onHypixel()) return;
        EntityOtherPlayerMP player = (EntityOtherPlayerMP) event.entity;
        if (player.isSneaking()) return;
        UUID id = player.getUniqueID();
        if (id == null || id.version() == 2) return; // Hypixel NPCs
        try {
            if (!(Boolean) canRenderName.invoke(event.renderer, player)) return;
            String line = stats.nametagLine(id);
            if (line == null || line.isEmpty()) return;
            // 0.25 blocks below the name, the same spacing as the Badlion version.
            renderLivingLabel.invoke(event.renderer, player, line, event.x, event.y - 0.25d, event.z, 64);
        } catch (ReflectiveOperationException | RuntimeException e) {
            StatsRaderMod.LOG.debug("Nametag line skipped: {}", e.getClass().getSimpleName());
        }
    }
}
