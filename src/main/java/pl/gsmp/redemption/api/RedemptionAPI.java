package pl.gsmp.redemption.api;

import org.bukkit.Bukkit;
import org.bukkit.plugin.RegisteredServiceProvider;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.OptionalInt;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * Publiczne API systemu żyć dla innych pluginów (np. Daily Streak, zadania).
 * <pre>{@code
 * RedemptionAPI.get().addLife(player.getUniqueId(), 1).thenAccept(lives -> ...);
 * }</pre>
 * Wszystkie metody są bezpieczne z dowolnego wątku. Zmiany są stosowane w pamięci natychmiast,
 * a zapis do bazy odbywa się asynchronicznie. Wynik zwracany jest w {@link CompletableFuture}.
 */
public interface RedemptionAPI {

    /** Pobiera zarejestrowaną instancję API. Rzuca wyjątek, jeśli plugin nie jest włączony. */
    static RedemptionAPI get() {
        RegisteredServiceProvider<RedemptionAPI> registration =
                Bukkit.getServicesManager().getRegistration(RedemptionAPI.class);
        if (registration == null) {
            throw new IllegalStateException("Redemption nie jest załadowany.");
        }
        return registration.getProvider();
    }

    /** Liczba żyć gracza (wczytuje dane z bazy, jeśli nie ma ich w pamięci). */
    CompletableFuture<Integer> getLives(UUID uuid);

    /** Liczba żyć z pamięci podręcznej - bez dostępu do bazy. Pusta, gdy dane nie są załadowane. */
    OptionalInt getCachedLives(UUID uuid);

    /** Aktualny stan kary gracza. */
    CompletableFuture<PlayerStatus> getStatus(UUID uuid);

    /** Dodaje życia (z limitem maksymalnym). Gracz w karze, który dostanie życie, wraca do gry. */
    CompletableFuture<Integer> addLife(UUID uuid, int amount);

    /** Odejmuje życia (nie schodzi poniżej 0). Spadek do 0 wyrzuca gracza w strefę kary. */
    CompletableFuture<Integer> removeLife(UUID uuid, int amount);

    /** Ustawia dokładną liczbę żyć (z ograniczeniem do limitu). */
    CompletableFuture<Integer> setLives(UUID uuid, int amount);

    /** Maksymalna liczba żyć skonfigurowana w config.yml. */
    int getMaxLives();
}
