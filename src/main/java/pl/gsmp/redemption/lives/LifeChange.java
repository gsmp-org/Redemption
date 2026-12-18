package pl.gsmp.redemption.lives;

/**
 * Wynik zmiany żyć.
 *
 * @param before     liczba żyć przed zmianą
 * @param after      liczba żyć po zmianie
 * @param eliminated gracz właśnie spadł do 0 żyć (ALIVE -> ELIMINATED)
 * @param revived    gracz wrócił do gry z kary (ELIMINATED/JAIL -> ALIVE)
 */
public record LifeChange(int before, int after, boolean eliminated, boolean revived) {
}
