package pl.gsmp.redemption.commands;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.core.MessageService;
import pl.gsmp.redemption.lives.PlayerState;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** /zycia - status żyć oraz wybór ścieżki odkupienia (/zycia wiezienie). */
public final class ZyciaCommand implements CommandExecutor, TabCompleter {

    private final RedemptionPlugin plugin;

    public ZyciaCommand(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "general.player-only");
            return true;
        }
        if (args.length == 0) {
            showStatus(player);
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "wiezienie", "jail" -> plugin.jail().startSentence(player);
            default -> plugin.messages().send(player, "zycia.usage");
        }
        return true;
    }

    private void showStatus(Player player) {
        Optional<PlayerState> cached = plugin.lives().cached(player.getUniqueId());
        if (cached.isEmpty()) {
            plugin.messages().send(player, "general.data-loading");
            return;
        }
        PlayerState state = cached.get();
        PlayerStatus status = state.status();
        MessageService messages = plugin.messages();

        messages.send(player, "zycia.status",
                "lives", state.lives(),
                "max", plugin.settings().lives().max(),
                "status", messages.statusName(status));

        if (status == PlayerStatus.JAIL) {
            int duration = plugin.settings().jail().durationSeconds();
            long remaining = Math.max(0, duration - state.jailSeconds());
            messages.send(player, "zycia.jail-remaining",
                    "remaining", MessageService.formatDuration(remaining));
        } else if (status == PlayerStatus.ELIMINATED) {
            messages.sendPathChoices(player);
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return List.of("wiezienie").stream()
                    .filter(s -> s.startsWith(args[0].toLowerCase(Locale.ROOT)))
                    .toList();
        }
        return List.of();
    }
}
