package com.moddingfromamod.test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** RealTime paces a tick ONCE however many tests wait in it (the Bedrock batch's fifty slept 250 ms a tick). */
class RealTimePacerTest {

    @Test
    void fiftyWaitingTestsInOneTickSleepOnce() {
        RealTime.Pacer pacer = new RealTime.Pacer();
        int sleeps = 0;
        for (long tick = 100; tick < 110; tick++) {
            for (int test = 0; test < 50; test++) {
                sleeps += pacer.shouldSleep(tick) ? 1 : 0;
            }
        }
        assertEquals(10, sleeps, "one sleep per tick, not one per waiting test");
    }

    @Test
    void aLoneWaitingTestStillSleepsEveryTickAndNoServerAlwaysSleeps() {
        RealTime.Pacer pacer = new RealTime.Pacer();
        assertTrue(pacer.shouldSleep(1));
        assertTrue(pacer.shouldSleep(2));
        assertFalse(pacer.shouldSleep(2));
        assertTrue(pacer.shouldSleep(-1));
        assertTrue(pacer.shouldSleep(-1));
    }
}
