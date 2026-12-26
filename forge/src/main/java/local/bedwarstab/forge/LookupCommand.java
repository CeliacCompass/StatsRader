package local.bedwarstab.forge;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.BlockPos;

/** /statsbw NAME: one player's Bed Wars stats and blacklist tags in the chat. Handled locally, never sent to the server. */
final class LookupCommand extends CommandBase {
    private final MatchWatcher watcher;
    LookupCommand(MatchWatcher watcher) { this.watcher = watcher; }

    @Override public String getCommandName() { return "statsbw"; }
    @Override public String getCommandUsage(ICommandSender sender) { return "/statsbw <player name>"; }
    @Override public boolean canCommandSenderUseCommand(ICommandSender sender) { return true; }
    /** A missing or impossible name is answered with the usage line. */
    @Override public void processCommand(ICommandSender sender, String[] args) { watcher.lookup(args.length == 1 ? args[0] : ""); }

    /** Tab completes the names of the players in the lobby. */
    @Override public List<String> addTabCompletionOptions(ICommandSender sender, String[] args, BlockPos pos) {
        List<String> names = new ArrayList<String>();
        if (args.length == 1 && Minecraft.getMinecraft().getNetHandler() != null)
            for (NetworkPlayerInfo info : Minecraft.getMinecraft().getNetHandler().getPlayerInfoMap())
                if (info.getGameProfile().getName() != null) names.add(info.getGameProfile().getName());
        return getListOfStringsMatchingLastWord(args, names.toArray(new String[0]));
    }
}
