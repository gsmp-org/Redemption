package pl.gsmp.redemption.lives;

import pl.gsmp.redemption.database.PlayerRecord;

import java.util.Optional;
import java.util.UUID;
import java.util.function.IntUnaryOperator;

/**
 * Mutowalny stan gracza trzymany w pamięci. Wszystkie modyfikacje są synchronizowane na obiekcie,
 * więc zmiany z różnych wątków regionów (zabójstwo, API dodatkowych żyć, wykup) nie gubią się
 * i nie tworzą stanów pośrednich. Metody nigdy nie wywołują kodu zewnętrznego pod blokadą.
 */
public final class PlayerState {

    private final UUID uuid;
    private String name;
    private int lives;
    private PlayerStatus status;
    private int jailSeconds;
    private boolean dirty;

    private PlayerState(UUID uuid, String name, int lives, PlayerStatus status, int jailSeconds, boolean dirty) {
        this.uuid = uuid;
        this.name = name;
        this.lives = lives;
        this.status = status;
        this.jailSeconds = jailSeconds;
        this.dirty = dirty;
    }

    /** Nowy gracz - od razu oznaczony jako zmieniony, aby trafił do bazy. */
    public static PlayerState fresh(UUID uuid, String name, int startingLives) {
        return new PlayerState(uuid, name, startingLives, PlayerStatus.ALIVE, 0, true);
    }

    public static PlayerState fromRecord(PlayerRecord record) {
        return new PlayerState(record.uuid(), record.name(), record.lives(), record.status(),
                record.jailSeconds(), false);
    }

    public synchronized UUID uuid() {
        return uuid;
    }

    public synchronized String name() {
        return name;
    }

    public synchronized int lives() {
        return lives;
    }

    public synchronized PlayerStatus status() {
        return status;
    }

    public synchronized int jailSeconds() {
        return jailSeconds;
    }

    public synchronized void rename(String newName) {
        if (newName != null && !newName.equals(name)) {
            name = newName;
            dirty = true;
        }
    }

    /**
     * Zmienia liczbę żyć (z ograniczeniem do przedziału [0, max]) i wykonuje przejścia stanu:
     * spadek do 0 -> ELIMINATED, dodatnia liczba żyć dla gracza w karze -> ALIVE.
     */
    public synchronized LifeChange applyLives(IntUnaryOperator operator, int max) {
        int before = lives;
        int after = Math.max(0, Math.min(max, operator.applyAsInt(before)));
        lives = after;

        boolean eliminated = false;
        boolean revived = false;
        if (after == 0 && status == PlayerStatus.ALIVE) {
            status = PlayerStatus.ELIMINATED;
            eliminated = true;
        } else if (after > 0 && status != PlayerStatus.ALIVE) {
            status = PlayerStatus.ALIVE;
            jailSeconds = 0;
            revived = true;
        }
        if (before != after || eliminated || revived) {
            dirty = true;
        }
        return new LifeChange(before, after, eliminated, revived);
    }

    /**
     * Atomowe przywrócenie do gry (wykup, wygrany Gułag). Zwraca pusty wynik, gdy gracz
     * nie jest w karze - wtedy operacja nie zmienia niczego i wywołujący musi wycofać płatność.
     */
    public synchronized Optional<LifeChange> redeem(int newLives, int max) {
        if (status == PlayerStatus.ALIVE) {
            return Optional.empty();
        }
        int before = lives;
        int after = Math.max(1, Math.min(max, newLives));
        lives = after;
        status = PlayerStatus.ALIVE;
        jailSeconds = 0;
        dirty = true;
        return Optional.of(new LifeChange(before, after, false, true));
    }

    /** Przejście ELIMINATED -> JAIL. Zwraca false, jeśli gracz nie jest w odpowiednim stanie. */
    public synchronized boolean beginSentence() {
        if (status != PlayerStatus.ELIMINATED) {
            return false;
        }
        status = PlayerStatus.JAIL;
        jailSeconds = 0;
        dirty = true;
        return true;
    }

    /** Dolicza sekundę odbywania kary i zwraca nowy licznik. */
    public synchronized int addJailSecond() {
        if (status == PlayerStatus.JAIL) {
            jailSeconds++;
            dirty = true;
        }
        return jailSeconds;
    }

    /** Zwraca migawkę do zapisu, jeśli stan się zmienił, i czyści znacznik zmiany. */
    public synchronized Optional<PlayerRecord> snapshotIfDirty() {
        if (!dirty) {
            return Optional.empty();
        }
        dirty = false;
        return Optional.of(new PlayerRecord(uuid, name, lives, status, jailSeconds));
    }

    /** Ponowne oznaczenie stanu jako zmienionego, gdy zapis do bazy się nie powiódł. */
    public synchronized void markDirty() {
        dirty = true;
    }
}
