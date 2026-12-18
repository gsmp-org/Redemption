package pl.gsmp.redemption.lives;

/**
 * Stan kary gracza.
 * <ul>
 *     <li>{@link #ALIVE} - normalna gra.</li>
 *     <li>{@link #ELIMINATED} - 0 żyć, gracz czeka na wybór ścieżki (więzienie / wykup / Gułag).</li>
 *     <li>{@link #JAIL} - gracz odbywa karę w strefie AFK (licznik czasu online).</li>
 * </ul>
 * Pobyt w kolejce i na arenie Gułagu jest stanem wykonawczym - gracz pozostaje wtedy w {@link #ELIMINATED}.
 */
public enum PlayerStatus {
    ALIVE,
    ELIMINATED,
    JAIL;

    /** Czy gracz podlega ograniczeniom strefy kary. */
    public boolean isPenalty() {
        return this != ALIVE;
    }
}
