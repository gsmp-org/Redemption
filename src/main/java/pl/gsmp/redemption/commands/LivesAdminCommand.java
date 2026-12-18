package pl.gsmp.redemption.commands;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.core.MessageService;
import pl.gsmp.redemption.lives.PlayerState;

import java.util.List;
import java.util.Locale;

/** /livesadmin - administracja życiami oraz ustawianie punktów strefy kary i areny. */
public final class LivesAdminCommand implements CommandExecutor, TabCompleter {

    private static final List<String> SUBCOMMANDS = List.of("set", "get", "setjailspawn", "setgulag", "reload");
    private static final List<String> ARENA_POINTS = List.of("pos1", "pos2", "spawn1", "spawn2");

    private final RedemptionPlugin plugin;

    public LivesAdminCommand(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        MessageService messages = plugin.messages();
        if (args.length == 0) {
            messages.send(sender, "admin.usage");
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "set" -> handleSet(sender, args);
            case "get" -> handleGet(sender, args);
            case "setjailspawn" -> handleSetJailSpawn(sender);
            case "setgulag" -> handleSetGulag(sender, args);
            case "reload" -> handleReload(sender);
            default -> messages.send(sender, "admin.usage");
        }
        return true;
    }

    private void handleSet(CommandSender sender, String[] args) {
        if (args.length < 3) {
            plugin.messages().send(sender, "admin.usage");
            return;
        }
        int amount;
        try {
            amount = Integer.parseInt(args[2]);
        } catch (NumberFormatException e) {
            plugin.messages().send(sender, "admin.bad-number");
            return;
        }
        OfflinePlayer target = resolve(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "general.unknown-player", "player", args[1]);
            return;
        }
        String name = args[1];
        plugin.lives().setLives(target.getUniqueId(), Math.max(0, amount)).thenAccept(lives ->
                plugin.messages().send(sender, "admin.set", "player", name, "lives", lives));
    }

    private void handleGet(CommandSender sender, String[] args) {
        if (args.length < 2) {
            plugin.messages().send(sender, "admin.usage");
            return;
        }
        OfflinePlayer target = resolve(args[1]);
        if (target == null) {
            plugin.messages().send(sender, "general.unknown-player", "player", args[1]);
            return;
        }
        String name = args[1];
        plugin.lives().state(target.getUniqueId()).thenAccept((PlayerState state) ->
                plugin.messages().send(sender, "admin.get",
                        "player", name,
                        "lives", state.lives(),
                        "max", plugin.settings().lives().max(),
                        "status", plugin.messages().statusName(state.status())));
    }

    private void handleSetJailSpawn(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "general.player-only");
            return;
        }
        plugin.configManager().setLocation("jail.spawn", player.getLocation());
        plugin.messages().send(player, "admin.setjailspawn");
    }

    private void handleSetGulag(CommandSender sender, String[] args) {
        if (!(sender instanceof Player player)) {
            plugin.messages().send(sender, "general.player-only");
            return;
        }
        if (args.length < 2) {
            plugin.messages().send(sender, "admin.bad-point");
            return;
        }
        String point = args[1].toLowerCase(Locale.ROOT);
        if (!ARENA_POINTS.contains(point)) {
            plugin.messages().send(sender, "admin.bad-point");
            return;
        }
        Location location = player.getLocation();
        if (point.startsWith("pos")) {
            // Narożniki zapisywane jako pełne kratki bloku, żeby granica była przewidywalna.
            location = location.getBlock().getLocation();
        }
        plugin.configManager().setLocation("arena." + point, location);
        plugin.messages().send(player, "admin.setgulag", "point", point);
    }

    private void handleReload(CommandSender sender) {
        plugin.configManager().load();
        plugin.messages().reload();
        plugin.messages().send(sender, "admin.reload");
    }

    /** Znajduje gracza po nicku (online lub wcześniej widziany na serwerze). */
    private static OfflinePlayer resolve(String name) {
        Player online = Bukkit.getPlayerExact(name);
        if (online != null) {
            return online;
        }
        OfflinePlayer offline = Bukkit.getOfflinePlayer(name);
        return offline.hasPlayedBefore() || offline.isOnline() ? offline : null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (args.length == 1) {
            return filter(SUBCOMMANDS, args[0]);
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        if (args.length == 2 && (sub.equals("set") || sub.equals("get"))) {
            return Bukkit.getOnlinePlayers().stream().map(Player::getName).filter(n -> n.toLowerCase(Locale.ROOT)
                    .startsWith(args[1].toLowerCase(Locale.ROOT))).toList();
        }
        if (args.length == 2 && sub.equals("setgulag")) {
            return filter(ARENA_POINTS, args[1]);
        }
        return List.of();
    }

    private static List<String> filter(List<String> options, String prefix) {
        String lower = prefix.toLowerCase(Locale.ROOT);
        return options.stream().filter(s -> s.startsWith(lower)).toList();
    }
}
