package pl.gsmp.redemption.core;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;

/**
 * Jedyny punkt dostępu do schedulerów Paper/Folia.
 * <p>
 * Zasady: każda operacja na encji idzie przez {@code EntityScheduler} (wątek regionu,
 * w którym encja aktualnie przebywa), operacje na lokalizacjach przez {@code RegionScheduler},
 * zadania globalne przez {@code GlobalRegionScheduler}, a I/O przez {@code AsyncScheduler}
 * lub dedykowaną pulę. Klasa nie używa {@code BukkitScheduler}.
 */
public final class Schedulers {

    private static final long TICKS_PER_SECOND = 20L;

    private Schedulers() {
    }

    /** Wykonuje zadanie w wątku regionu, w którym znajduje się encja. Zwraca false, gdy encja zniknęła. */
    public static boolean runForEntity(Plugin plugin, Entity entity, Runnable task) {
        return entity.getScheduler().execute(plugin, task, null, 1L);
    }

    /** Wykonuje zadanie dla gracza online (jeśli nadal jest na serwerze). */
    public static void runForPlayer(Plugin plugin, UUID uuid, Consumer<Player> action) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null) {
            runForEntity(plugin, player, () -> action.accept(player));
        }
    }

    /**
     * Powtarzane zadanie przypięte do encji (np. licznik czasu w więzieniu).
     * Zwrócony {@link ScheduledTask} należy anulować, gdy nie jest już potrzebny.
     */
    public static ScheduledTask repeatForEntity(Plugin plugin, Entity entity, Consumer<ScheduledTask> task,
                                                Runnable retired, long initialDelayTicks, long periodTicks) {
        return entity.getScheduler().runAtFixedRate(plugin, task, retired, initialDelayTicks, periodTicks);
    }

    /** Wykonuje zadanie w wątku regionu obejmującego lokalizację. */
    public static void runAt(Plugin plugin, Location location, Runnable task) {
        Bukkit.getRegionScheduler().execute(plugin, location, task);
    }

    /** Wykonuje zadanie globalne (stan niezwiązany z konkretnym regionem). */
    public static void runGlobal(Plugin plugin, Runnable task) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, task);
    }

    /** Zadanie globalne opóźnione o podaną liczbę ticków. */
    public static ScheduledTask runGlobalDelayed(Plugin plugin, Runnable task, long delayTicks) {
        return Bukkit.getGlobalRegionScheduler().runDelayed(plugin, t -> task.run(), Math.max(1L, delayTicks));
    }

    /** Zadanie asynchroniczne (poza wątkami regionów) - nigdy nie dotykaj tu świata gry. */
    public static void runAsync(Plugin plugin, Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, t -> task.run());
    }

    /** Cykliczne zadanie asynchroniczne (np. autozapis danych), w sekundach. */
    public static ScheduledTask asyncRepeating(Plugin plugin, Runnable task, long initialSeconds, long periodSeconds) {
        return Bukkit.getAsyncScheduler().runAtFixedRate(plugin, t -> task.run(),
                Math.max(1L, initialSeconds), Math.max(1L, periodSeconds), TimeUnit.SECONDS);
    }

    /**
     * Teleportacja asynchroniczna zgodna z Folią. Używana zawsze zamiast {@code Entity#teleport}.
     * Teleport wykonany przez plugin ma przyczynę {@link PlayerTeleportEvent.TeleportCause#PLUGIN},
     * dzięki czemu nie jest blokowany przez system ograniczeń.
     */
    public static CompletableFuture<Boolean> teleport(Entity entity, Location destination) {
        return entity.teleportAsync(destination.clone(), PlayerTeleportEvent.TeleportCause.PLUGIN);
    }

    /** Pomocnicza konwersja sekund na ticki. */
    public static long ticks(long seconds) {
        return seconds * TICKS_PER_SECOND;
    }
}
