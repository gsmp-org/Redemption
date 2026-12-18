package pl.gsmp.redemption.listeners;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.lives.PlayerState;

import java.util.UUID;
import java.util.logging.Level;

/** Ładowanie danych przy wejściu i zapis przy wyjściu gracza. */
public final class ConnectionListener implements Listener {

    private final RedemptionPlugin plugin;

    public ConnectionListener(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.lives().load(player.getUniqueId(), player.getName()).whenComplete((state, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Nie udało się wczytać danych gracza " + player.getName(), error);
                Schedulers.runForEntity(plugin, player, () ->
                        player.kick(plugin.messages().plain("general.load-failed")));
                return;
            }
            Schedulers.runForEntity(plugin, player, () -> applyLoadedState(player, state));
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        plugin.arena().onQuit(uuid);
        plugin.jail().cancelTimer(uuid);
        plugin.messages().forget(uuid);
        plugin.lives().unload(uuid);
    }

    /** Stosuje stan kary po wczytaniu danych (także przy przeładowaniu pluginu z graczami online). */
    public void applyLoadedState(Player player, PlayerState state) {
        plugin.jail().restoreOnJoin(player, state.status());
    }
}
