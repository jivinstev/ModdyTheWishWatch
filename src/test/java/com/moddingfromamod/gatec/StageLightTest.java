package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A film shoots only once the client has the light the server gave its floor (#171): CI runners kept the client at 0
 * while the server held 15, and three films filmed or measured that dark floor.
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
    @DisplayName("client and server agreeing in two readings the still ticks apart is LIT")
    void agreedTwice() {
        var s = new StageLight();
        assertEquals(StageLight.Step.WAIT, s.offer(100, all(9, 15), all(9, 15), floor(9, true)));
        assertEquals(StageLight.Step.WAIT, s.offer(100 + StageLight.STILL_TICKS - 1, all(9, 15), all(9, 15),
                floor(9, true)));
        assertEquals(StageLight.Step.LIT, s.offer(100 + StageLight.STILL_TICKS, all(9, 15), all(9, 15),
                floor(9, true)));
    }

    @Test
    @DisplayName("agreement is the rule, not a brightness: a dim point lit the same on both sides counts")
    void agreementNotThreshold() {
        var s = new StageLight();
        int[] dim = all(9, 15);
        dim[3] = 6;   // under an overhang, the camera's pit wall: the same on both sides
        s.offer(0, dim, dim.clone(), floor(9, true));
        assertEquals(StageLight.Step.LIT, s.offer(StageLight.STILL_TICKS, dim, dim.clone(), floor(9, true)));
    }

    @Test
    @DisplayName("the CI case: client 0, server 15 asks for the light again, and is LIT once the client has it")
    void resendThenLit() {
        var s = new StageLight();
        int t = 0;
        int resends = 0;
        for (; t < 3 * StageLight.RESEND_AFTER; t++) {
            StageLight.Step step = s.offer(t, all(9, 0), all(9, 15), floor(9, true));
            if (step == StageLight.Step.RESEND) {
                resends++;
            }
            assertTrue(step == StageLight.Step.WAIT || step == StageLight.Step.RESEND, "tick " + t + ": " + step);
        }
        assertTrue(resends >= 2 && resends <= 3, "re-sent every " + StageLight.RESEND_AFTER + " ticks: " + resends);
        assertTrue(s.last().contains("9 lit differently on the client (worst: client 0, server 15)"), s.last());
        assertEquals(StageLight.Step.WAIT, s.offer(t, all(9, 15), all(9, 15), floor(9, true)));
        assertEquals(StageLight.Step.LIT, s.offer(t + StageLight.STILL_TICKS, all(9, 15), all(9, 15), floor(9, true)));
    }

    @Test
    @DisplayName("a floor the client does not have yet is not agreed, and points off the floor are not judged")
    void floorMustBeThere() {
        var s = new StageLight();
        for (int t = 0; t <= 3 * StageLight.STILL_TICKS; t++) {
            assertEquals(StageLight.Step.WAIT, s.offer(t, all(9, 15), all(9, 15), floor(9, false)), "tick " + t);
        }
        var pit = new StageLight();
        boolean[] most = floor(9, true);
        most[0] = false;
        int[] client = all(9, 15);
        client[0] = 0;
        pit.offer(0, client, all(9, 15), most);
        assertEquals(StageLight.Step.LIT, pit.offer(StageLight.STILL_TICKS, client, all(9, 15), most));
    }

    @Test
    @DisplayName("light that never arrives gives up once, with the reading that kept it waiting")
    void givesUp() {
        var s = new StageLight();
        StageLight.Step last = null;
        int t = 0;
        for (; t <= StageLight.MAX_TICKS; t++) {
            last = s.offer(t, all(9, 0), all(9, 15), floor(9, true));
            if (last == StageLight.Step.GIVE_UP) {
                break;
            }
        }
        assertEquals(StageLight.Step.GIVE_UP, last);
        assertEquals(StageLight.Step.WAIT, s.offer(t + 1, all(9, 15), all(9, 15), floor(9, true)), "said once");
        assertTrue(s.last().contains("light sent again"), s.last());
    }
}
