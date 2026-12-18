package pl.gsmp.redemption.commands;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;

/** /wykup - natychmiastowy powrót do gry za G$ (ścieżka finansowa). */
public final class WykupCommand implements CommandExecutor {

    private final RedemptionPlugin plugin;

    public WykupCommand(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "general.player-only");
            return true;
        }
        plugin.buyout().buy(player);
        return true;
    }
}
