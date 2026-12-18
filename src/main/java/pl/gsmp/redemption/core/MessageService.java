package pl.gsmp.redemption.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import pl.gsmp.redemption.RedemptionPlugin;
import pl.gsmp.redemption.config.Settings;
import pl.gsmp.redemption.lives.PlayerStatus;

import java.io.File;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Ładuje messages.yml i buduje komponenty Adventure z podstawianiem zmiennych {klucz}. */
public final class MessageService {

    private static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.legacyAmpersand();
    private static final long WARN_COOLDOWN_MS = 2_000L;

    private final RedemptionPlugin plugin;
    private final Map<String, Long> lastWarning = new ConcurrentHashMap<>();
    private volatile FileConfiguration messages;

    public MessageService(RedemptionPlugin plugin) {
        this.plugin = plugin;
    }

    public void reload() {
        File file = new File(plugin.getDataFolder(), "messages.yml");
        if (!file.exists()) {
            plugin.saveResource("messages.yml", false);
        }
        YamlConfiguration loaded = YamlConfiguration.loadConfiguration(file);
        try (Reader reader = new InputStreamReader(plugin.getResource("messages.yml"), StandardCharsets.UTF_8)) {
            loaded.setDefaults(YamlConfiguration.loadConfiguration(reader));
        } catch (Exception ignored) {
            // Brak domyślnych wartości w jarze - używamy wyłącznie pliku na dysku.
        }
        this.messages = loaded;
    }

    public String raw(String key) {
        return messages.getString(key, "<brak komunikatu: " + key + ">");
    }

    /** Składa komunikat z prefiksem. Parametry podawane parami: "klucz", wartość, ... */
    public Component component(String key, Object... placeholders) {
        return LEGACY.deserialize(raw("prefix") + fill(raw(key), placeholders));
    }

    /** Komunikat bez prefiksu - np. dla tekstów doklejanych do innych linii. */
    public Component plain(String key, Object... placeholders) {
        return LEGACY.deserialize(fill(raw(key), placeholders));
    }

    public void send(CommandSender receiver, String key, Object... placeholders) {
        receiver.sendMessage(component(key, placeholders));
    }

    /** Ostrzeżenie z cooldownem - chroni przed zalewaniem czatu przy ciągłych próbach (np. ruchu w strefie). */
    public void warn(Player player, String key, Object... placeholders) {
        String throttleKey = player.getUniqueId() + ":" + key;
        long now = System.currentTimeMillis();
        Long last = lastWarning.get(throttleKey);
        if (last != null && now - last < WARN_COOLDOWN_MS) {
            return;
        }
        lastWarning.put(throttleKey, now);
        player.sendMessage(component(key, placeholders));
    }

    public void forget(UUID uuid) {
        String prefix = uuid + ":";
        lastWarning.keySet().removeIf(k -> k.startsWith(prefix));
    }

    /** Nazwa stanu gracza (z kodami kolorów) do użycia jako parametr innego komunikatu. */
    public String statusName(PlayerStatus status) {
        return raw("status." + status.name());
    }

    /** Przycisk klikalny wykonujący komendę po kliknięciu, z podpowiedzią po najechaniu. */
    public Component button(String key, String command, Object... placeholders) {
        return LEGACY.deserialize(fill(raw(key), placeholders))
                .clickEvent(ClickEvent.runCommand(command))
                .hoverEvent(HoverEvent.showText(LEGACY.deserialize(fill(raw(key + "-hover"), placeholders))));
    }

    /** Wysyła graczowi listę dostępnych ścieżek odkupienia (przyciski) - tylko te aktualnie włączone. */
    public void sendPathChoices(Player player) {
        Settings settings = plugin.settings();
        Component row = Component.empty();
        boolean first = true;

        if (settings.jail().enabled()) {
            row = row.append(button("paths.jail", "/zycia wiezienie"));
            first = false;
        }
        if (settings.economy().enabled()) {
            row = row.append(first ? Component.empty() : Component.space())
                    .append(button("paths.buyout", "/wykup",
                            "cost", plugin.economy().format(settings.economy().buyoutCost())));
            first = false;
        }
        if (settings.arena().enabled() && settings.arena().isComplete()) {
            row = row.append(first ? Component.empty() : Component.space())
                    .append(button("paths.gulag", "/gulag dolacz"));
        }

        player.sendMessage(plain("lives.choose-path"));
        player.sendMessage(row);
    }

    /** Format czasu: "1h 00m 00s" lub "05m 09s". */
    public static String formatDuration(long totalSeconds) {
        long s = Math.max(0, totalSeconds);
        long hours = s / 3600;
        long minutes = (s % 3600) / 60;
        long seconds = s % 60;
        return hours > 0
                ? String.format("%dh %02dm %02ds", hours, minutes, seconds)
                : String.format("%02dm %02ds", minutes, seconds);
    }

    private static String fill(String template, Object... placeholders) {
        String result = template;
        for (int i = 0; i + 1 < placeholders.length; i += 2) {
            result = result.replace("{" + placeholders[i] + "}", String.valueOf(placeholders[i + 1]));
        }
        return result;
    }
}
