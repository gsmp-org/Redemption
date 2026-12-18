package pl.gsmp.redemption.listeners;

import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import pl.gsmp.redemption.RedemptionPlugin;

import java.util.Locale;
import java.util.UUID;

/**
 * Ograniczenia gracza z 0 życiami (strefa kary) oraz uczestnika Gułagu:
 * blokada niszczenia i stawiania bloków, interakcji z blokami i bytami, upuszczania przedmiotów,
 * opuszczania strefy / areny, teleportacji innych niż pluginowe oraz komend spoza listy dozwolonych.
 */
public final class RestrictionListener implements Listener {

    private final RedemptionPlugin plugin;

    public RestrictionListener(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    /**
     * Gracz w karze. Uczestnicy Gułagu zawsze mają status kary (zmiana na ALIVE kończy mecz),
     * więc nie trzeba odpytywać areny - to zdarzenie idzie na gorącej ścieżce każdego gracza.
     */
    private boolean restricted(Player player) {
        return plugin.lives().isRestricted(player.getUniqueId());
    }

    private boolean deny(Player player, Cancellable event) {
        if (!restricted(player)) {
            return false;
        }
        event.setCancelled(true);
        plugin.messages().warn(player, "restriction.action");
        return true;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent event) {
        if (event.getRemover() instanceof Player player) {
            deny(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        deny(event.getPlayer(), event);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player) {
            deny(player, event);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        Player player = event.getPlayer();
        if (!restricted(player)) {
            return;
        }
        Location to = event.getTo();
        if (to == null) {
            return;
        }
        UUID id = player.getUniqueId();

        if (plugin.arena().isInMatch(id)) {
            Location from = event.getFrom();
            boolean positionChanged = from.getX() != to.getX() || from.getY() != to.getY() || from.getZ() != to.getZ();
            if (plugin.arena().isFrozen(id) && positionChanged) {
                event.setCancelled(true);
                plugin.messages().warn(player, "restriction.frozen");
                return;
            }
            if (!plugin.arena().isInArenaBounds(to)) {
                event.setCancelled(true);
                plugin.messages().warn(player, "restriction.arena-bounds");
            }
            return;
        }

        if (!plugin.jail().isInPenaltyZone(to)) {
            event.setCancelled(true);
            plugin.messages().warn(player, "restriction.zone");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        // Teleporty wykonywane przez plugin (Schedulers.teleport) są dozwolone - reszta to ucieczki.
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.PLUGIN) {
            return;
        }
        Player player = event.getPlayer();
        if (restricted(player)) {
            event.setCancelled(true);
            plugin.messages().warn(player, "restriction.teleport");
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        Player player = event.getPlayer();
        if (!restricted(player)) {
            return;
        }
        String message = event.getMessage();
        if (message.length() < 2) {
            return;
        }
        String label = message.substring(1).split(" ", 2)[0].toLowerCase(Locale.ROOT);
        int namespace = label.indexOf(':');
        if (namespace >= 0) {
            label = label.substring(namespace + 1);
        }
        if (plugin.settings().allowedCommands().contains(label)) {
            return;
        }
        event.setCancelled(true);
        plugin.messages().warn(player, "restriction.command");
    }
}
