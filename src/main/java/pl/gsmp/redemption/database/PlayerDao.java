package pl.gsmp.redemption.database;

import pl.gsmp.redemption.lives.PlayerStatus;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/** Operacje na tabeli redemption_players. Każda metoda jest asynchroniczna. */
public final class PlayerDao {

    private static final String SELECT =
            "SELECT name, lives, player_status, jail_seconds FROM redemption_players WHERE uuid = ?";

    private static final String UPSERT_SQLITE = """
            INSERT INTO redemption_players (uuid, name, lives, player_status, jail_seconds, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON CONFLICT(uuid) DO UPDATE SET
                name = excluded.name,
                lives = excluded.lives,
                player_status = excluded.player_status,
                jail_seconds = excluded.jail_seconds,
                updated_at = excluded.updated_at""";

    private static final String UPSERT_MYSQL = """
            INSERT INTO redemption_players (uuid, name, lives, player_status, jail_seconds, updated_at)
            VALUES (?, ?, ?, ?, ?, ?)
            ON DUPLICATE KEY UPDATE
                name = VALUES(name),
                lives = VALUES(lives),
                player_status = VALUES(player_status),
                jail_seconds = VALUES(jail_seconds),
                updated_at = VALUES(updated_at)""";

    private final DatabaseManager database;

    public PlayerDao(DatabaseManager database) {
        this.database = database;
    }

    public CompletableFuture<Optional<PlayerRecord>> find(UUID uuid) {
        return database.query(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(SELECT)) {
                statement.setString(1, uuid.toString());
                try (ResultSet rs = statement.executeQuery()) {
                    if (!rs.next()) {
                        return Optional.<PlayerRecord>empty();
                    }
                    return Optional.of(new PlayerRecord(
                            uuid,
                            rs.getString("name"),
                            rs.getInt("lives"),
                            PlayerStatus.valueOf(rs.getString("player_status")),
                            rs.getInt("jail_seconds")));
                }
            }
        });
    }

    /** Zapisuje wiele rekordów w jednej transakcji (wsadowo). W razie błędu cała paczka jest wycofywana. */
    public CompletableFuture<Void> upsertAll(List<PlayerRecord> records) {
        if (records.isEmpty()) {
            return CompletableFuture.completedFuture(null);
        }
        String sql = database.isMySql() ? UPSERT_MYSQL : UPSERT_SQLITE;
        return database.execute(connection -> writeBatch(connection, sql, records));
    }

    private static void writeBatch(Connection connection, String sql, List<PlayerRecord> records) throws SQLException {
        boolean previousAutoCommit = connection.getAutoCommit();
        connection.setAutoCommit(false);
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            long now = System.currentTimeMillis();
            for (PlayerRecord record : records) {
                statement.setString(1, record.uuid().toString());
                statement.setString(2, record.name());
                statement.setInt(3, record.lives());
                statement.setString(4, record.status().name());
                statement.setInt(5, record.jailSeconds());
                statement.setLong(6, now);
                statement.addBatch();
            }
            statement.executeBatch();
            connection.commit();
        } catch (SQLException e) {
            connection.rollback();
            throw e;
        } finally {
            connection.setAutoCommit(previousAutoCommit);
        }
    }
}
