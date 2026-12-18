package pl.gsmp.redemption.listeners;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.lives.PlayerState;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.Optional;
import java.util.UUID;

/**
 * Śmierć: utrata życia, nagroda PvP dla zabójcy, rozstrzygnięcie Gułagu oraz
 * wyznaczenie punktu odrodzenia dla graczy w karze.
 */
public final class DeathListener implements Listener {

    private final RedemptionPlugin plugin;

    public DeathListener(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(PlayerDeathEvent event) {
        Player victim = event.getEntity();
        UUID victimId = victim.getUniqueId();

        // Walka na Gułagu: bez utraty ekwipunku i bez komunikatu - wynik rozstrzyga arena.
        if (plugin.arena().isInMatch(victimId)) {
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setDroppedExp(0);
            event.deathMessage(null);
            plugin.arena().onDeath(victimId);
            return;
        }

        Optional<PlayerState> victimState = plugin.lives().cached(victimId);
        if (victimState.isEmpty() || victimState.get().status() != PlayerStatus.ALIVE) {
            // Gracz już w karze nie traci kolejnych żyć.
            return;
        }

        Settings.Lives lives = plugin.settings().lives();
        plugin.lives().removeLife(victimId, lives.deathPenalty());

        Player killer = victim.getKiller();
        if (killer != null && !killer.getUniqueId().equals(victimId) && lives.pvpKillReward() > 0) {
            Optional<PlayerState> killerState = plugin.lives().cached(killer.getUniqueId());
            if (killerState.isPresent() && killerState.get().status() == PlayerStatus.ALIVE) {
                plugin.lives().addLife(killer.getUniqueId(), lives.pvpKillReward());
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        Optional<PlayerState> state = plugin.lives().cached(player.getUniqueId());
        if (state.isEmpty() || state.get().status() == PlayerStatus.ALIVE) {
            return;
        }
        Location spawn = plugin.settings().jail().spawn();
        if (spawn != null) {
            event.setRespawnLocation(spawn.clone());
        }
    }
}
