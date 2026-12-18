package pl.gsmp.redemption.punishment;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.core.MessageService;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.lives.PlayerState;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Strefa AFK / więzienie. Licznik czasu działa przypięty do encji gracza (EntityScheduler), więc
 * tick wykonuje się na wątku regionu, w którym gracz aktualnie przebywa - bez BukkitScheduler.
 * Postęp jest zapisywany w pamięci i trafia do bazy w cyklu autozapisu (oraz przy wyjściu z serwera).
 */
public final class JailService {

    private static final long TICK_PERIOD = Schedulers.ticks(1);
    private static final int ACTIONBAR_EVERY_SECONDS = 15;

    private final RedemptionPlugin plugin;
    private final Map<UUID, ScheduledTask> timers = new ConcurrentHashMap<>();

    public JailService(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    /** Czy lokalizacja leży w strefie kary (bez skonfigurowanego spawnu strefa nie ogranicza ruchu). */
    public boolean isInPenaltyZone(Location location) {
        return plugin.settings().jail().contains(location);
    }

    /** Teleportuje gracza na spawn strefy kary. Teleport jest asynchroniczny i bezpieczny dla Folii. */
    public void teleportToPenaltyZone(Player player) {
        Location spawn = plugin.settings().jail().spawn();
        if (spawn != null) {
            Schedulers.teleport(player, spawn);
        }
    }

    /**
     * Gracz z 0 życiami: wyrzucenie do strefy kary i pokazanie ścieżek odkupienia.
     * Wywoływane przy eliminacji (także przez API). Dla martwego gracza teleport wykona respawn.
     */
    public void onEliminated(UUID uuid) {
        Schedulers.runForPlayer(plugin, uuid, player -> {
            cancelTimer(uuid);
            if (!player.isDead()) {
                teleportToPenaltyZone(player);
            }
            plugin.messages().send(player, "lives.eliminated");
            plugin.messages().sendPathChoices(player);
        });
    }

    /** Przywrócenie do gry z kary (odbyta kara, wykup, wygrany Gułag, API): teleport na punkt powrotu. */
    public void onRevived(UUID uuid) {
        cancelTimer(uuid);
        Schedulers.runForPlayer(plugin, uuid, player -> {
            if (player.isDead()) {
                return;
            }
            Location release = plugin.settings().jail().release();
            Schedulers.teleport(player, release != null ? release : player.getWorld().getSpawnLocation());
        });
    }

    /** Przy wejściu gracza na serwer przywraca stan kary (ponowne wejście nie kasuje odbywanej kary). */
    public void restoreOnJoin(Player player, PlayerStatus status) {
        switch (status) {
            case ELIMINATED -> {
                if (!isInPenaltyZone(player.getLocation())) {
                    teleportToPenaltyZone(player);
                }
                plugin.messages().send(player, "lives.eliminated");
                plugin.messages().sendPathChoices(player);
            }
            case JAIL -> {
                if (!isInPenaltyZone(player.getLocation())) {
                    teleportToPenaltyZone(player);
                }
                startTimer(player);
            }
            default -> {
                // Gracz w grze - nic do przywrócenia.
            }
        }
    }

    /** Ścieżka "więzienie 1h": wybór wykonany przez gracza z 0 życiami. */
    public void startSentence(Player player) {
        Settings settings = plugin.settings();
        MessageService messages = plugin.messages();
        UUID uuid = player.getUniqueId();

        if (!settings.jail().enabled()) {
            messages.send(player, "jail.disabled");
            return;
        }
        if (settings.jail().spawn() == null) {
            messages.send(player, "jail.no-spawn");
            return;
        }
        if (plugin.arena().isInMatch(uuid)) {
            messages.send(player, "gulag.in-match");
            return;
        }
        Optional<PlayerState> cached = plugin.lives().cached(uuid);
        if (cached.isEmpty()) {
            messages.send(player, "general.data-loading");
            return;
        }
        if (!cached.get().beginSentence()) {
            messages.send(player, "jail.not-eligible");
            return;
        }

        plugin.arena().removeFromQueue(uuid);
        plugin.lives().flushDirty();
        teleportToPenaltyZone(player);
        startTimer(player);
        messages.send(player, "jail.started",
                "remaining", MessageService.formatDuration(settings.jail().durationSeconds()));
    }

    public void cancelTimer(UUID uuid) {
        ScheduledTask task = timers.remove(uuid);
        if (task != null) {
            task.cancel();
        }
    }

    public void shutdown() {
        timers.values().forEach(ScheduledTask::cancel);
        timers.clear();
    }

    private void startTimer(Player player) {
        UUID uuid = player.getUniqueId();
        cancelTimer(uuid);
        ScheduledTask task = Schedulers.repeatForEntity(plugin, player,
                scheduled -> tick(player, scheduled),
                () -> timers.remove(uuid),
                TICK_PERIOD,
                TICK_PERIOD);
        timers.put(uuid, task);
    }

    private void tick(Player player, ScheduledTask task) {
        UUID uuid = player.getUniqueId();
        Optional<PlayerState> cached = plugin.lives().cached(uuid);
        if (cached.isEmpty() || cached.get().status() != PlayerStatus.JAIL || !player.isOnline()) {
            task.cancel();
            timers.remove(uuid, task);
            return;
        }

        if (!isInPenaltyZone(player.getLocation())) {
            plugin.messages().warn(player, "jail.left-zone");
            teleportToPenaltyZone(player);
            return;
        }

        Settings.Lives lives = plugin.settings().lives();
        int duration = plugin.settings().jail().durationSeconds();
        int served = cached.get().addJailSecond();

        if (served >= duration) {
            // Odbyta kara: atomowe przywrócenie 1 życia; onRevived anuluje ten licznik.
            plugin.lives().redeem(uuid, lives.releaseLives());
            task.cancel();
            timers.remove(uuid, task);
            return;
        }
        if (served % ACTIONBAR_EVERY_SECONDS == 0) {
            player.sendActionBar(plugin.messages().plain("jail.actionbar",
                    "remaining", MessageService.formatDuration(duration - served)));
        }
    }
}
