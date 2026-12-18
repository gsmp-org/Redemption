package pl.gsmp.redemption.database;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;

import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.Executor;

/**
 * Pula połączeń HikariCP (SQLite lub MySQL). Wszystkie zapytania wykonywane są w puli I/O,
 * nigdy na wątkach regionów - wątek gry nie czeka na bazę.
 */
public final class DatabaseManager implements AutoCloseable {

    static final String CREATE_TABLE = """
            CREATE TABLE IF NOT EXISTS redemption_players (
                uuid VARCHAR(36) NOT NULL PRIMARY KEY,
                name VARCHAR(32) NOT NULL,
                lives INT NOT NULL,
                player_status VARCHAR(16) NOT NULL,
                jail_seconds INT NOT NULL,
                updated_at BIGINT NOT NULL
            )""";

    @FunctionalInterface
    public interface SqlFunction<T> {
        T apply(Connection connection) throws SQLException;
    }

    @FunctionalInterface
    public interface SqlAction {
        void run(Connection connection) throws SQLException;
    }

    private final RedemptionPlugin plugin;
    private final Settings.Storage storage;
    private final Executor executor;
    private HikariDataSource dataSource;

    public DatabaseManager(RedemptionPlugin plugin, Settings.Storage storage, Executor executor) {
        this.plugin = plugin;
        this.storage = storage;
        this.executor = executor;
    }

    /** Uruchamia pulę i tworzy schemat. Wywoływane raz przy starcie (blokujące, ale tylko na onEnable). */
    public void start() throws SQLException {
        dataSource = new HikariDataSource(buildConfig());
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement()) {
            statement.executeUpdate(CREATE_TABLE);
        }
        plugin.getLogger().info("Połączono z bazą danych (" + (isMySql() ? "MySQL" : "SQLite") + ").");
    }

    public boolean isMySql() {
        return storage.mysql();
    }

    /** Zapytanie odczytu wykonywane asynchronicznie. */
    public <T> CompletableFuture<T> query(SqlFunction<T> function) {
        return CompletableFuture.supplyAsync(() -> {
            try (Connection connection = dataSource.getConnection()) {
                return function.apply(connection);
            } catch (SQLException e) {
                throw new CompletionException(e);
            }
        }, executor);
    }

    /** Operacja zapisu wykonywana asynchronicznie. */
    public CompletableFuture<Void> execute(SqlAction action) {
        return query(connection -> {
            action.run(connection);
            return null;
        });
    }

    @Override
    public void close() {
        if (dataSource != null && !dataSource.isClosed()) {
            dataSource.close();
        }
    }

    private HikariConfig buildConfig() {
        HikariConfig config = new HikariConfig();
        config.setPoolName("Redemption-Pool");
        config.setConnectionTimeout(storage.connectionTimeoutMs());

        if (storage.mysql()) {
            config.setDriverClassName("com.mysql.cj.jdbc.Driver");
            String params = storage.mysqlParams() == null || storage.mysqlParams().isBlank()
                    ? "" : "?" + storage.mysqlParams();
            config.setJdbcUrl("jdbc:mysql://" + storage.mysqlHost() + ":" + storage.mysqlPort()
                    + "/" + storage.mysqlDatabase() + params);
            config.setUsername(storage.mysqlUser());
            config.setPassword(storage.mysqlPassword());
            config.setMaximumPoolSize(storage.poolSize());
        } else {
            File file = new File(storage.sqliteFile());
            if (!file.isAbsolute()) {
                file = new File(plugin.getDataFolder(), storage.sqliteFile());
            }
            File parent = file.getAbsoluteFile().getParentFile();
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                plugin.getLogger().warning("Nie udało się utworzyć folderu: " + parent);
            }
            config.setDriverClassName("org.sqlite.JDBC");
            // WAL + busy_timeout: czytelnicy nie blokują zapisu, a zapis czeka zamiast zgłaszać "database is locked".
            config.setJdbcUrl("jdbc:sqlite:" + file.getAbsolutePath() + "?journal_mode=WAL&busy_timeout=5000");
            // SQLite obsługuje jednego pisarza naraz - jedno połączenie eliminuje konflikty.
            config.setMaximumPoolSize(1);
        }
        return config;
    }
}
