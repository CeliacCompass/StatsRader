package local.bedwarstab.forge;

import java.io.IOException;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.ChatComponentText;

/**
 * Client-side only: handled by Forge before anything is sent to the server, so keys typed here never reach Hypixel.
 * /config opens the settings like the Badlion version; the subcommands set up players without the desktop app.
 */
final class StatsRaderCommand extends CommandBase {
    private static final Map<String, String> MODES = new LinkedHashMap<String, String>();
    static {
        MODES.put("overall", "overall"); MODES.put("solo", "eight_one"); MODES.put("doubles", "eight_two");
        MODES.put("3s", "four_three"); MODES.put("4s", "four_four"); MODES.put("4v4", "two_four");
    }
    private final ModSettings settings;
    private final Runnable openConfig;

    StatsRaderCommand(ModSettings settings, Runnable openConfig) { this.settings = settings; this.openConfig = openConfig; }

    @Override public String getCommandName() { return "statsrader"; }
    @Override public List<String> getCommandAliases() { return Arrays.asList("config", "bwconfig"); }
    @Override public String getCommandUsage(ICommandSender sender) { return "/statsrader [key|urchin|mode|server|help]"; }
    @Override public boolean canCommandSenderUseCommand(ICommandSender sender) { return true; }

    @Override public void processCommand(ICommandSender sender, String[] args) {
        if (args.length == 0) { openConfig.run(); return; }
        String action = args[0].toLowerCase(Locale.ROOT);
        try {
            if (action.equals("key") && args.length == 2) {
                settings.setKey("hypixelKey", args[1].trim());
                say(sender, "§aHypixel-Key gespeichert §7(nur lokal auf diesem PC)");
            } else if (action.equals("urchin") && args.length == 2) {
                settings.setKey("urchinKey", args[1].trim());
                say(sender, "§aUrchin-Key gespeichert §7(nur lokal auf diesem PC)");
            } else if (action.equals("mode") && args.length == 2 && MODES.containsKey(args[1].toLowerCase(Locale.ROOT))) {
                settings.setMode(MODES.get(args[1].toLowerCase(Locale.ROOT)));
                say(sender, "§aBedwars-Modus gespeichert: §f" + args[1]);
            } else if (action.equals("server") && args.length == 2) {
                settings.addServer(args[1]);
                say(sender, "§aZusätzliche Hypixel-Adresse gespeichert: §f" + args[1]);
            } else help(sender);
        } catch (IOException | IllegalArgumentException e) {
            say(sender, "§cKonnte nicht gespeichert werden: " + e.getMessage());
        }
    }

    private static void help(ICommandSender sender) {
        say(sender, "§a§lStatsRader");
        say(sender, "§f/config §7– Einstellungen öffnen");
        say(sender, "§f/statsrader key <Hypixel-Key> §7– API-Key speichern");
        say(sender, "§f/statsrader urchin <Urchin-Key> §7– Urchin-Key speichern");
        say(sender, "§f/statsrader mode <overall|solo|doubles|3s|4s|4v4>");
        say(sender, "§f/statsrader server <Adresse> §7– Proxy wie free.stopthelag.lol erlauben");
    }
    private static void say(ICommandSender sender, String text) { sender.addChatMessage(new ChatComponentText(text)); }
}
