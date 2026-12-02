package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A rig film judges the quantity it measures once two readings agree, not after a fixed wait (#171), and a control that
 * reads zero makes a frame unmeasurable rather than a verdict on the rig.
 */
class ReadingSettleTest {

    @Test
    @DisplayName("a reading still on its way is read again until two agree")
    void settlesWhenTwoAgree() {
        var s = ReadingSettle.measure(6, 20, 0.05);
        assertFalse(s.offer(40));
        assertFalse(s.offer(300));
        assertFalse(s.offer(390));
        assertTrue(s.offer(400), "390 and 400 agree within 20 px");
        assertTrue(s.settled());
        assertEquals(400, s.last());
        assertEquals("40, 300, 390, 400 (settled)", s.describe());
    }

    @Test
    @DisplayName("the relative tolerance widens the absolute one for a large reading")
    void relativeTolerance() {
        var s = ReadingSettle.measure(6, 20, 0.05);
        s.offer(2000);
        assertTrue(s.offer(2080), "80 px is within 5% of 2080");
    }

    @Test
    @DisplayName("a measurement's zero is a value: two zeros settle (the rig casting no shadow is a finding)")
    void zeroIsAValue() {
        var s = ReadingSettle.measure(6, 20, 0.05);
        s.offer(0);
        assertTrue(s.offer(0));
        assertTrue(s.settled());
        assertFalse(s.unmeasurable());
    }

    @Test
    @DisplayName("a control that reads zero is read again, and still zero at the end is unmeasurable, not settled")
    void controlZeroIsUnmeasurable() {
        var s = ReadingSettle.control(4, 20, 0.05);
        assertFalse(s.offer(0));
        assertFalse(s.offer(0));
        assertFalse(s.offer(0));
        assertTrue(s.offer(0), "out of readings");
        assertFalse(s.settled());
        assertTrue(s.unmeasurable());
        assertTrue(s.describe().endsWith("(a control that never read above zero)"), s.describe());
    }

    @Test
    @DisplayName("a control that comes up after a zero settles on the readings that agree")
    void controlComesUp() {
        var s = ReadingSettle.control(6, 20, 0.05);
        s.offer(0);
        assertFalse(s.offer(310));
        assertTrue(s.offer(318));
        assertFalse(s.unmeasurable());
    }

    @Test
    @DisplayName("readings that never agree stop at the limit, judged on the last and said so")
    void neverSettles() {
        var s = ReadingSettle.measure(3, 1, 0);
        s.offer(1);
        s.offer(10);
        assertTrue(s.offer(100));
        assertFalse(s.settled());
        assertEquals(100, s.last());
        assertTrue(s.describe().endsWith("(did not settle in 3 readings)"), s.describe());
    }
}
