package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** The Go somewhere ring's timing and its landing rules, decided here rather than in play. */
class TravelPlanTest {

    @Test
    void theDepartureFoldsFliesDropsThenHeGoes() {
        assertTrue(TravelPlan.FOLD < TravelPlan.FLY && TravelPlan.FLY < TravelPlan.DROP && TravelPlan.DROP < TravelPlan.GO);
        assertTrue(TravelPlan.GO - TravelPlan.DROP >= TravelPlan.GLIDE, "the drop has landed round his feet before he goes");
        assertTrue(TravelPlan.GO <= 20, "a trip with a loaded landing waits under a second");
        assertTrue(TravelPlan.endTick(TravelPlan.GO) <= 30, "both rings are gone within a second and a half");
    }

    @Test
    void aLoadedLandingGoesOnTimeAndItsRingHasDroppedBeforeHeAppears() {
        assertEquals(TravelPlan.ARRIVAL_SHOW, TravelPlan.arrivalStart(0));
        assertEquals(TravelPlan.GO, TravelPlan.goTick(0));
        assertEquals(TravelPlan.GO, TravelPlan.goTick(TravelPlan.ARRIVAL_SHOW), "ready by the time the ring shows: on time");
        int drop = TravelPlan.arrivalStart(0) + TravelPlan.ARRIVAL_DROP_AFTER;
        assertTrue(drop < TravelPlan.goTick(0), "the arrival ring drops before he appears in it");
    }

    @Test
    void aSlowLandingHoldsHimInTheRingThenGoesWhenReady() {
        assertEquals(-1, TravelPlan.goTick(-1), "not ready: not decided");
        assertEquals(40, TravelPlan.arrivalStart(40));
        assertEquals(40 + TravelPlan.ARRIVAL_LEAD, TravelPlan.goTick(40), "the arrival ring still gets its whole drop");
        assertFalse(TravelPlan.forceLoad(TravelPlan.MAX_HOLD - 1, -1));
        assertTrue(TravelPlan.forceLoad(TravelPlan.MAX_HOLD, -1), "the hold has an end");
        assertFalse(TravelPlan.forceLoad(TravelPlan.MAX_HOLD + 10, 3), "once ready, nothing is forced");
        assertTrue(TravelPlan.goTick(TravelPlan.MAX_HOLD) <= 6 * 20, "the longest trip is about five seconds");
    }

    @Test
    void theRingFliesOnlyWhenThePillarIsNotOverHim() {
        assertFalse(TravelPlan.needsFlight(0.5, 0.5));
        assertTrue(TravelPlan.needsFlight(3, 0));
    }

    @Test
    void theHoopIsEvenAndRound() {
        double[][] h = TravelPlan.hoop(TravelPlan.RING_SEGMENTS, TravelPlan.RING_RADIUS);
        assertEquals(TravelPlan.RING_SEGMENTS, h.length);
        for (double[] p : h) {
            assertEquals(TravelPlan.RING_RADIUS, Math.hypot(p[0], p[1]), 1e-9);
        }
        assertEquals(0, TravelPlan.columnHeight(0, 14, 7), 1e-9);
        assertEquals(7, TravelPlan.columnHeight(13, 14, 7), 1e-9);
    }

    private static TravelPlan.Spot open() {
        return new TravelPlan.Spot(true, true, false, false, false, true);
    }

    @Test
    void anOrdinarySpotIsSafe() {
        assertEquals(TravelPlan.Landing.SAFE, TravelPlan.judge(open(), 0));
        assertEquals(TravelPlan.Landing.SAFE, TravelPlan.judge(open(), 3), "a short hop down is fine");
    }

    @Test
    void aLongDropWithGroundBelowSlowsHisFall() {
        assertEquals(TravelPlan.Landing.SAFE_SLOW_FALL, TravelPlan.judge(open(), 4));
    }

