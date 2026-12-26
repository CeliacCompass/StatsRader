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
 * nicked, and players blacklisted for cheating. Also prints the answers to /statsbw. Runs on the client tick; the stats themselves are fetched in the background.
 */
final class MatchWatcher {
    private final Minecraft mc = Minecraft.getMinecraft();
    private final ModStats stats;
    private final HypixelGuard guard;
    private final ModStats.Rounds rounds = new ModStats.Rounds();
    private final Set<UUID> evaluated = new HashSet<UUID>();
    /** Players whose blacklist answers are in (and reported, when one of them is for cheating). */
    private final Set<UUID> listChecked = new HashSet<UUID>();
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
        try { for (String line : stats.lookupLines()) print(line); check(now); }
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
            alertWorld = world; roundActive = true; evaluated.clear(); listChecked.clear();
            StatsRaderMod.LOG.info("Auto /who sent after Bed Wars match sidebar detected");
        }
        if (roundActive && alertWorld == world) checkPlayers();
        else if (alertWorld != null && alertWorld != world) clear();
    }

    private void checkPlayers() {
        if (mc.getNetHandler() == null) return;
        for (NetworkPlayerInfo info : mc.getNetHandler().getPlayerInfoMap()) {
            UUID uuid = info.getGameProfile().getId();
            if (uuid == null || (evaluated.contains(uuid) && listChecked.contains(uuid))) continue;
            stats.requestAlertStats(uuid);
            String name = info.getGameProfile().getName();
            if (!listChecked.contains(uuid)) {
                String line = stats.cheaterLine(uuid, teamColor(info) + name);
                if (line != null) listChecked.add(uuid);
                if (line != null && !line.isEmpty()) { evaluated.add(uuid); print(line); } // already contains the stats
            }
            if (evaluated.contains(uuid)) continue;
            ModStats.Alert alert = stats.alert(uuid);
            if (alert == null) {
                String state = stats.alertState(uuid);
                if ("npc".equals(state)) { evaluated.add(uuid); continue; }
                if ("nick_or_unavailable".equals(state)) {
                    evaluated.add(uuid);
                    print(ModStats.CHAT_PREFIX + teamColor(info) + name + " §7is §enicked§7.");
                }
                continue; // still loading or a temporary API error: checked again next time
            }
            evaluated.add(uuid);
            if (alert.qualifies) print(ModStats.CHAT_PREFIX + teamColor(info) + name + " " + alert.text);
        }
    }

    /** "/statsbw NAME"; the answer is printed by a later tick. */
    void lookup(String name) {
        UUID online = null; String color = "§f", shown = name;
        if (mc.getNetHandler() != null) for (NetworkPlayerInfo info : mc.getNetHandler().getPlayerInfoMap()) {
            UUID uuid = info.getGameProfile().getId();
            String found = info.getGameProfile().getName();
            if (uuid == null || uuid.version() == 2 || !name.equalsIgnoreCase(found)) continue;
            online = uuid; shown = found; color = teamColor(info); break;
        }
        stats.startLookup(shown, online, color);
        nextCheck = 0;
    }

    private void print(String message) {
        if (mc.thePlayer != null) mc.thePlayer.addChatMessage(new ChatComponentText(message));
    }

    /** The player's name colour in the Tab list. */
    private static String teamColor(NetworkPlayerInfo info) {
        ScorePlayerTeam team = info.getPlayerTeam();
        return team == null ? "§f" : ModStats.teamColor(team.getRegisteredName(), team.getColorPrefix());
    }

    private void clear() { alertWorld = null; roundActive = false; evaluated.clear(); listChecked.clear(); }
}
