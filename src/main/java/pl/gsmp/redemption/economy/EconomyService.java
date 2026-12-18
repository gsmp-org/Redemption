package pl.gsmp.redemption.economy;

import net.milkbowl.vault.economy.Economy;
import net.milkbowl.vault.economy.EconomyResponse;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.plugin.RegisteredServiceProvider;
import pl.gsmp.redemption.RedemptionPlugin;

import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;

/**
 * Most do Vault API. Każda transakcja (pobranie / zwrot) to pojedyncze wywołanie providera ekonomii,
 * wykonywane poza wątkami regionów na puli I/O - nie blokuje gry.
 * <p>
 * Uwaga: provider ekonomii (np. EssentialsX, CMI) musi być bezpieczny wątkowo - wszystkie popularne
 * implementacje takie są. Wywołania nie dotykają świata gry.
 */
public final class EconomyService {

    private final RedemptionPlugin plugin;
    private volatile Economy economy;

    public EconomyService(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    /** Wiąże się z zarejestrowanym providerem Vault. Brak Vault nie wyłącza pluginu - wykup jest wtedy niedostępny. */
    public void hook() {
        RegisteredServiceProvider<Economy> registration = Bukkit.getServicesManager().getRegistration(Economy.class);
        if (registration == null) {
            this.economy = null;
            plugin.getLogger().warning("Nie znaleziono ekonomii Vault - wykup za G$ będzie niedostępny.");
            return;
        }
        this.economy = registration.getProvider();
        plugin.getLogger().info("Podłączono ekonomię: " + economy.getName());
    }

    public boolean isAvailable() {
        return economy != null;
    }

    public String format(double amount) {
        Economy current = economy;
        if (current != null) {
            return current.format(amount);
        }
        return String.format(Locale.US, "%.2f %s", amount, plugin.settings().economy().currency());
    }

    /** Pobiera środki. Wynik {@code true} oznacza, że transakcja została zatwierdzona przez providera. */
    public CompletableFuture<Boolean> withdraw(UUID uuid, double amount) {
        Economy current = economy;
        if (current == null) {
            return CompletableFuture.completedFuture(false);
        }
        return CompletableFuture.supplyAsync(() -> {
            OfflinePlayer account = Bukkit.getOfflinePlayer(uuid);
            EconomyResponse response = current.withdrawPlayer(account, amount);
            if (!response.transactionSuccess()) {
                plugin.getLogger().fine("Odmowa pobrania " + amount + " od " + uuid + ": " + response.errorMessage);
            }
            return response.transactionSuccess();
        }, plugin.ioExecutor()).exceptionally(error -> {
            plugin.getLogger().log(Level.SEVERE, "Błąd transakcji Vault (withdraw) dla " + uuid, error);
            return false;
        });
    }

    /** Zwraca środki - używane do kompensacji, gdy stan gracza zmienił się w trakcie wykupu. */
    public CompletableFuture<Boolean> deposit(UUID uuid, double amount) {
        Economy current = economy;
        if (current == null) {
            return CompletableFuture.completedFuture(false);
        }
        return CompletableFuture.supplyAsync(() -> {
            OfflinePlayer account = Bukkit.getOfflinePlayer(uuid);
            return current.depositPlayer(account, amount).transactionSuccess();
        }, plugin.ioExecutor()).exceptionally(error -> {
            plugin.getLogger().log(Level.SEVERE, "Błąd transakcji Vault (deposit) dla " + uuid
                    + " - wymagana ręczna korekta kwoty " + amount, error);
            return false;
        });
    }
}
