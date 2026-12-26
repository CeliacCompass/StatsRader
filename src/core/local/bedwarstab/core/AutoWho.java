package local.bedwarstab.core;

import java.lang.reflect.*;
import java.util.*;
import local.bedwarstab.config.ServerHosts;

/** Called only at the end of Minecraft's client tick, never from an API worker. */
final class AutoWho implements AutoCloseable {
    private final Field world, player, address, hud;
    private final Method server, scoreboard, objective, title, scores, scoreName, team, format, send;
    private final Method network, playerInfoList, profile, profileName, profileId, localChat, printChat, chatHistory;
    private final Method infoTeam, teamName, teamPrefix;
    private final Constructor<?> chatText;
    private final RoundStartTracker rounds = new RoundStartTracker();
    private final ServerHosts hosts;
    private final StatsService stats;
    private final Set<UUID> evaluated = new HashSet<>();
    private final Set<UUID> requested = new HashSet<>();
    /** Players whose blacklist answers are in (and reported, when one of them is for cheating). */
    private final Set<UUID> listChecked = new HashSet<>();
    private final StatsLookup lookups;
    private Object alertWorld;
    private boolean alertRoundActive;
    private long nextCheck;
    private boolean closed, reportedFailure;
    private volatile String alertState = "waiting_server";
    private volatile boolean roundMessageSent;
    private volatile long matchStarts, playersSeen, statsRequested, statsReady, statsPending, statsErrors, qualified, nickedPlayers, messagesSent;

