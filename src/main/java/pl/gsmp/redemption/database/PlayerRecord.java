package pl.gsmp.redemption.database;

import pl.gsmp.redemption.lives.PlayerStatus;

import java.util.UUID;

/** Niezmienny obraz danych gracza zapisywany w bazie. */
public record PlayerRecord(UUID uuid, String name, int lives, PlayerStatus status, int jailSeconds) {
}
