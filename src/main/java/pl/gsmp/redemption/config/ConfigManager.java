package pl.gsmp.redemption.config;

import org.bukkit.Location;
import pl.gsmp.redemption.RedemptionPlugin;

/** Zarządza config.yml: wczytuje ustawienia i zapisuje lokalizacje ustawiane przez administratora. */
public final class ConfigManager {

    private final RedemptionPlugin plugin;
    private volatile Settings settings;

    public ConfigManager(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    public void load() {
        plugin.reloadConfig();
        this.settings = Settings.from(plugin.getConfig(), plugin.getLogger());
    }

    public Settings settings() {
        return settings;
    }

    /** Zapisuje lokalizację pod podaną ścieżką i przeładowuje ustawienia. Wywoływane przez komendę admina. */
    public synchronized void setLocation(String path, Location location) {
        LocationCodec.write(plugin.getConfig(), path, location);
        plugin.saveConfig();
        load();
    }
}
