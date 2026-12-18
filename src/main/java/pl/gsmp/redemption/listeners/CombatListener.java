package pl.gsmp.redemption.listeners;

import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import pl.gsmp.redemption.RedemptionPlugin;

import java.util.Optional;
import java.util.UUID;

/**
 * Zasady walki w strefie kary:
 * <ul>
 *     <li>Gracz w karze nie może atakować nikogo poza Gułagiem.</li>
 *     <li>Gracz w karze jest nieśmiertelny w strefie kary - nie da się go zabić poza areną.</li>
 *     <li>Na arenie walczy się wyłącznie z przeciwnikiem z meczu; obrażenia od mobów i innych graczy są blokowane.</li>
 * </ul>
 */
public final class CombatListener implements Listener {

    private final RedemptionPlugin plugin;

    public CombatListener(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        Player attacker = event instanceof EntityDamageByEntityEvent byEntity
                ? resolvePlayer(byEntity.getDamager())
                : null;
        boolean byEntity = event instanceof EntityDamageByEntityEvent;
        Player victim = event.getEntity() instanceof Player player ? player : null;

        // 1) Gracz w karze atakujący kogoś spoza dozwolonej walki.
        if (attacker != null && restricted(attacker) && !isOpponentHit(attacker, victim)) {
            event.setCancelled(true);
            plugin.messages().warn(attacker, "restriction.attack");
            return;
        }

        if (victim == null || !restricted(victim)) {
            return;
        }

        // 2) Ofiara na arenie: tylko przeciwnik z meczu, i dopiero po zakończeniu odliczania.
        if (plugin.arena().isInMatch(victim.getUniqueId())) {
            boolean countdown = plugin.arena().isFrozen(victim.getUniqueId())
                    || (attacker != null && plugin.arena().isFrozen(attacker.getUniqueId()));
            if (countdown || (byEntity && !isOpponentHit(attacker, victim))) {
                event.setCancelled(true);
            }
            return;
        }

        // 3) Ofiara w strefie kary: pełna ochrona przed każdym obrażeniem.
        event.setCancelled(true);
    }

    /** Uczestnicy Gułagu mają status kary, więc wystarczy sprawdzić stan kary (bez blokady areny). */
    private boolean restricted(Player player) {
        return plugin.lives().isRestricted(player.getUniqueId());
    }

    /** Czy atak jest wymianą ciosów między dwoma zawodnikami tego samego meczu. */
    private boolean isOpponentHit(Player attacker, Player victim) {
        if (attacker == null || victim == null) {
            return false;
        }
        Optional<UUID> opponent = plugin.arena().opponentOf(attacker.getUniqueId());
        return opponent.isPresent() && opponent.get().equals(victim.getUniqueId());
    }

    private static Player resolvePlayer(Entity damager) {
        if (damager instanceof Player player) {
            return player;
        }
        if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player shooter) {
            return shooter;
        }
        return null;
    }
}
