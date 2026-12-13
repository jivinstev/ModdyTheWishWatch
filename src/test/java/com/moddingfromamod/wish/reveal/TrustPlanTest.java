package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A creature comes to you with hearts (#3060): who it plays for, how each size comes, where it stops, its clock. */
class TrustPlanTest {

    @Test
    void itPlaysOnlyWhenFriendlyOrFollowTurnsOn() {
        assertTrue(TrustPlan.plays(null, null, true, null, false), "friendly turned on");
        assertTrue(TrustPlan.plays(null, null, null, true, false), "follow turned on");
        assertTrue(TrustPlan.plays(true, false, true, true, false), "a friend now follows: follow turned on");
        assertTrue(TrustPlan.plays(false, null, true, true, false), "both on");
        assertFalse(TrustPlan.plays(true, null, true, null, false), "already a friend");
        assertFalse(TrustPlan.plays(true, true, true, true, false), "already both");
        assertFalse(TrustPlan.plays(true, true, false, false, false), "turned off");
        assertFalse(TrustPlan.plays(null, true, null, false, false), "stop following me");
        assertFalse(TrustPlan.plays(null, null, true, null, true), "told to stay: it is not coming to him");
        assertFalse(TrustPlan.plays(null, null, null, null, false), "rideable alone, or nothing");
    }

    @Test
    void sizeComesFromTheBoxAndSmallOnesLeap() {
        assertEquals(TrustPlan.Size.SMALL, TrustPlan.size(0.6, 0.85), "a wolf");
        assertEquals(TrustPlan.Size.MEDIUM, TrustPlan.size(0.6, 1.95), "a zombie");
        assertEquals(TrustPlan.Size.MEDIUM, TrustPlan.size(1.4, 2.7), "an iron golem still leaps (prototype probes)");
        assertEquals(TrustPlan.Size.LARGE, TrustPlan.size(2.4, 2.2), "a wide one");
        assertEquals(TrustPlan.Size.LARGE, TrustPlan.size(0.9, 2.9 * 1.5), "a scaled-up warden");
        assertEquals(TrustPlan.Size.BIG, TrustPlan.size(3.0, 8), "a big one");
        assertEquals(TrustPlan.Size.GIANT, TrustPlan.size(16, 8), "an ender dragon's parts together");
        assertEquals(TrustPlan.Size.GIANT, TrustPlan.size(4, 30), "a thirty-block giant");
        assertTrue(TrustPlan.Size.SMALL.leaps() && TrustPlan.Size.MEDIUM.leaps());
        assertFalse(TrustPlan.Size.LARGE.leaps() || TrustPlan.Size.BIG.leaps() || TrustPlan.Size.GIANT.leaps());
        TrustPlan.Size prev = null;
        for (TrustPlan.Size s : TrustPlan.Size.values()) {
            assertTrue(prev == null || s.pitch < prev.pitch, "bigger is lower: " + s);
            prev = s;
        }
    }

    @Test
    void itStopsTwoBlocksPlusItsRadiusInFrontOfHim() {
        assertEquals(2.3, TrustPlan.stopDistance(0.6), 1e-9, "a wolf");
        assertEquals(10, TrustPlan.stopDistance(16), 1e-9, "a giant 16 wide");
        assertTrue(TrustPlan.arrived(TrustPlan.stopDistance(0.6) + 0.9, TrustPlan.stopDistance(0.6)));
        assertFalse(TrustPlan.arrived(TrustPlan.stopDistance(0.6) + 1.5, TrustPlan.stopDistance(0.6)));
    }

    @Test
    void movesAreLowAndAtMostTwoBlocks() {
        assertEquals(TrustPlan.MAX_HOP, TrustPlan.hop(20, 2.3), 1e-9, "far: a full move");
        assertEquals(1.2, TrustPlan.hop(3.5, 2.3), 1e-9, "near: only what is left");
        assertEquals(0, TrustPlan.hop(1, 2.3), 1e-9, "never backwards");
        double[] leap = TrustPlan.push(TrustPlan.Size.SMALL, 2);
        assertEquals(0.34, leap[1], 1e-9, "the review's lower hop");
        assertEquals(0.27, leap[0], 1e-9);
        double[] step = TrustPlan.push(TrustPlan.Size.GIANT, 2);
        assertTrue(step[1] < leap[1], "a heavy step is a lurch, not a jump");
        // air drag carries a leap ~7.4 x its start speed; ground friction a step ~2.2 x: both about the move asked
        assertEquals(2, leap[0] * 7.4, 0.1);
        assertEquals(2, step[0] * 2.2, 0.1);
    }

    @Test
    void fiveHeartsThenTheWordsThenItIsOver() {
        int hearts = 0;
        for (int a = 0; a <= TrustPlan.ARRIVAL_TICKS; a++) {
            if (TrustPlan.heartAt(a)) {
                hearts++;
                assertTrue(a < TrustPlan.ARRIVAL_TICKS);
            }
        }
        assertEquals(5, hearts);
        assertTrue(TrustPlan.WORDS_TICK > TrustPlan.OPEN_TICK && TrustPlan.WORDS_TICK < TrustPlan.ARRIVAL_TICKS);
        assertTrue(TrustPlan.HOLD_TICKS >= TrustPlan.ARRIVAL_TICKS, "it holds still for the whole arrival");
        assertEquals(TrustPlan.FIRST_MOVE + TrustPlan.MAX_MOVES * TrustPlan.MOVE_EVERY + TrustPlan.ARRIVAL_TICKS,
                TrustPlan.MAX_TICKS);
        assertTrue(TrustPlan.MAX_TICKS * 50 + (TrustPlan.MAX_CREATURES - 1) * TrustPlan.QUEUE_GAP * 50
                < Reveals.FINALE_DEADLINE_MS, "a whole run of creatures ends before the wish stops waiting for it");
    }

    @Test
    void heartsAreInHisViewAndOnlyTheFirstTwoGetThem() {
        assertTrue(TrustPlan.heartsAtHead(TrustPlan.Size.SMALL));
        assertFalse(TrustPlan.heartsAtHead(TrustPlan.Size.GIANT), "a giant's hearts are at his eye height, not over it");
        assertEquals(1.15, TrustPlan.headHeight(0.85), 1e-9);
        assertEquals(8.5 - 3 - 0.5, TrustPlan.heartsAhead(8.5, 6), 1e-9, "on its near side");
        assertEquals(1.5, TrustPlan.heartsAhead(2, 6), 1e-9, "never closer than 1.5 to his eyes");
        assertTrue(TrustPlan.hearts(0) && TrustPlan.hearts(1));
        assertFalse(TrustPlan.hearts(2), "six wolves with five hearts each is a fountain");
    }

    @Test
    void aCreatureJoiningARunStartsOnATickTheCueHasNotSteppedYet() {
        int first = TrustPlan.startAt(-1, -TrustPlan.QUEUE_GAP);
        assertEquals(0, first, "the first creature of a new cue starts on its first step");
        assertEquals(TrustPlan.QUEUE_GAP, TrustPlan.startAt(-1, first), "the next one a gap later");
        assertEquals(TrustPlan.QUEUE_GAP, TrustPlan.startAt(3, first), "a gap after the one before, while that is ahead");
        // a creature that joins a cue already 20 ticks in: its first step (which sizes it) must be one the cue takes,
        // or it is never sized and its first move throws (a crashed server tick)
        assertEquals(21, TrustPlan.startAt(20, first), "joined after the cue stepped tick 20: it starts on tick 21");
        for (int stepped = -1; stepped < 200; stepped++) {
            assertTrue(TrustPlan.startAt(stepped, first) > stepped, "never a tick already stepped: " + stepped);
        }
    }
}
