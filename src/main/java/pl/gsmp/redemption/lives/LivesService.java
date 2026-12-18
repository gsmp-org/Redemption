package pl.gsmp.redemption.lives;

import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.api.RedemptionAPI;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.database.PlayerDao;
import pl.gsmp.redemption.database.PlayerRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.IntUnaryOperator;
import java.util.logging.Level;

/**
 * Centralny serwis żyć: pamięć podręczna stanów graczy, zapis w tle (write-behind)
 * oraz publiczne API. Wszystkie przejścia stanu (eliminacja, powrót z kary) przechodzą
 * przez {@link #handleTransition}, więc reguły są spójne niezależnie od źródła zmiany.
 */
public final class LivesService implements RedemptionAPI {

    private static final long FLUSH_TIMEOUT_SECONDS = 10L;

    private final RedemptionPlugin plugin;
    private final PlayerDao dao;
    private final ConcurrentHashMap<UUID, PlayerState> cache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, CompletableFuture<PlayerState>> loading = new ConcurrentHashMap<>();

    public LivesService(RedemptionPlugin plugin, PlayerDao dao) {
        this.plugin = plugin;
        this.dao = dao;
    }

    // ------------------------------------------------------------------ cykl życia danych

    /** Ładuje gracza przy wejściu na serwer i aktualizuje jego nick. */
    public CompletableFuture<PlayerState> load(UUID uuid, String name) {
        return ensureLoaded(uuid, name).thenApply(state -> {
            state.rename(name);
            return state;
        });
    }

    /** Stan gracza z pamięci lub z bazy. */
    public CompletableFuture<PlayerState> state(UUID uuid) {
        return ensureLoaded(uuid, null);
    }

    /** Stan z pamięci podręcznej - bez I/O, bezpieczny na wątku regionu. */
    public Optional<PlayerState> cached(UUID uuid) {
        return Optional.ofNullable(cache.get(uuid));
    }

    /**
     * Czy gracz podlega ograniczeniom. Gracz bez załadowanych danych jest traktowany jako ograniczony,
     * aby nie dało się wykorzystać momentu ładowania do obejścia kary.
     */
    public boolean isRestricted(UUID uuid) {
        PlayerState state = cache.get(uuid);
        return state == null || state.status().isPenalty();
    }

    /** Zapisuje stan gracza i usuwa go z pamięci po wyjściu z serwera. Przy błędzie zostaje w pamięci. */
    public CompletableFuture<Void> unload(UUID uuid) {
        PlayerState state = cache.get(uuid);
        if (state == null) {
            return CompletableFuture.completedFuture(null);
        }
        return state.snapshotIfDirty()
                .map(record -> dao.upsertAll(List.of(record)))
                .orElseGet(() -> CompletableFuture.completedFuture(null))
                .handle((ignored, error) -> {
                    if (error == null) {
                        cache.remove(uuid, state);
                    } else {
                        state.markDirty();
                        plugin.getLogger().log(Level.SEVERE, "Nie udało się zapisać gracza " + uuid, error);
                    }
                    return null;
                });
    }

    /** Zapisuje wszystkie zmienione stany. Wywoływane cyklicznie w tle. */
    public CompletableFuture<Void> flushDirty() {
        List<PlayerState> taken = new ArrayList<>();
        List<PlayerRecord> records = new ArrayList<>();
        for (PlayerState state : cache.values()) {
            state.snapshotIfDirty().ifPresent(record -> {
                taken.add(state);
                records.add(record);
            });
        }
        if (records.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        return dao.upsertAll(records).whenComplete((ignored, error) -> {
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Błąd zapisu danych graczy - ponowię przy następnym cyklu.", error);
                taken.forEach(PlayerState::markDirty);
            }
        });
    }

