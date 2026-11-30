package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A film shoots only once its floor is lit on the client (#171): a 26.3 runner filmed the floor black before its light
 * arrived, and a state film read no shadow for any subject for the same reason.
 */
class StageLightTest {

    private static int[] all(int n, int v) {
        int[] a = new int[n];
        Arrays.fill(a, v);
        return a;
    }

    private static boolean[] floor(int n, boolean v) {
        boolean[] a = new boolean[n];
        Arrays.fill(a, v);
        return a;
    }

    @Test
    @DisplayName("a lit floor is LIT once two readings the still ticks apart agree")
    void litTwice() {
        var s = new StageLight();
        assertEquals(StageLight.Step.WAIT, s.offer(100, all(9, 15), floor(9, true)));
        assertEquals(StageLight.Step.WAIT, s.offer(100 + StageLight.STILL_TICKS - 1, all(9, 15), floor(9, true)));
        assertEquals(StageLight.Step.LIT, s.offer(100 + StageLight.STILL_TICKS, all(9, 15), floor(9, true)));
    }

    @Test
    @DisplayName("one dark point keeps the stage waiting, and the wait restarts from the next lit reading")
    void darkPointWaits() {
        var s = new StageLight();
        int[] one = all(9, 15);
        one[4] = 0;
        assertEquals(StageLight.Step.WAIT, s.offer(100, all(9, 15), floor(9, true)));
        assertEquals(StageLight.Step.WAIT, s.offer(105, one, floor(9, true)));
        assertTrue(s.last().contains("1 of them dark, the darkest at raw brightness 0"), s.last());
        assertEquals(StageLight.Step.WAIT, s.offer(112, all(9, 15), floor(9, true)), "lit again: the wait restarts");
        assertEquals(StageLight.Step.LIT, s.offer(112 + StageLight.STILL_TICKS, all(9, 15), floor(9, true)));
    }

    @Test
    @DisplayName("a floor the client does not have yet is not a lit floor, and points off the floor are not judged")
    void floorMustBeThere() {
        var s = new StageLight();
        for (int t = 0; t <= 3 * StageLight.STILL_TICKS; t++) {
            assertEquals(StageLight.Step.WAIT, s.offer(t, all(9, 15), floor(9, false)), "tick " + t);
        }
        var pit = new StageLight();
        boolean[] most = floor(9, true);
        most[0] = false;   // the camera's pit
        int[] dark = all(9, 15);
        dark[0] = 0;       // dark down in the pit: not the floor's light
        pit.offer(0, dark, most);
        assertEquals(StageLight.Step.LIT, pit.offer(StageLight.STILL_TICKS, dark, most));
    }

    @Test
    @DisplayName("a stage never lit gives up once, with the reading that kept it waiting")
    void givesUp() {
        var s = new StageLight();
        StageLight.Step last = null;
        int t = 0;
        for (; t <= StageLight.MAX_TICKS; t++) {
            last = s.offer(t, all(9, 0), floor(9, true));
            if (last != StageLight.Step.WAIT) {
                break;
            }
        }
        assertEquals(StageLight.Step.GIVE_UP, last);
        assertEquals(StageLight.Step.WAIT, s.offer(t + 1, all(9, 15), floor(9, true)), "GIVE_UP is said once");
        assertTrue(s.last().contains("9 of them dark"), s.last());
    }
}
