package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.testing.FlownTurn;
import org.junit.jupiter.api.Test;

/** {@link FlownTurn} on the product's own course and turn: a calm flight passes, a body that turns going nowhere does not. */
class FlownTurnTest {

    /** Up and down a line of 5 blocks at a bat's pace: its yaw is exactly its way, with no flutter in it. */
    @Test
    void aCalmFlightThereAndBackIsNotAFault() {
        RigCourse course = new RigCourse();
        RigTurn turn = new RigTurn();
        FlownTurn meter = new FlownTurn();
        double raw = 0;
        float was = Float.NaN;
        for (int t = 0; t < 300; t++) {
            int leg = t / 40;
            double along = (t % 40) * 0.125;
            double x = leg % 2 == 0 ? along : 5 - along;
            float yaw = leg % 2 == 0 ? -90f : 90f;
            meter.tick(x, 0, course.drawn(turn, course.at(x, 0, yaw)));
            raw += Float.isNaN(was) ? 0 : Math.abs(RigHeadYaw.wrap(yaw - was));
            was = yaw;
        }
        assertTrue(meter.drawn() > 700, "it turned at each end: " + meter.drawn());
        assertTrue(meter.drawn() > raw / 3, "the old yardstick called this a fault: " + meter.drawn() + " of " + raw);
        assertFalse(meter.turnedWithoutFlying(), meter.drawn() + " turned, " + meter.most() + " allowed");
    }

    /** Hovering on one spot, its body creeping round 4 degrees a tick: inside the pace, and inside a third of a flutter. */
    @Test
    void aBodyThatTurnsWhileItGoesNowhereIsAFault() {
        FlownTurn meter = new FlownTurn();
        for (int t = 0; t < 300; t++) {
            meter.tick(0.2 * Math.sin(t), 0.2 * Math.cos(t), RigHeadYaw.wrap(t * 4f));
        }
        assertTrue(meter.drawn() < 8000 / 3.0, "a usual flutter is 8,000 degrees, so the old yardstick let it pass");
        assertTrue(meter.turnedWithoutFlying(), meter.drawn() + " turned, " + meter.most() + " allowed");
    }
}
