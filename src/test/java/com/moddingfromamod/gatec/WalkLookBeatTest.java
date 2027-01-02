package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

/** When the walk-look film may say that eases ending on different beats were only delivered late (#171). */
class WalkLookBeatTest {

    @Test
    void posesSentOnOneBeatAreOneClock() {
        assertTrue(VanillaWalkLookClientTest.onOneBeat(List.of(100L, 100L, 103L), 3),
                "the head's pose of one beat and the legs' of the next");
    }

    @Test
    void aHeadOnABeatOfItsOwnIsNever() {
        assertFalse(VanillaWalkLookClientTest.onOneBeat(List.of(100L, 103L, 101L), 3));
        assertFalse(VanillaWalkLookClientTest.onOneBeat(List.of(100L, 101L, 102L), 3), "re-posed every tick");
    }

    @Test
    void whatTheServerDoesNotKnowIsNotExcused() {
        assertFalse(VanillaWalkLookClientTest.onOneBeat(Arrays.asList(100L, null), 3));
        assertFalse(VanillaWalkLookClientTest.onOneBeat(List.of(Long.MIN_VALUE, Long.MIN_VALUE), 3), "never sent");
        assertFalse(VanillaWalkLookClientTest.onOneBeat(List.of(), 3));
    }
}
