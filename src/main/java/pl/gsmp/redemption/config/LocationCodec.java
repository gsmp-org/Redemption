package pl.gsmp.redemption.config;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.logging.Logger;

/** Odczyt i zapis lokalizacji w config.yml w postaci sekcji: world, x, y, z, yaw, pitch. */
public final class LocationCodec {

    private LocationCodec() {
    }

    /** Zwraca lokalizację albo {@code null}, gdy sekcja nie istnieje lub świat nie jest załadowany. */
    public static Location read(FileConfiguration config, String path, Logger log) {
        ConfigurationSection section = config.getConfigurationSection(path);
        if (section == null) {
            return null;
        }
        String worldName = section.getString("world");
        World world = worldName == null ? null : Bukkit.getWorld(worldName);
        if (world == null) {
            log.warning("Świat '" + worldName + "' z sekcji '" + path + "' nie jest załadowany - lokalizacja pominięta.");
            return null;
        }
        return new Location(world,
                section.getDouble("x"),
                section.getDouble("y"),
                section.getDouble("z"),
                (float) section.getDouble("yaw"),
                (float) section.getDouble("pitch"));
    }

    public static void write(FileConfiguration config, String path, Location location) {
        config.set(path + ".world", location.getWorld() == null ? "world" : location.getWorld().getName());
        config.set(path + ".x", location.getX());
        config.set(path + ".y", location.getY());
        config.set(path + ".z", location.getZ());
        config.set(path + ".yaw", (double) location.getYaw());
        config.set(path + ".pitch", (double) location.getPitch());
    }
}
