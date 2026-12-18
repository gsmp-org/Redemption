package pl.gsmp.redemption.punishment;

import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.core.MessageService;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.economy.EconomyService;
import pl.gsmp.redemption.lives.PlayerState;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;

/**
 * Wykup powrotu za G$ z zachowaniem spójności:
 * <ol>
 *     <li>Pobranie kwoty przez Vault (pojedyncza, atomowa transakcja providera).</li>
 *     <li>Przywrócenie gracza do gry - warunkowe w pamięci: tylko jeśli nadal jest w karze.</li>
 *     <li>Jeśli punkt 2 się nie powiódł (np. gracz wygrał Gułag w międzyczasie), kwota jest natychmiast zwracana.</li>
 * </ol>
 * Blokada {@code inFlight} uniemożliwia dwie równoległe transakcje tego samego gracza (podwójne kliknięcie).
 */
public final class BuyoutService {

    private enum Outcome {
        PAID,
        INSUFFICIENT,
        REFUNDED
    }

    private final RedemptionPlugin plugin;
    private final Set<UUID> inFlight = ConcurrentHashMap.newKeySet();

    public BuyoutService(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    public void buy(Player player) {
        UUID uuid = player.getUniqueId();
        Settings settings = plugin.settings();
        MessageService messages = plugin.messages();
        EconomyService economy = plugin.economy();

        if (!settings.economy().enabled()) {
            messages.send(player, "buyout.disabled");
            return;
        }
        if (!economy.isAvailable()) {
            messages.send(player, "buyout.economy-missing");
            return;
        }
        if (plugin.arena().isInMatch(uuid)) {
            messages.send(player, "buyout.in-arena");
            return;
        }
        Optional<PlayerState> cached = plugin.lives().cached(uuid);
        if (cached.isEmpty()) {
            messages.send(player, "general.data-loading");
            return;
        }
        if (cached.get().status() == PlayerStatus.ALIVE) {
            messages.send(player, "buyout.not-eligible");
            return;
        }
        if (!inFlight.add(uuid)) {
            messages.send(player, "buyout.in-progress");
            return;
        }

        double cost = settings.economy().buyoutCost();
        int releaseLives = settings.lives().releaseLives();
        String costText = economy.format(cost);

        CompletableFuture<Outcome> flow = economy.withdraw(uuid, cost).thenCompose(paid -> {
            if (!paid) {
                return CompletableFuture.completedFuture(Outcome.INSUFFICIENT);
            }
            return plugin.lives().redeem(uuid, releaseLives)
                    .handle((redeemed, error) -> error == null && Boolean.TRUE.equals(redeemed))
                    .thenCompose(success -> success
                            ? CompletableFuture.completedFuture(Outcome.PAID)
                            : economy.deposit(uuid, cost).thenApply(refunded -> Outcome.REFUNDED));
        });

        flow.whenComplete((outcome, error) -> {
            inFlight.remove(uuid);
            if (error != null) {
                plugin.getLogger().log(Level.SEVERE, "Błąd wykupu gracza " + uuid, error);
            }
            Schedulers.runForPlayer(plugin, uuid, p -> {
                if (error != null) {
                    messages.send(p, "general.db-error");
                } else if (outcome == Outcome.PAID) {
                    messages.send(p, "buyout.paid", "cost", costText);
                } else if (outcome == Outcome.INSUFFICIENT) {
                    messages.send(p, "buyout.insufficient", "cost", costText);
                } else {
                    messages.send(p, "buyout.refunded", "cost", costText);
                }
            });
        });
    }
}
