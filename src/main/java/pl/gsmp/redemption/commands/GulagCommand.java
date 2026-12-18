package pl.gsmp.redemption.commands;

import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.gulag.ArenaManager;

import java.util.List;
import java.util.Locale;

/** /gulag [dolacz|opusc|status] - kolejka i walki 1v1 dla graczy z 0 życiami. */
public final class GulagCommand implements CommandExecutor, TabCompleter {

    private final RedemptionPlugin plugin;

    public GulagCommand(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "general.player-only");
            return true;
        }
        String action = args.length == 0 ? "status" : args[0].toLowerCase(Locale.ROOT);
        ArenaManager arena = plugin.arena();

        switch (action) {
            case "dolacz", "join" -> handleJoin(player, arena.join(player));
            case "opusc", "leave" -> {
                if (arena.leave(player.getUniqueId())) {
                    plugin.messages().send(player, "gulag.left");
                } else {
                    plugin.messages().send(player, "gulag.not-in-queue");
                }
            }
            case "status" -> showStatus(player);
            default -> plugin.messages().send(player, "gulag.usage");
        }
        return true;
    }

    private void handleJoin(Player player, ArenaManager.JoinResult result) {
        String key = switch (result) {
            case JOINED -> null; // komunikat wysłany przez ArenaManager (wraz z pozycją w kolejce)
            case DISABLED -> "gulag.disabled";
            case NOT_CONFIGURED -> "gulag.not-configured";
            case NOT_ELIGIBLE -> "gulag.not-eligible";
            case ALREADY_QUEUED -> "gulag.already-queued";
            case IN_MATCH -> "gulag.in-match";
        };
        if (key != null) {
            plugin.messages().send(player, key);
        }
    }

    private void showStatus(Player player) {
        ArenaManager arena = plugin.arena();
        int position = arena.queuePosition(player.getUniqueId());
        if (arena.isInMatch(player.getUniqueId())) {
            plugin.messages().send(player, "gulag.in-match");
        } else if (position > 0) {
            plugin.messages().send(player, "gulag.status-queue", "position", position, "size", arena.queueSize());
        } else {
            plugin.messages().send(player, "gulag.status-idle");
        }
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            String prefix = args[0].toLowerCase(Locale.ROOT);
            return List.of("dolacz", "opusc", "status").stream().filter(s -> s.startsWith(prefix)).toList();
        }
        return List.of();
    }
}
