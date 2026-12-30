package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.runtime.AnimationState;

import org.junit.jupiter.api.Test;

/**
 * A rig is posed every {@link VanillaRigAnimator#INTERVAL} ticks and the client glides between the poses, so what a
 * player sees of a stride is the glide, not the stride. This draws that glide for every speed and every start.
 */
class RigStrideClockTest {

    /** The least a leg is seen to swing in any half second at limb speed {@code v}, over every start of the clock. */
    private static float leastSeen(float v, boolean clocked) {
        float least = Float.MAX_VALUE;
        int gap = VanillaRigAnimator.INTERVAL;
        float ease = RigAnimator.ease(gap);
        for (int start = 0; start < 24; start++) {
            float limb = start / (24f * AnimationState.WALK_CYCLE_SCALE);
            float clock = limb;
            float from = 0, to = 0, drawn = 0;
            int since = 0;
            float[] seen = new float[200];
            for (int t = 0; t < seen.length; t++) {
                float was = limb;
                limb += v;
                clock = clocked ? RigLocomotion.limbClock(clock, was, limb) : limb;
                if (t % gap == 0) {
                    RigLocomotion.Stride s = RigLocomotion.Stride.of(v, clock);
                    from = drawn;
                    to = (float) (RigLocomotion.STRIDE_DEGREES * s.amount() * Math.cos(2 * Math.PI * s.phase()));
                    since = 0;
                }
                since++;
                drawn = from + (to - from) * Math.min(1f, since / ease);
                seen[t] = drawn;
            }
            for (int t = 10; t + 10 < seen.length; t++) {
                float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
                for (int k = t; k < t + 10; k++) {
                    lo = Math.min(lo, seen[k]);
                    hi = Math.max(hi, seen[k]);
                }
                least = Math.min(least, hi - lo);
            }
        }
        return least;
    }

    @Test
    void aRunIsSeenAsStepsInEveryHalfSecond() {
        for (float v = 0.6f; v <= 1f; v += 0.05f) {
            assertTrue(leastSeen(v, true) > RigLocomotion.STRIDE_DEGREES,
                    "at limb speed " + v + " a leg is seen to swing only " + leastSeen(v, true) + " degrees");
        }
        // the control: the carrier's own clock at a full run, which is what drew a creature sliding on still legs
        assertTrue(leastSeen(1f, false) < 12f, "without the clock: " + leastSeen(1f, false));
    }

    @Test
    void aWalkKeepsTheCarriersClockAndSize() {
        float limb = 3f;
        float clock = 3f;
        for (int i = 0; i < 100; i++) {
            clock = RigLocomotion.limbClock(clock, limb, limb + 0.5f);
            limb += 0.5f;
        }
        assertEquals(limb, clock, 1e-3f);
        assertEquals(1f, RigLocomotion.Stride.of(0.65f, 1f).run(), 1e-6f);
        assertEquals(RigLocomotion.RUN_STEP, RigLocomotion.Stride.of(1f, 1f).run(), 1e-6f);
    }
}
