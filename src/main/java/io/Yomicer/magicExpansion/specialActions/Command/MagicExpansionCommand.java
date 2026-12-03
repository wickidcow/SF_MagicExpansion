package io.Yomicer.magicExpansion.specialActions.Command;

import io.Yomicer.magicExpansion.MagicExpansion;
import io.Yomicer.magicExpansion.utils.MagicExpansionSlimefunItemCache;
import io.Yomicer.magicExpansion.utils.shop.BlackMarketManager;
import java.util.Locale;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;

public class MagicExpansionCommand implements CommandExecutor {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length == 0) {
            sender.sendMessage("§a/magicexpansion reload slimefun §f- Reload the Slimefun item cache");
            sender.sendMessage("§a/magicexpansion fishing §f- Show fishing compatibility status");
            sender.sendMessage("§a/magicexpansion fishing alternate <on|off> §f- Toggle alternate Water Cloud fishing");
            sender.sendMessage("§a/magicexpansion reload fishing §f- Reload fishing compatibility settings");
            sender.sendMessage("§a/magicexpansion blackmarket status §f- Read-only Black Market safety diagnostics");
            return true;
        }

        if (!sender.isOp()) {
            sender.sendMessage("§cYou do not have permission to use this command.");
            return true;
        }

        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "blackmarket":
                if (args.length == 2 && args[1].equalsIgnoreCase("status")) {
                    for (String message : BlackMarketManager.getCycleStatusForOperator()) {
                        sender.sendMessage(message);
                    }
                } else {
                    sender.sendMessage("§cUsage: /magicexpansion blackmarket status");
                }
                break;
            case "fishing":
                if (args.length == 3 && args[1].equalsIgnoreCase("alternate")
                        && (args[2].equalsIgnoreCase("on") || args[2].equalsIgnoreCase("off"))) {
                    MagicExpansion.getInstance().getAlternateFishing().setEnabled(args[2].equalsIgnoreCase("on"));
                } else if (args.length != 1) {
                    sender.sendMessage("§cUsage: /magicexpansion fishing [alternate <on|off>]");
                    break;
                }
                sender.sendMessage("§a" + MagicExpansion.getInstance().getFishingCompatibility().getStatus());
                sender.sendMessage("§a" + MagicExpansion.getInstance().getAlternateFishing().getStatus());
                break;
            case "reload":
                if (args.length == 2 && args[1].equalsIgnoreCase("slimefun")) {
                    MagicExpansionSlimefunItemCache.reloadCache();
                    sender.sendMessage("§aReloaded the Slimefun item cache.");
                } else if (args.length == 2 && args[1].equalsIgnoreCase("fishing")) {
                    MagicExpansion plugin = MagicExpansion.getInstance();
                    plugin.reloadConfig();
                    plugin.getFishingCompatibility().reload();
                    plugin.getAlternateFishing().reload();
                    sender.sendMessage("§a" + plugin.getFishingCompatibility().getStatus());
                    sender.sendMessage("§a" + plugin.getAlternateFishing().getStatus());
                } else {
                    sender.sendMessage("§cUsage: /magicexpansion reload <slimefun|fishing>");
                }
                break;

            default:
                sender.sendMessage("§cUnknown subcommand. Use /magicexpansion for help.");
                break;
        }

        return true;
    }



}