    AutoWho(ClassLoader loader) throws ReflectiveOperationException {
        this(loader, ServerHosts.parse(""), null);
    }
    AutoWho(ClassLoader loader, ServerHosts hosts) throws ReflectiveOperationException {
        this(loader, hosts, null);
    }
    AutoWho(ClassLoader loader, ServerHosts hosts, StatsService stats) throws ReflectiveOperationException {
        this.hosts = hosts;
        this.stats = stats;
        lookups = stats == null ? null : new StatsLookup(stats);
        Class<?> mc = Class.forName("ave", false, loader);
        world = mc.getField("f"); player = mc.getField("h");
        server = mc.getMethod("D"); address = server.getReturnType().getField("b");
        scoreboard = world.getType().getMethod("Z");
        Class<?> board = scoreboard.getReturnType(), obj = Class.forName("auk", false, loader);
        objective = board.getMethod("a", int.class); title = obj.getMethod("d");
        scores = board.getMethod("i", obj);
        scoreName = Class.forName("aum", false, loader).getMethod("e");
        team = board.getMethod("h", String.class);
        format = Class.forName("aul", false, loader).getMethod("a", Class.forName("auq", false, loader), String.class);
        send = player.getType().getMethod("e", String.class);

        network = mc.getMethod("u");
        Class<?> networkType = network.getReturnType(), infoType = Class.forName("bdc", false, loader);
        playerInfoList = networkType.getMethod("d");
        profile = infoType.getMethod("a");
        Class<?> profileType = profile.getReturnType();
        profileName = profileType.getMethod("getName"); profileId = profileType.getMethod("getId");
        infoTeam = infoType.getMethod("i");
        Class<?> teamType = infoTeam.getReturnType();
        teamName = teamType.getMethod("b"); teamPrefix = teamType.getMethod("e");
        hud = mc.getField("q");
        Method chatGetter = hud.getType().getMethod("d");
        Class<?> chatType = chatGetter.getReturnType();
        // GuiNewChat.printChatMessage(IChatComponent) with a ChatComponentText. GuiNewChat.a(String) is
        // addToSentMessages: it only fills the arrow-key history, so alerts there never appear in the chat.
        localChat = chatGetter; printChat = chatType.getMethod("a", Class.forName("eu", false, loader));
        chatHistory = chatType.getMethod("a", String.class);
        chatText = Class.forName("fa", false, loader).getConstructor(String.class);
    }
    synchronized void tick(Object minecraft) {
        if (closed) return;
        long now = System.nanoTime() / 1_000_000;
        if (now < nextCheck) return;
        nextCheck = now + 250;
        try {
            if (lookups != null) for (String line : lookups.poll()) print(minecraft, line);
            Object currentWorld = world.get(minecraft), currentPlayer = player.get(minecraft), data = server.invoke(minecraft);
            boolean hypixel = data != null && hosts.allows(String.valueOf(address.get(data)));
            if (!hypixel || currentWorld == null || currentPlayer == null) {
                rounds.observe(null, false, RoundStartTracker.Phase.OTHER, now);
                clearAlerts();
                alertState = "waiting_server";
                return;
            }
            Object board = scoreboard.invoke(currentWorld), sidebar = objective.invoke(board, 1);
            List<String> lines = new ArrayList<>();
            String heading = "";
            if (sidebar != null) {
                heading = (String) title.invoke(sidebar);
                for (Object score : (Collection<?>) scores.invoke(board, sidebar)) {
                    String name = (String) scoreName.invoke(score);
                    if (name == null || name.startsWith("#")) continue;
                    lines.add((String) format.invoke(null, team.invoke(board, name), name));
                }
                if (lines.size() > 15) lines = lines.subList(lines.size() - 15, lines.size());
            }
            RoundStartTracker.Phase phase = RoundStartTracker.phase(heading, lines);
            boolean started = rounds.observe(currentWorld, true, phase, now);
            if (phase == RoundStartTracker.Phase.WAITING) { clearAlerts(); alertState = "waiting_match"; }
            if (started) {
                send.invoke(currentPlayer, "/who");
                alertWorld = currentWorld;
                alertRoundActive = true;
                evaluated.clear();
                requested.clear();
                listChecked.clear();
                roundMessageSent = false;
                matchStarts++;
                alertState = "match_started";
                Agent.log("Auto /who sent after Bedwars match sidebar detected");
            }
            if (alertRoundActive && alertWorld == currentWorld) checkPlayers(minecraft);
            else if (alertWorld != null && alertWorld != currentWorld) clearAlerts();
        } catch (ReflectiveOperationException | RuntimeException e) {
            alertState = "hook_error_" + e.getClass().getSimpleName();
            if (!reportedFailure) { reportedFailure = true; Agent.log("Auto /who or lobby alert failed: " + e.getClass().getSimpleName()); }
        }
    }
    private void checkPlayers(Object minecraft) throws ReflectiveOperationException {
        if (stats == null) { alertState = "stats_service_unavailable"; return; }
        Object connection = network.invoke(minecraft);
        Collection<?> online = (Collection<?>) playerInfoList.invoke(connection);
        playersSeen = online.size();
        if (online.isEmpty()) { alertState = "no_players_in_tab_list"; return; }
        int ready = 0, pending = 0, errors = 0, matches = 0;
        for (Object info : online) {
            Object gameProfile = profile.invoke(info);
            UUID uuid = (UUID) profileId.invoke(gameProfile);
            if (uuid == null || (evaluated.contains(uuid) && listChecked.contains(uuid))) continue;
            if (requested.add(uuid)) statsRequested++;
            stats.requestAlertStats(uuid);
            if (!listChecked.contains(uuid)) {
                String line = stats.cheaterLine(uuid, teamColor(info) + profileName.invoke(gameProfile));
                if (line != null) listChecked.add(uuid);
                if (line != null && !line.isEmpty()) {
                    evaluated.add(uuid); // this line already contains the stats
                    print(minecraft, line);
                    messagesSent++;
                    roundMessageSent = true;
                    Agent.log("Lobby blacklist alert message displayed (player details omitted)");
                }
            }
            if (evaluated.contains(uuid)) continue;
            StatsService.AlertStats values = stats.alertStats(uuid);
            if (values == null) {
                String state = stats.alertState(uuid);
                if (state.equals("pending")) pending++;
                else if (state.equals("npc")) evaluated.add(uuid);
                else if (state.equals("nick_or_unavailable")) {
                    evaluated.add(uuid);
                    nickedPlayers++;
                    String name = String.valueOf(profileName.invoke(gameProfile));
                    print(minecraft, StatsService.CHAT_PREFIX + teamColor(info) + name + " §7is §enicked§7.");
                    messagesSent++;
                    roundMessageSent = true;
                    Agent.log("Lobby nick alert message displayed (player details omitted)");
                }
                else errors++;
                continue;
            }
            ready++;
            evaluated.add(uuid);
            if (!values.qualifies()) continue;
            matches++;
            String name = String.valueOf(profileName.invoke(gameProfile));
            String message = StatsService.CHAT_PREFIX + teamColor(info) + name + " " + values.coloredText();
            print(minecraft, message);
            messagesSent++;
            roundMessageSent = true;
            Agent.log("Lobby alert message displayed (player details omitted)");
        }
        statsReady = ready; statsPending = pending; statsErrors = errors; qualified = matches;
        if (matches > 0 || roundMessageSent) alertState = "alert_sent";
        else if (pending > 0) alertState = "waiting_for_hypixel_stats";
        else if (errors > 0) alertState = "hypixel_stats_error";
        else if (ready > 0 || !evaluated.isEmpty()) alertState = "no_players_over_threshold";
        else if (!alertState.startsWith("hook_error_")) alertState = "no_unchecked_players";
    }
    /** "/statsbw NAME" typed in the chat; the answer is printed by a later tick. */
    synchronized void lookup(Object minecraft, String typed, String name) throws ReflectiveOperationException {
        if (closed || lookups == null) return;
        // Like any other command, it can be recalled with the arrow keys.
        chatHistory.invoke(localChat.invoke(hud.get(minecraft)), typed);
        UUID online = null; String color = "§f", shown = name;
        Object connection = network.invoke(minecraft);
        if (connection != null) for (Object info : (Collection<?>) playerInfoList.invoke(connection)) {
            Object gameProfile = profile.invoke(info);
            String found = String.valueOf(profileName.invoke(gameProfile));
            UUID uuid = (UUID) profileId.invoke(gameProfile);
            if (!found.equalsIgnoreCase(name) || uuid == null || uuid.version() == 2) continue;
            online = uuid; shown = found; color = teamColor(info); break;
        }
        lookups.start(shown, online, color);
        nextCheck = 0;
    }
    /** Shows a local message in the chat window; nothing is sent to the server. */
    private void print(Object minecraft, String message) throws ReflectiveOperationException {
        printChat.invoke(localChat.invoke(hud.get(minecraft)), chatText.newInstance(message));
    }
    /** The player's name colour in the Tab list (team prefix colour). */
    private String teamColor(Object info) throws ReflectiveOperationException {
        Object team = infoTeam.invoke(info);
        if (team == null) return "§f";
        return StatsService.teamColor(String.valueOf(teamName.invoke(team)), String.valueOf(teamPrefix.invoke(team)));
    }
    private void clearAlerts() { alertWorld = null; alertRoundActive = false; evaluated.clear(); requested.clear(); listChecked.clear(); }
    synchronized Properties diagnostics() {
        Properties p = new Properties();
        p.setProperty("alerts.state", alertState);
        p.setProperty("alerts.matchStarts", Long.toString(matchStarts));
        p.setProperty("alerts.playersSeen", Long.toString(playersSeen));
        p.setProperty("alerts.statsRequested", Long.toString(statsRequested));
        p.setProperty("alerts.statsReady", Long.toString(statsReady));
        p.setProperty("alerts.statsPending", Long.toString(statsPending));
        p.setProperty("alerts.statsErrors", Long.toString(statsErrors));
        p.setProperty("alerts.qualifying", Long.toString(qualified));
        p.setProperty("alerts.nickedPlayers", Long.toString(nickedPlayers));
        p.setProperty("alerts.messagesSent", Long.toString(messagesSent));
        p.setProperty("alerts.roundActive", Boolean.toString(alertRoundActive));
        p.setProperty("alerts.messageSentThisRound", Boolean.toString(roundMessageSent));
        return p;
    }
    public synchronized void close() { closed = true; clearAlerts(); }
}
