package local.bedwarstab.forge;

import java.util.*;
import local.bedwarstab.core.ModStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.scoreboard.Score;
import net.minecraft.scoreboard.ScoreObjective;
import net.minecraft.scoreboard.ScorePlayerTeam;
import net.minecraft.scoreboard.Scoreboard;
import net.minecraft.util.ChatComponentText;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;

/**
 * Same behaviour as the Badlion version: sends /who once when a Bed Wars round starts (recognised from the sidebar),
 * then announces every player above 400 stars or 5 FKDR once per round, and players Hypixel has no profile for as
 * nicked. Runs on the client tick; the stats themselves are fetched in the background.
 */
final class MatchWatcher {
    private final Minecraft mc = Minecraft.getMinecraft();
    private final ModStats stats;
    private final HypixelGuard guard;
    private final ModStats.Rounds rounds = new ModStats.Rounds();
    private final Set<UUID> evaluated = new HashSet<UUID>();
    private World alertWorld;
    private boolean roundActive;
    private long nextCheck;

    MatchWatcher(ModStats stats, HypixelGuard guard) { this.stats = stats; this.guard = guard; }

    @SubscribeEvent
    public void onTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        long now = System.currentTimeMillis();
        if (now < nextCheck) return;
        nextCheck = now + 250;
        try { check(now); }
        catch (RuntimeException e) { StatsRaderMod.LOG.warn("Match check failed: {}", e.getClass().getSimpleName()); }
    }

    private void check(long now) {
        World world = mc.theWorld;
        boolean hypixel = guard.onHypixel();
        if (!hypixel || world == null || mc.thePlayer == null) { rounds.started(null, false, "", Collections.<String>emptyList(), now); clear(); return; }
        Scoreboard board = world.getScoreboard();
        ScoreObjective sidebar = board.getObjectiveInDisplaySlot(1);
        String title = sidebar == null ? "" : sidebar.getDisplayName();
        List<String> lines = new ArrayList<String>();
        if (sidebar != null) {
            for (Score score : board.getSortedScores(sidebar)) {
                String name = score.getPlayerName();
                if (name == null || name.startsWith("#")) continue;
                lines.add(ScorePlayerTeam.formatPlayerName(board.getPlayersTeam(name), name));
            }
            if (lines.size() > 15) lines = lines.subList(lines.size() - 15, lines.size());
        }
        if (ModStats.Rounds.waiting(title, lines)) clear();
        if (rounds.started(world, true, title, lines, now)) {
            mc.thePlayer.sendChatMessage("/who");
            alertWorld = world; roundActive = true; evaluated.clear();
            StatsRaderMod.LOG.info("Auto /who sent after Bed Wars match sidebar detected");
        }
        if (roundActive && alertWorld == world) checkPlayers();
        else if (alertWorld != null && alertWorld != world) clear();
    }

    private void checkPlayers() {
        if (mc.getNetHandler() == null) return;
        for (NetworkPlayerInfo info : mc.getNetHandler().getPlayerInfoMap()) {
            UUID uuid = info.getGameProfile().getId();
            if (uuid == null || evaluated.contains(uuid)) continue;
            stats.requestAlertStats(uuid);
            ModStats.Alert alert = stats.alert(uuid);
            String name = info.getGameProfile().getName();
            if (alert == null) {
                if ("nick_or_unavailable".equals(stats.alertState(uuid))) {
                    evaluated.add(uuid);
                    print("§e[" + name + "] §7ist genickt.");
                }
                continue; // still loading or a temporary API error: checked again next time
            }
            evaluated.add(uuid);
            if (alert.qualifies) print("§b[" + name + "] §f" + alert.fkdr + "/" + alert.stars + " §7[" + team(info) + "]");
        }
    }

    private void print(String message) {
        if (mc.thePlayer != null) mc.thePlayer.addChatMessage(new ChatComponentText(message));
    }

    /** Team colour from the team name or prefix, like the Badlion version. */
    private static String team(NetworkPlayerInfo info) {
        ScorePlayerTeam team = info.getPlayerTeam();
        if (team == null) return "?";
        String registered = team.getRegisteredName().toLowerCase(Locale.ROOT), prefix = team.getColorPrefix().toLowerCase(Locale.ROOT);
        String[] colors = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};
        String[] codes = {"§c", "§9", "§a", "§e", "§b", "§f", "§d", "§7"};
        for (String color : colors) if (registered.contains(color) || prefix.contains(color)) return capitalize(color);
        for (int i = 0; i < codes.length; i++) if (prefix.contains(codes[i])) return capitalize(colors[i]);
        return team.getRegisteredName().trim().isEmpty() ? "?" : team.getRegisteredName();
    }
    private static String capitalize(String value) { return Character.toUpperCase(value.charAt(0)) + value.substring(1); }

    private void clear() { alertWorld = null; roundActive = false; evaluated.clear(); }
}
