package com.mcmiddleearth.architect.slabSmooth;

import com.mcmiddleearth.architect.slabSmooth.core.Options;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PlayerOptionsTest {

    private final UUID alice = UUID.randomUUID(), bob = UUID.randomUUID();

    @Test
    void eachPlayerGetsACopyOfTheDefaults() {
        Options defaults = new Options();
        defaults.band = 3;
        PlayerOptions options = new PlayerOptions(defaults);

        Options first = options.of(alice);
        assertEquals(3, first.band);
        assertNotSame(defaults, first);
        assertNotSame(first, options.of(alice), "a new copy every time");

        options.set(alice, "band", "1");
        assertEquals(1, options.of(alice).band);
        assertEquals(3, options.of(bob).band, "another player keeps the defaults");
        assertEquals(3, defaults.band, "the defaults they were built from are never touched");

        defaults.band = 4;
        assertEquals(3, options.of(bob).band, "and later changes to those don't reach them either");
    }

    @Test
    void aChangeDoesNotReachAnOptionsAlreadyHandedOut() {
        PlayerOptions options = new PlayerOptions(new Options());
        Options handedOut = options.of(alice);

        options.set(alice, "band", "4");
        assertEquals(2, handedOut.band);
        handedOut.band = 0;
        assertEquals(4, options.of(alice).band, "and editing a copy changes nothing here");

        assertThrows(IllegalArgumentException.class, () -> options.set(alice, "band", "99"));
        assertEquals(4, options.of(alice).band, "a bad value changes nothing");
    }

    @Test
    void aPlayersOwnChangeSurvivesAndTheRestFollowsTheNewDefaults() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "band", "3");
        Options newDefaults = new Options();
        newDefaults.cliff = 9;

        PlayerOptions after = new PlayerOptions(newDefaults, before, pack -> true);

        assertEquals(3, after.of(alice).band);
        assertEquals(9, after.of(alice).cliff, "what the player did not change follows the new defaults");
        assertEquals(9, after.of(bob).cliff);
        assertEquals(2, after.of(bob).band, "a player without changes has the defaults");
        after.set(alice, "band", "1");
        assertEquals(3, before.of(alice).band, "the old object is not touched by the new one");
    }

    @Test
    void aValueThePlayerSetCountsAsTheirOwnEvenWhenItEqualsTheDefaultOfThatMoment() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "band", "2");
        Options newDefaults = new Options();
        newDefaults.band = 4;

        PlayerOptions after = new PlayerOptions(newDefaults, before, pack -> true);

        assertEquals(2, after.of(alice).band);
        assertEquals(4, after.of(bob).band);
    }

    @Test
    void theStoredValueIsTheOneOptionsGivesBack() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "sigma", "3");
        Options newDefaults = new Options();
        newDefaults.sigma = 1;

        PlayerOptions after = new PlayerOptions(newDefaults, before, pack -> true);

        assertEquals(3.0, after.of(alice).sigma);
        assertEquals("3.0", after.of(alice).values().get("sigma"));
    }

    @Test
    void aNamedPackSurvivesOnlyWhileThePackIsKnown() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.namePack(alice, "Human");
        before.namePack(bob, "Gone");

        PlayerOptions after = new PlayerOptions(new Options(), before, "Human"::equals);

        assertEquals("Human", after.namedPack(alice));
        assertNull(after.namedPack(bob), "a pack that is no longer known goes back to automatic");
        assertEquals("Gone", before.namedPack(bob), "the old object is not touched");
    }

    @Test
    void aPlayerKeepsTheirChangesWhenTheirPackIsGone() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "band", "3");
        before.namePack(alice, "Gone");

        PlayerOptions after = new PlayerOptions(new Options(), before, pack -> false);

        assertEquals(3, after.of(alice).band);
        assertNull(after.namedPack(alice));
    }

    @Test
    void resetAfterCarryingOverGivesTheNewDefaults() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "band", "3");
        before.namePack(alice, "Human");
        Options newDefaults = new Options();
        newDefaults.band = 1;
        PlayerOptions after = new PlayerOptions(newDefaults, before, pack -> true);

        after.reset(alice);

        assertEquals(1, after.of(alice).band);
        assertNull(after.namedPack(alice));
    }

    @Test
    void aBadValueChangesNothingAfterCarryingOverEither() {
        PlayerOptions before = new PlayerOptions(new Options());
        before.set(alice, "band", "3");
        PlayerOptions after = new PlayerOptions(new Options(), before, pack -> true);

        assertThrows(IllegalArgumentException.class, () -> after.set(alice, "band", "99"));
        assertThrows(IllegalArgumentException.class, () -> after.set(alice, "nope", "1"));
        assertThrows(IllegalArgumentException.class, () -> after.set(bob, "band", "99"));
        assertEquals(3, after.of(alice).band);
        assertEquals(2, after.of(bob).band);
    }

    @Test
    void resetAlsoForgetsTheNamedPack() {
        PlayerOptions options = new PlayerOptions(new Options());
        assertNull(options.namedPack(alice), "automatic until a pack is named");

        options.set(alice, "band", "4");
        options.namePack(alice, "Human");
        options.namePack(bob, "Elf");
        assertEquals("Human", options.namedPack(alice));

        options.reset(alice);
        assertEquals(2, options.of(alice).band);
        assertNull(options.namedPack(alice));
        assertEquals("Elf", options.namedPack(bob), "only this player");

        options.namePack(bob, null);
        assertNull(options.namedPack(bob), "null goes back to automatic");
    }
}
