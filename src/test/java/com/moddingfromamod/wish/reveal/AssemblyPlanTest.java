package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** The timing and paths of a creature built from its own parts ({@link AssemblyPlan}), and that no mob has a recipe. */
class AssemblyPlanTest {

    @Test
    void aFewPartsLockOnThePrototypesBeats() {
        // the prototype: five parts, the last at orbit tick 55, six ticks apart, the finish six after the orbit
        for (int r = 0; r < 5; r++) {
            assertEquals(AssemblyPlan.ORBIT - (5 - r) * AssemblyPlan.BEAT + 1, AssemblyPlan.lockTick(r, 5));
        }
        assertEquals(AssemblyPlan.ORBIT + AssemblyPlan.DONE_AFTER, AssemblyPlan.done(5));
    }

    @Test
    void everyPartLocksOnItsOwnTickBottomFirstHoweverMany() {
        for (int n : new int[]{1, 3, 5, 8, 9, 24, 48, 63, 200}) {
            int last = -1;
            for (int r = 0; r < n; r++) {
                int t = AssemblyPlan.lockTick(r, n);
                assertTrue(t > last, "part " + r + " of " + n + " locks after the one below it, on its own tick");
                assertTrue(t >= AssemblyPlan.FIRST_LOCK_FROM, "a giant's part has room to fall (" + n + " parts)");
                assertTrue(t <= AssemblyPlan.orbitTicks(n), "it locks inside the orbit");
                last = t;
            }
            assertTrue(AssemblyPlan.done(n) > last);
            if (n * AssemblyPlan.BEAT <= AssemblyPlan.LOCK_WINDOW + AssemblyPlan.BEAT) {
                assertEquals(AssemblyPlan.ORBIT, AssemblyPlan.orbitTicks(n), "a few parts orbit as the prototype");
            }
        }
        assertTrue(AssemblyPlan.orbitTicks(63) < 2 * AssemblyPlan.ORBIT, "a big sculpt is still a moment");
        assertTrue(AssemblyPlan.pitch(62, 63) <= 2.0f && AssemblyPlan.pitch(1, 63) > AssemblyPlan.pitch(0, 63));
    }

    @Test
    void theOrbitTightensAndAPartTurnsAboutItsOwnCentre() {
        double r = AssemblyPlan.radius(1);
        assertEquals(3.2, r, 1e-9, "a creature smaller than the prototype's orbits as it did");
        assertTrue(AssemblyPlan.radius(10) > 6, "a wide creature's orbit is wider than it");
        double[] early = AssemblyPlan.orbit(1, 0, 5, AssemblyPlan.ORBIT, r, 1);
        double[] late = AssemblyPlan.orbit(55, 0, 5, AssemblyPlan.ORBIT, r, 1);
        assertTrue(Math.hypot(late[0], late[2]) < Math.hypot(early[0], early[2]), "the ring closes in");
        double[] end = AssemblyPlan.orbit(200, 0, 5, 200, r, 1);
        assertTrue(Math.hypot(end[0], end[2]) > 0.5, "a long orbit never closes through the middle");
        // a part's offset turns with its display: a quarter turn moves +x onto z
        double[] o = AssemblyPlan.offsetAt(1, 0, 0);
        assertEquals(1, o[0], 1e-9);
        assertEquals(0, o[1], 1e-9);
        double[] q = AssemblyPlan.offsetAt(1, 0, 90);
        assertEquals(0, q[0], 1e-9);
        assertEquals(1, Math.abs(q[1]), 1e-9);
        assertTrue(AssemblyPlan.height(2, true) > 4, "a giant circles over its own head");
    }

    @Test
    void aCreatureThreeBlocksBigIsAGiant() {
        assertFalse(AssemblyPlan.giant(0.5), "a small creature orbits");
        assertFalse(AssemblyPlan.giant(AssemblyPlan.GIANT_FROM - 0.01));
        assertTrue(AssemblyPlan.giant(AssemblyPlan.GIANT_FROM), "three blocks is a giant");
        assertTrue(AssemblyPlan.giant(12), "its parts fall in from above");
    }

    /** The creature handoff has no hand-written shape for any mob: every creature is built from what it is. */
    @Test
    void noMobHasAHandWrittenRecipe() throws IOException {
        List<Path> sources;
        try (Stream<Path> s = com.moddingfromamod.testing.SourceRoots.walk(
                Path.of("src/main/java/com/moddingfromamod/wish/reveal"))) {
            sources = s.filter(p -> p.toString().endsWith(".java") && !p.toString().endsWith("GameTest.java")).toList();
        }
        assertTrue(sources.stream().anyMatch(p -> p.endsWith("Handoffs.java")), "the creature handoff's source is seen");
        for (Path p : sources) {
            String src = Files.readString(p);
            assertFalse(src.contains("recipe("), p + " has a recipe");
            for (String mob : new String[]{"\"minecraft:snow_golem\"", "\"minecraft:iron_golem\"", "carved_pumpkin",
                    "snow_block\"", "iron_block\""}) {
                assertFalse(src.contains(mob), p + " names " + mob + ": a special case for one mob");
            }
        }
    }
}
