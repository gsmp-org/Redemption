package pl.gsmp.redemption.lives;

import org.junit.jupiter.api.Test;
import pl.gsmp.redemption.database.PlayerRecord;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PlayerStateTest {

    private static final int MAX = 3;

    private static PlayerState alive(int lives) {
        return PlayerState.fresh(UUID.randomUUID(), "Tester", lives);
    }

    @Test
    void deathToZeroEliminatesPlayer() {
        PlayerState state = alive(1);
        LifeChange change = state.applyLives(lives -> lives - 1, MAX);

        assertEquals(1, change.before());
        assertEquals(0, change.after());
        assertTrue(change.eliminated());
        assertFalse(change.revived());
        assertEquals(PlayerStatus.ELIMINATED, state.status());
    }

    @Test
    void livesAreClampedToMaximum() {
        PlayerState state = alive(3);
        LifeChange change = state.applyLives(lives -> lives + 5, MAX);

        assertEquals(MAX, change.after());
        assertEquals(MAX, state.lives());
    }

    @Test
    void livesNeverGoBelowZero() {
        PlayerState state = alive(1);
        state.applyLives(lives -> lives - 10, MAX);

        assertEquals(0, state.lives());
    }

    @Test
    void addingLifeToEliminatedPlayerRevivesThem() {
        PlayerState state = alive(1);
        state.applyLives(lives -> lives - 1, MAX);
        LifeChange change = state.applyLives(lives -> lives + 1, MAX);

        assertTrue(change.revived());
        assertEquals(PlayerStatus.ALIVE, state.status());
        assertEquals(1, state.lives());
    }

    @Test
    void redeemOnlyWorksForPlayersInPenalty() {
        PlayerState alive = alive(3);
        assertFalse(alive.redeem(1, MAX).isPresent(), "gracz w grze nie może być przywrócony");

        PlayerState eliminated = alive(1);
        eliminated.applyLives(lives -> 0, MAX);
        Optional<LifeChange> change = eliminated.redeem(1, MAX);

        assertTrue(change.isPresent());
        assertEquals(PlayerStatus.ALIVE, eliminated.status());
        assertEquals(1, eliminated.lives());
    }

    @Test
    void redeemIsAtomicSecondCallFails() {
        PlayerState state = alive(1);
        state.applyLives(lives -> 0, MAX);

        assertTrue(state.redeem(1, MAX).isPresent());
        assertFalse(state.redeem(1, MAX).isPresent(), "drugi wykup nie może przejść po pierwszym");
    }

    @Test
    void sentenceStartsOnlyFromEliminated() {
        PlayerState state = alive(3);
        assertFalse(state.beginSentence());

        state.applyLives(lives -> 0, MAX);
        assertTrue(state.beginSentence());
        assertEquals(PlayerStatus.JAIL, state.status());
        assertFalse(state.beginSentence(), "kara nie może wystartować dwukrotnie");
    }

    @Test
    void jailSecondsCountOnlyWhileJailed() {
        PlayerState state = alive(1);
        assertEquals(0, state.addJailSecond());

        state.applyLives(lives -> 0, MAX);
        state.beginSentence();
        assertEquals(1, state.addJailSecond());
        assertEquals(2, state.addJailSecond());
    }

    @Test
    void reviveFromJailResetsJailProgress() {
        PlayerState state = alive(1);
        state.applyLives(lives -> 0, MAX);
        state.beginSentence();
        state.addJailSecond();
        state.redeem(1, MAX);

        assertEquals(0, state.jailSeconds());
    }

    @Test
    void snapshotIsReturnedOnlyWhenDirty() {
        PlayerState state = PlayerState.fromRecord(
                new PlayerRecord(UUID.randomUUID(), "Tester", 2, PlayerStatus.ALIVE, 0));

        assertFalse(state.snapshotIfDirty().isPresent(), "świeżo wczytany stan nie jest zmieniony");

        state.applyLives(lives -> lives - 1, MAX);
        Optional<PlayerRecord> snapshot = state.snapshotIfDirty();
        assertTrue(snapshot.isPresent());
        assertEquals(1, snapshot.get().lives());
        assertFalse(state.snapshotIfDirty().isPresent(), "znacznik zmiany jest czyszczony po migawce");

        state.markDirty();
        assertTrue(state.snapshotIfDirty().isPresent(), "po błędzie zapisu stan wraca do kolejki");
    }
}
