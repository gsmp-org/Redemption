package pl.gsmp.redemption.config;

import org.bukkit.Location;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Locale;
import java.util.Set;
import java.util.logging.Logger;
import java.util.stream.Collectors;

/**
 * Niezmienialny zestaw ustawień wczytany z config.yml. Podmieniany atomowo przy /livesadmin reload.
 */
public record Settings(
        Storage storage,
        Lives lives,
        Economy economy,
        Jail jail,
        Arena arena,
        Set<String> allowedCommands
) {

    public static Settings from(FileConfiguration c, Logger log) {
        Storage storage = new Storage(
                "mysql".equalsIgnoreCase(c.getString("storage.type", "sqlite")),
                c.getString("storage.sqlite.file", "data/redemption.db"),
                c.getString("storage.mysql.host", "localhost"),
                c.getInt("storage.mysql.port", 3306),
                c.getString("storage.mysql.database", "redemption"),
                c.getString("storage.mysql.username", "redemption"),
                c.getString("storage.mysql.password", ""),
                c.getString("storage.mysql.params", ""),
                Math.max(1, c.getInt("storage.pool-size", 6)),
                Math.max(1000L, c.getLong("storage.connection-timeout-ms", 5000L))
        );

        int max = Math.max(1, c.getInt("lives.max", 3));
        Lives lives = new Lives(
                clamp(c.getInt("lives.starting", 3), 0, max),
                max,
                Math.max(0, c.getInt("lives.death-penalty", 1)),
                Math.max(0, c.getInt("lives.pvp-kill-reward", 1)),
                clamp(c.getInt("lives.release-lives", 1), 1, max),
                Math.max(5, c.getInt("lives.autosave-seconds", 60))
        );

        Economy economy = new Economy(
                c.getBoolean("economy.enabled", true),
                Math.max(0d, c.getDouble("economy.buyout-cost", 10000.0d)),
                c.getString("economy.currency", "G$")
        );

        Jail jail = new Jail(
                c.getBoolean("jail.enabled", true),
                Math.max(1, c.getInt("jail.duration-seconds", 3600)),
                Math.max(1d, c.getDouble("jail.zone-radius", 30.0d)),
                LocationCodec.read(c, "jail.spawn", log),
                LocationCodec.read(c, "jail.release", log)
        );

        Arena arena = new Arena(
                c.getBoolean("arena.enabled", true),
                Math.max(1, c.getInt("arena.countdown-seconds", 5)),
                Math.max(30, c.getInt("arena.max-fight-seconds", 300)),
                LocationCodec.read(c, "arena.pos1", log),
                LocationCodec.read(c, "arena.pos2", log),
                LocationCodec.read(c, "arena.spawn1", log),
                LocationCodec.read(c, "arena.spawn2", log)
        );

        Set<String> allowed = c.getStringList("allowed-commands").stream()
                .map(s -> s.toLowerCase(Locale.ROOT))
                .collect(Collectors.toUnmodifiableSet());

        return new Settings(storage, lives, economy, jail, arena, allowed);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /** Parametry bazy danych. */
    public record Storage(boolean mysql, String sqliteFile, String mysqlHost, int mysqlPort,
                          String mysqlDatabase, String mysqlUser, String mysqlPassword, String mysqlParams,
                          int poolSize, long connectionTimeoutMs) {
    }

    /** Zasady żyć. */
    public record Lives(int starting, int max, int deathPenalty, int pvpKillReward,
                        int releaseLives, int autosaveSeconds) {
    }

    /** Ustawienia ekonomii (wykup). */
    public record Economy(boolean enabled, double buyoutCost, String currency) {
    }

    /** Strefa AFK / więzienie. */
    public record Jail(boolean enabled, int durationSeconds, double zoneRadius,
                       Location spawn, Location release) {

        /** Czy gracz znajduje się w strefie kary. Bez skonfigurowanego spawnu strefa nie ogranicza ruchu. */
        public boolean contains(Location location) {
            if (spawn == null) {
                return true;
            }
            if (location.getWorld() == null || !location.getWorld().equals(spawn.getWorld())) {
                return false;
            }
            double dx = location.getX() - spawn.getX();
            double dz = location.getZ() - spawn.getZ();
            return dx * dx + dz * dz <= zoneRadius * zoneRadius;
        }
    }

    /** Arena Gułag 1v1. */
    public record Arena(boolean enabled, int countdownSeconds, int maxFightSeconds,
                        Location pos1, Location pos2, Location spawn1, Location spawn2) {

        public boolean isComplete() {
            return pos1 != null && pos2 != null && spawn1 != null && spawn2 != null;
        }

        /** Czy lokalizacja leży wewnątrz prostopadłościanu areny (granice włącznie). */
        public boolean contains(Location location) {
            if (!isComplete() || location.getWorld() == null || !location.getWorld().equals(pos1.getWorld())) {
                return false;
            }
            double minX = Math.min(pos1.getX(), pos2.getX());
            double maxX = Math.max(pos1.getX(), pos2.getX());
            double minY = Math.min(pos1.getY(), pos2.getY());
            double maxY = Math.max(pos1.getY(), pos2.getY());
            double minZ = Math.min(pos1.getZ(), pos2.getZ());
            double maxZ = Math.max(pos1.getZ(), pos2.getZ());
            return location.getX() >= minX && location.getX() <= maxX
                    && location.getY() >= minY - 1 && location.getY() <= maxY + 2
                    && location.getZ() >= minZ && location.getZ() <= maxZ;
        }
    }
}