    @Test
    void wallsLavaDeepWaterHurtingFloorsAndTheVoidAreNot() {
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(false, true, false, false, false, true), 0), "in a wall");
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(true, false, false, false, false, true), 0), "head in a wall");
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(true, true, true, false, false, true), 0), "in lava");
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(true, true, false, true, false, true), 0), "head under water");
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(true, true, false, false, true, true), 0), "on magma");
        assertEquals(TravelPlan.Landing.UNSAFE, TravelPlan.judge(new TravelPlan.Spot(true, true, false, false, false, false), 0), "over the void");
        assertEquals(TravelPlan.Landing.SAFE_SLOW_FALL,
                TravelPlan.judge(new TravelPlan.Spot(true, true, false, false, true, true), 10),
                "a hurting floor far below is a slow fall onto it, judged when he lands, not now");
    }

    @Test
    void theSearchIsNearestFirstAndNeverTheSpotItself() {
        List<int[]> order = TravelPlan.searchOrder(TravelPlan.SEARCH_RADIUS);
        int last = 0;
        Set<String> seen = new HashSet<>();
        for (int[] o : order) {
            int d = Math.max(Math.max(Math.abs(o[0]), Math.abs(o[2])), Math.abs(o[1]));
            assertTrue(d >= 1, "never the spot itself");
            assertTrue(d >= last, "nearest first");
            last = d;
            assertTrue(seen.add(o[0] + "," + o[1] + "," + o[2]), "each spot once");
        }
        assertEquals(9 * 9 * 9 - 1, order.size(), "every spot within the radius");
        int[] first = order.get(0);
        assertEquals(0, first[1], "sideways before up or down");
    }

    @Test
    void theWiderLookStartsWhereTheFirstEndsAndPrefersALittleHigher() {
        List<int[]> wide = TravelPlan.wideSearchOrder();
        for (int[] o : wide) {
            int d = Math.max(Math.max(Math.abs(o[0]), Math.abs(o[2])), Math.abs(o[1]));
            assertTrue(d > TravelPlan.SEARCH_RADIUS, "never a spot the first search tried");
            assertTrue(Math.abs(o[0]) <= TravelPlan.WIDE_RADIUS && Math.abs(o[1]) <= TravelPlan.WIDE_HEIGHT);
        }
        int[] first = wide.get(0);
        assertEquals(0, first[0]);
        assertEquals(0, first[2]);
        assertEquals(TravelPlan.SEARCH_RADIUS + 1, first[1], "straight up, one past the first search, comes first");
        int all = (2 * TravelPlan.WIDE_RADIUS + 1) * (2 * TravelPlan.WIDE_RADIUS + 1) * (2 * TravelPlan.WIDE_HEIGHT + 1);
        assertEquals(all - 9 * 9 * 9, wide.size());
    }
    /**
     * The arrival ring's drop, replayed on a client: moved on its cadence and eased by {@link FxGlide#easeFor} it falls on
     * every client tick from its first move until it lies at his feet, even with every other move a tick late; the old
     * single move eased over the spawn's glide (a duration changed in the same tick reaches the client after the move)
     * crossed the whole drop in a few ticks and then stood still.
     */
    @Test
    void theArrivalRingFallsOnEveryTickOfItsDrop() {
        assertEquals(FxGlide.easeFor(TravelPlan.ARRIVAL_EVERY), TravelPlan.ARRIVAL_GLIDE);
        assertTrue(TravelPlan.ARRIVAL_GLIDE > TravelPlan.ARRIVAL_EVERY, "#435: the ease outlasts the gap");
        assertEquals(TravelPlan.ARRIVAL_HEIGHT, TravelPlan.arrivalRingHeight(0), 1e-9);
        assertEquals(TravelPlan.ARRIVAL_HEIGHT, TravelPlan.arrivalRingHeight(TravelPlan.ARRIVAL_DROP_AFTER - 1), 1e-9);
        assertEquals(TravelPlan.DROPPED_HEIGHT, TravelPlan.arrivalRingHeight(TravelPlan.ARRIVAL_LEAD), 1e-9,
                "it lies at his feet by the time he appears");
        java.util.List<Integer> at = new java.util.ArrayList<>(List.of(0));   // spawned high over the landing
        java.util.List<Double> to = new java.util.ArrayList<>(List.of(TravelPlan.ARRIVAL_HEIGHT));
        for (int since = 0; since <= TravelPlan.ARRIVAL_LEAD; since++) {
            if (TravelPlan.arrivalDropMove(since)) {
                at.add(since + (at.size() % 2 == 0 ? 1 : 0));    // every other move reaches the client a tick late
                to.add(TravelPlan.arrivalRingHeight(since));
            }
        }
        assertTrue(at.size() >= 4, "the drop is moved on a cadence, not in one move: " + at);
        int first = at.get(1);
        int ticks = TravelPlan.ARRIVAL_LEAD + 2 * TravelPlan.ARRIVAL_GLIDE;
        double[] shown = FxGlide.simulate(ticks, at.stream().mapToInt(Integer::intValue).toArray(),
                to.stream().mapToDouble(Double::doubleValue).toArray(), TravelPlan.ARRIVAL_GLIDE);
        double last = TravelPlan.ARRIVAL_HEIGHT;
        int settled = -1;
        for (int t = first; t < ticks; t++) {
            if (Math.abs(shown[t] - TravelPlan.DROPPED_HEIGHT) < 1e-6) {
                settled = t;
                break;
            }
            assertTrue(shown[t] < last - 1e-6, "tick " + t + ": the ring stood still at " + shown[t] + " mid-drop");
            last = shown[t];
        }
        assertTrue(settled > first, "the ring never came down: " + java.util.Arrays.toString(shown));
    }
}
