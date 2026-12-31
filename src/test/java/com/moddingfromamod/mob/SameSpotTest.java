package com.moddingfromamod.mob;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

class SameSpotTest {

    @Test
    void everyOneOfAHundredOnOnePointEndsWhereTheGamePushesItFromTheOthers() {
        SameSpot call = new SameSpot();
        List<double[]> moved = new ArrayList<>();
        for (int i = 0; i < 100; i++) {
            moved.add(call.next(8.5, 64, -3.5));
        }
        assertArrayEquals(new double[] {0, 0}, moved.get(0), "the first stays where he aimed");
        for (int i = 0; i < moved.size(); i++) {
            double[] a = moved.get(i);
            assertTrue(Math.hypot(a[0], a[1]) <= SameSpot.MOST + 1e-9, "number " + i + " left its block");
            for (int j = 0; j < i; j++) {
                double[] b = moved.get(j);
                // the game's push looks at the larger of the two gaps
                assertTrue(Math.max(Math.abs(a[0] - b[0]), Math.abs(a[1] - b[1])) >= SameSpot.NO_PUSH,
                        "numbers " + j + " and " + i + " are still on one point");
            }
        }
    }

    @Test
    void oneThatStandsAloneIsNotMoved() {
        SameSpot call = new SameSpot();
        for (double[] p : List.of(new double[] {0, 64, 0}, new double[] {0.5, 64, 0}, new double[] {0, 65, 0})) {
            assertArrayEquals(new double[] {0, 0}, call.next(p[0], p[1], p[2]));
        }
    }

    @Test
    void onlyASummonIsWatched() {
        assertTrue(SameSpot.isSummon("summon minecraft:cow ~ ~ ~"));
        assertTrue(SameSpot.isSummon("/summon cow"));
        assertTrue(SameSpot.isSummon("execute at @s run summon cow ~ ~ ~"));
        assertFalse(SameSpot.isSummon("wishmob spawn spikor 3"));
        assertFalse(SameSpot.isSummon("say I summon a cow"));
        assertFalse(SameSpot.isSummon("execute as @s run say summon"));
    }
}
