package pl.gsmp.redemption.gulag;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.lives.PlayerState;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Gułag 1v1: kolejka graczy z 0 życiami, dobieranie par i przebieg walki.
 * <p>
 * Stan kolejki i meczów jest chroniony blokadą tego obiektu. Teleporty i wiadomości są asynchroniczne
 * (Schedulers), więc blokada nigdy nie czeka na wątek innego regionu.
 */
public final class ArenaManager {

    public enum JoinResult {
        JOINED,
        DISABLED,
        NOT_CONFIGURED,
        NOT_ELIGIBLE,
        ALREADY_QUEUED,
        IN_MATCH
    }

    private enum Phase {
        COUNTDOWN,
        FIGHT
    }

    private static final class Match {
        final UUID first;
        final UUID second;
        volatile Phase phase = Phase.COUNTDOWN;
        ScheduledTask countdown;
        ScheduledTask timeout;

        Match(UUID first, UUID second) {
            this.first = first;
            this.second = second;
        }

        UUID opponentOf(UUID id) {
            return first.equals(id) ? second : first;
        }
    }

    private final RedemptionPlugin plugin;
    private final Deque<UUID> queue = new ArrayDeque<>();
    private final Map<UUID, Match> matches = new HashMap<>();

    public ArenaManager(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    // ------------------------------------------------------------------ kolejka

    public synchronized JoinResult join(Player player) {
        Settings.Arena arena = plugin.settings().arena();
        if (!arena.enabled()) {
            return JoinResult.DISABLED;
        }
        if (!arena.isComplete()) {
            return JoinResult.NOT_CONFIGURED;
        }
        UUID id = player.getUniqueId();
        if (matches.containsKey(id)) {
            return JoinResult.IN_MATCH;
        }
        if (queue.contains(id)) {
            return JoinResult.ALREADY_QUEUED;
        }
        Optional<PlayerState> state = plugin.lives().cached(id);
        if (state.isEmpty() || state.get().status() != PlayerStatus.ELIMINATED) {
            return JoinResult.NOT_ELIGIBLE;
        }

        queue.addLast(id);
        plugin.messages().send(player, "gulag.joined", "position", queue.size());
        matchmake();
        return JoinResult.JOINED;
    }

    public synchronized boolean leave(UUID id) {
        return queue.remove(id);
    }

    public synchronized void removeFromQueue(UUID id) {
        queue.remove(id);
    }

    public synchronized int queuePosition(UUID id) {
        int index = 0;
        for (UUID queued : queue) {
            index++;
            if (queued.equals(id)) {
                return index;
            }
        }
        return 0;
    }

    public synchronized int queueSize() {
        return queue.size();
    }

    // ------------------------------------------------------------------ zapytania o stan

    public synchronized boolean isInMatch(UUID id) {
        return matches.containsKey(id);
    }

    /** Gracz stoi w odliczaniu - nie może się ruszać. */
    public synchronized boolean isFrozen(UUID id) {
        Match match = matches.get(id);
        return match != null && match.phase == Phase.COUNTDOWN;
    }

    public synchronized Optional<UUID> opponentOf(UUID id) {
        Match match = matches.get(id);
        return match == null ? Optional.empty() : Optional.of(match.opponentOf(id));
    }

    public boolean isInArenaBounds(Location location) {
        return plugin.settings().arena().contains(location);
    }

    // ------------------------------------------------------------------ zdarzenia z gry

    /** Śmierć zawodnika w trakcie meczu - przeciwnik wygrywa. */
    public synchronized void onDeath(UUID id) {
        Match match = matches.get(id);
        if (match != null) {
            finish(match, match.opponentOf(id), id);
        }
    }

    /** Wyjście z serwera w trakcie meczu - wyjście liczy się jak przegrana. */
    public synchronized void onQuit(UUID id) {
        queue.remove(id);
        Match match = matches.get(id);
        if (match != null) {
            finish(match, match.opponentOf(id), id);
        }
    }

    /**
     * Wymuszone usunięcie z areny (np. gracz wrócił do gry przez API). Trwający mecz kończy się walkowerem.
     */
    public synchronized void forceRemove(UUID id) {
        queue.remove(id);
        Match match = matches.get(id);
        if (match != null) {
            finish(match, match.opponentOf(id), id);
        }
    }

    /** Zamknięcie pluginu: wszystkie mecze kończą się remisem, a kolejka jest czyszczona. */
    public synchronized void shutdown() {
        for (Match match : List.copyOf(matches.values())) {
            finish(match, null, null);
        }
        queue.clear();
    }

    // ------------------------------------------------------------------ wewnętrzne

    /** Dobiera pary z kolejki. Wywoływane pod blokadą. */
    private void matchmake() {
        Settings.Arena arena = plugin.settings().arena();
        while (queue.size() >= 2) {
            UUID a = queue.pollFirst();
            UUID b = queue.pollFirst();
            Player playerA = Bukkit.getPlayer(a);
            Player playerB = Bukkit.getPlayer(b);
            if (playerA == null || playerB == null) {
                // Jeden z graczy wyszedł - drugi wraca na początek kolejki.
                if (playerA != null) {
                    queue.addFirst(a);
                }
                if (playerB != null) {
                    queue.addFirst(b);
                }
                continue;
            }

            Match match = new Match(a, b);
            matches.put(a, match);
            matches.put(b, match);

            Schedulers.teleport(playerA, arena.spawn1());
            Schedulers.teleport(playerB, arena.spawn2());
            plugin.messages().send(playerA, "gulag.match-found",
                    "opponent", playerB.getName(), "seconds", arena.countdownSeconds());
            plugin.messages().send(playerB, "gulag.match-found",
                    "opponent", playerA.getName(), "seconds", arena.countdownSeconds());

            match.countdown = Schedulers.runGlobalDelayed(plugin, () -> startFight(match),
                    Schedulers.ticks(arena.countdownSeconds()));
        }
    }

    private synchronized void startFight(Match match) {
        if (matches.get(match.first) != match) {
            return;
        }
        match.phase = Phase.FIGHT;
        int maxSeconds = plugin.settings().arena().maxFightSeconds();
        match.timeout = Schedulers.runGlobalDelayed(plugin, () -> onTimeout(match), Schedulers.ticks(maxSeconds));
        notifyBoth(match, "gulag.fight-start");
    }

    private synchronized void onTimeout(Match match) {
        if (matches.get(match.first) == match) {
            finish(match, null, null);
        }
    }

    /**
     * Kończy mecz. {@code winner == null} oznacza remis. Przegrany zostaje w karze (0 żyć),
     * wygrany wraca do gry z jednym życiem.
     */
    private void finish(Match match, UUID winner, UUID loser) {
        matches.remove(match.first);
        matches.remove(match.second);
        if (match.countdown != null) {
            match.countdown.cancel();
        }
        if (match.timeout != null) {
            match.timeout.cancel();
        }

        if (winner == null) {
            notifyBoth(match, "gulag.draw");
            teleportBackToPenalty(match.first);
            teleportBackToPenalty(match.second);
            return;
        }

        if (loser != null) {
            Schedulers.runForPlayer(plugin, loser, player -> {
                plugin.messages().send(player, "gulag.lost");
                if (!player.isDead()) {
                    plugin.jail().teleportToPenaltyZone(player);
                }
            });
        }
        // Przywrócenie wygranego - LivesService sam wykona teleport na punkt powrotu (onRevived).
        plugin.lives().redeem(winner, plugin.settings().lives().releaseLives()).thenAccept(restored -> {
            if (restored) {
                Schedulers.runForPlayer(plugin, winner, player -> plugin.messages().send(player, "gulag.won"));
            }
        });
    }

    private void teleportBackToPenalty(UUID id) {
        Schedulers.runForPlayer(plugin, id, player -> {
            if (!player.isDead()) {
                plugin.jail().teleportToPenaltyZone(player);
            }
        });
    }

    private void notifyBoth(Match match, String key) {
        Schedulers.runForPlayer(plugin, match.first, p -> plugin.messages().send(p, key));
        Schedulers.runForPlayer(plugin, match.second, p -> plugin.messages().send(p, key));
    }
}
