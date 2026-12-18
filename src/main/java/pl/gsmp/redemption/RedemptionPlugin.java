package pl.gsmp.redemption;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.entity.Player;
import org.bukkit.event.Listener;
import org.bukkit.plugin.ServicePriority;
import org.bukkit.plugin.java.JavaPlugin;
import pl.gsmp.redemption.api.RedemptionAPI;
import pl.gsmp.redemption.config.ConfigManager;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.core.MessageService;
import pl.gsmp.redemption.core.Schedulers;
import pl.gsmp.redemption.commands.GulagCommand;
import pl.gsmp.redemption.commands.LivesAdminCommand;
import pl.gsmp.redemption.commands.WykupCommand;
import pl.gsmp.redemption.commands.ZyciaCommand;
import pl.gsmp.redemption.database.DatabaseManager;
import pl.gsmp.redemption.database.PlayerDao;
import pl.gsmp.redemption.economy.EconomyService;
import pl.gsmp.redemption.gulag.ArenaManager;
import pl.gsmp.redemption.lives.LivesService;
import pl.gsmp.redemption.listeners.CombatListener;
import pl.gsmp.redemption.listeners.ConnectionListener;
import pl.gsmp.redemption.listeners.DeathListener;
import pl.gsmp.redemption.listeners.RestrictionListener;
import pl.gsmp.redemption.punishment.BuyoutService;
import pl.gsmp.redemption.punishment.JailService;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.logging.Level;

/**
 * Punkt wejścia pluginu Redemption (Paper / Folia 26.2).
 * <p>
 * Architektura: serwisy są tworzone raz w {@link #onEnable()} i przekazywane przez referencję do pluginu.
 * Konfiguracja jest podmieniana atomowo przy przeładowaniu, więc każdy serwis zawsze czyta aktualne wartości.
 */
public final class RedemptionPlugin extends JavaPlugin {

    private static final int IO_THREADS = 4;

    private static RedemptionPlugin instance;

    private ConfigManager configManager;
    private MessageService messages;
    private ExecutorService ioExecutor;
    private DatabaseManager database;
    private EconomyService economy;
    private LivesService lives;
    private JailService jail;
    private ArenaManager arena;
    private BuyoutService buyout;

    public static RedemptionPlugin get() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        saveDefaultConfig();

        this.configManager = new ConfigManager(this);
        this.configManager.load();
        this.messages = new MessageService(this);
        this.messages.reload();
        this.ioExecutor = Executors.newFixedThreadPool(IO_THREADS, daemonThreads("Redemption-IO"));

        this.database = new DatabaseManager(this, settings().storage(), ioExecutor);
        try {
            database.start();
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "Nie udało się uruchomić bazy danych - plugin zostaje wyłączony.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        this.economy = new EconomyService(this);
        this.economy.hook();

        this.lives = new LivesService(this, new PlayerDao(database));
        this.jail = new JailService(this);
        this.arena = new ArenaManager(this);
        this.buyout = new BuyoutService(this);

        getServer().getServicesManager().register(RedemptionAPI.class, lives, this, ServicePriority.Normal);

        registerListeners();
        registerCommands();
        startAutosave();
        loadOnlinePlayers();

        if (!settings().arena().isComplete() && settings().arena().enabled()) {
            getLogger().warning("Arena Gułagu nie jest kompletna - ustaw punkty przez /livesadmin setgulag.");
        }
        if (settings().jail().spawn() == null) {
            getLogger().warning("Strefa więzienia nie ma spawnu - ustaw ją przez /livesadmin setjailspawn.");
        }
        getLogger().info("Redemption włączony (folia-supported).");
    }

    @Override
    public void onDisable() {
        if (arena != null) {
            arena.shutdown();
        }
        if (jail != null) {
            jail.shutdown();
        }
        if (lives != null) {
            lives.flushBlocking();
        }
        if (database != null) {
            database.close();
        }
        if (ioExecutor != null) {
            ioExecutor.shutdown();
            try {
                if (!ioExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                    ioExecutor.shutdownNow();
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        Bukkit.getGlobalRegionScheduler().cancelTasks(this);
        Bukkit.getAsyncScheduler().cancelTasks(this);
    }

    // ------------------------------------------------------------------ dostęp do serwisów

    public Settings settings() {
        return configManager.settings();
    }

    public ConfigManager configManager() {
        return configManager;
    }

    public MessageService messages() {
        return messages;
    }

    public ExecutorService ioExecutor() {
        return ioExecutor;
    }

    public EconomyService economy() {
        return economy;
    }

    public LivesService lives() {
        return lives;
    }

    public JailService jail() {
        return jail;
    }

    public ArenaManager arena() {
        return arena;
    }

    public BuyoutService buyout() {
        return buyout;
    }

    // ------------------------------------------------------------------ rejestracja

    private void registerListeners() {
        Listener[] listeners = {
                new ConnectionListener(this),
                new DeathListener(this),
                new RestrictionListener(this),
                new CombatListener(this)
        };
        for (Listener listener : listeners) {
            getServer().getPluginManager().registerEvents(listener, this);
        }
    }

    private void registerCommands() {
        bind("zycia", new ZyciaCommand(this));
        bind("wykup", new WykupCommand(this));
        GulagCommand gulag = new GulagCommand(this);
        bind("gulag", gulag);
        bind("livesadmin", new LivesAdminCommand(this));
    }

    private void bind(String name, org.bukkit.command.CommandExecutor executor) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            getLogger().severe("Brak komendy /" + name + " w plugin.yml.");
            return;
        }
        command.setExecutor(executor);
        if (executor instanceof org.bukkit.command.TabCompleter completer) {
            command.setTabCompleter(completer);
        }
    }

    /** Cykliczny zapis zmienionych danych na puli asynchronicznej (nie na wątku regionu). */
    private void startAutosave() {
        int seconds = settings().lives().autosaveSeconds();
        Schedulers.asyncRepeating(this, () -> lives.flushDirty(), seconds, seconds);
    }

    /** Po przeładowaniu pluginu gracze już online muszą dostać swój stan kary. */
    private void loadOnlinePlayers() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            lives.load(player.getUniqueId(), player.getName()).thenAccept(state ->
                    Schedulers.runForEntity(this, player, () -> jail.restoreOnJoin(player, state.status())));
        }
    }

    private static ThreadFactory daemonThreads(String prefix) {
        AtomicInteger counter = new AtomicInteger(1);
        return runnable -> {
            Thread thread = new Thread(runnable, prefix + "-" + counter.getAndIncrement());
            thread.setDaemon(true);
            return thread;
        };
    }
}