    /** Blokujący zapis przy wyłączaniu serwera (z limitem czasu). */
    public void flushBlocking() {
        try {
            flushDirty().get(FLUSH_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (Exception e) {
            plugin.getLogger().log(Level.SEVERE, "Nie udało się zapisać danych przy wyłączaniu.", e);
        }
    }

    /**
     * Przywraca gracza do gry (wykup, wygrany Gułag). Zwraca {@code false}, jeśli gracz nie jest w karze -
     * wtedy wywołujący musi wycofać płatność.
     */
    public CompletableFuture<Boolean> redeem(UUID uuid, int lives) {
        return ensureLoaded(uuid, null).thenApply(state -> {
            Optional<LifeChange> change = state.redeem(lives, getMaxLives());
            change.ifPresent(c -> handleTransition(uuid, c));
            return change.isPresent();
        });
    }

    // ------------------------------------------------------------------ publiczne API

    @Override
    public CompletableFuture<Integer> getLives(UUID uuid) {
        return ensureLoaded(uuid, null).thenApply(PlayerState::lives);
    }

    @Override
    public OptionalInt getCachedLives(UUID uuid) {
        PlayerState state = cache.get(uuid);
        return state == null ? OptionalInt.empty() : OptionalInt.of(state.lives());
    }

    @Override
    public CompletableFuture<PlayerStatus> getStatus(UUID uuid) {
        return ensureLoaded(uuid, null).thenApply(PlayerState::status);
    }

    @Override
    public CompletableFuture<Integer> addLife(UUID uuid, int amount) {
        if (amount <= 0) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("amount musi być dodatni"));
        }
        return modify(uuid, lives -> lives + amount);
    }

    @Override
    public CompletableFuture<Integer> removeLife(UUID uuid, int amount) {
        if (amount <= 0) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("amount musi być dodatni"));
        }
        return modify(uuid, lives -> lives - amount);
    }

    @Override
    public CompletableFuture<Integer> setLives(UUID uuid, int amount) {
        if (amount < 0) {
            return CompletableFuture.failedFuture(new IllegalArgumentException("amount nie może być ujemny"));
        }
        return modify(uuid, lives -> amount);
    }

    @Override
    public int getMaxLives() {
        return plugin.settings().lives().max();
    }

    // ------------------------------------------------------------------ logika wewnętrzna

    private CompletableFuture<Integer> modify(UUID uuid, IntUnaryOperator operator) {
        return ensureLoaded(uuid, null).thenApply(state -> {
            LifeChange change = state.applyLives(operator, getMaxLives());
            handleTransition(uuid, change);
            return change.after();
        });
    }

    private CompletableFuture<PlayerState> ensureLoaded(UUID uuid, String name) {
        PlayerState cached = cache.get(uuid);
        if (cached != null) {
            return CompletableFuture.completedFuture(cached);
        }
        return loading.computeIfAbsent(uuid, id -> dao.find(id)
                .thenApply(optional -> {
                    PlayerState state = optional
                            .map(PlayerState::fromRecord)
                            .orElseGet(() -> PlayerState.fresh(id, name == null ? "?" : name,
                                    plugin.settings().lives().starting()));
                    PlayerState existing = cache.putIfAbsent(id, state);
                    return existing != null ? existing : state;
                })
                .whenComplete((state, error) -> loading.remove(id)));
    }

    /**
     * Reakcje na przejścia stanu. Wywoływane poza blokadą stanu gracza (PlayerState nigdy nie woła kodu
     * zewnętrznego pod blokadą), dzięki czemu nie ma cyklu blokad z ArenaManager.
     * Efekty na świecie idą przez Schedulers (wątek regionu gracza).
     */
    private void handleTransition(UUID uuid, LifeChange change) {
        if (change.revived()) {
            plugin.arena().forceRemove(uuid);
            plugin.jail().onRevived(uuid);
            notify(uuid, "lives.revived", change.after());
            return;
        }
        if (change.eliminated()) {
            plugin.jail().onEliminated(uuid);
            return;
        }
        if (change.before() != change.after()) {
            notify(uuid, change.after() > change.before() ? "lives.gained" : "lives.lost", change.after());
        }
    }

    private void notify(UUID uuid, String key, int lives) {
        Schedulers.runForPlayer(plugin, uuid, player ->
                plugin.messages().send(player, key, "lives", lives, "max", getMaxLives()));
    }
}
