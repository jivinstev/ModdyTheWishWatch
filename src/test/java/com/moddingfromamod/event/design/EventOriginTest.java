package com.moddingfromamod.event.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import com.moddingfromamod.event.EventOrigin;
import com.moddingfromamod.event.EventOrigin.Family;
import com.moddingfromamod.event.EventScale;
import com.moddingfromamod.event.shape.Vortex;
import com.moddingfromamod.event.shape.VortexPath;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * Where an event begins, and which build-up plays there: chosen by its motion (every motion decides), a vortex at its
 * own foot when it starts (a swath off to one side, cutting through the aimed spot), a wave on the ground with its own
 * width and height.
 */
class EventOriginTest {

    private static final float YAW = 180f;

    private static EventDesign design(String json) {
        EventDesign.Parsed p = EventDesign.parse(json);
        assertTrue(p.ok(), p.errors().toString());
        return p.design();
    }

    @Test
    void everyMotionPicksItsFamily() {
        Map<EventDesign.Motion, Family> want = Map.ofEntries(
                Map.entry(EventDesign.Motion.FROM_THE_SKY, Family.SKY),
                Map.entry(EventDesign.Motion.FALLING_BODY, Family.SKY),
                Map.entry(EventDesign.Motion.IMPACT_STAMP, Family.GROUND),
                Map.entry(EventDesign.Motion.SPREADING_CRACKS, Family.GROUND),
                Map.entry(EventDesign.Motion.LAYER, Family.GROUND),
                Map.entry(EventDesign.Motion.TRANSFORM, Family.GROUND),
                Map.entry(EventDesign.Motion.CROWD, Family.GROUND),
                Map.entry(EventDesign.Motion.VORTEX, Family.VORTEX),
                Map.entry(EventDesign.Motion.MOVING_FRONT, Family.SEA),
                Map.entry(EventDesign.Motion.SLIDE, Family.EVERYWHERE),
                Map.entry(EventDesign.Motion.COUNTDOWN, Family.EVERYWHERE),
                Map.entry(EventDesign.Motion.NONE, Family.EVERYWHERE));
        for (EventDesign.Motion m : EventDesign.Motion.values()) {
            assertEquals(want.get(m), EventBuild.family(m), m + " has no family decided in this test: add it");
        }
    }

    @Test
    void aLineTornadoBeginsAtItsLineStartAndCutsThroughTheAimedSpot() {
        for (EventScale s : EventScale.values()) {
            EventDesign d = design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"" + s.name().toLowerCase()
                    + "\",\"path\":\"line\"}");
            BlockPos aimed = new BlockPos(10, 64, -30);
            EventOrigin o = EventBuild.origin(d, aimed, YAW, null);
            assertNotNull(o);
            assertEquals(Family.VORTEX, o.family());
            int life = Vortex.life(d.scale(), d.seconds());
            VortexPath p = EventBuild.vortexPaths(d, aimed, YAW, null).get(0);
            VortexPath.At start = p.lineStart(life);
            assertEquals(start.x(), o.x(), 1e-9, s + ": its build-up plays where its foot starts");
            assertEquals(start.z(), o.z(), 1e-9, s + ": its build-up plays where its foot starts");
            double off = Math.hypot(o.x() - (aimed.getX() + 0.5), o.z() - (aimed.getZ() + 0.5));
            assertTrue(off > 1, s + ": a swath starts off the aimed spot, not on it (" + off + ")");
            // and the line it walks still passes through the aimed spot
            double nearest = Double.MAX_VALUE;
            for (int t = 0; t <= life; t++) {
                VortexPath.At at = p.at(t, life);
                nearest = Math.min(nearest, Math.hypot(at.x() - (aimed.getX() + 0.5), at.z() - (aimed.getZ() + 0.5)));
            }
            assertTrue(nearest <= p.speed() + 1e-6, s + ": the swath passes through the aimed spot (" + nearest + ")");
        }
    }

    @Test
    void aStayingOrWanderingTornadoBeginsOnTheAimedSpotAndACircleOnItsRing() {
        BlockPos aimed = new BlockPos(0, 64, -20);
        for (String path : new String[] {"stay", "wander", "follow"}) {
            EventOrigin o = EventBuild.origin(design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"medium\",\"path\":\""
                    + path + "\"}"), aimed, YAW, null);
            assertEquals(0.5, o.x(), 1e-9, path);
            assertEquals(-19.5, o.z(), 1e-9, path);
        }
        EventDesign c = design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"medium\",\"path\":\"circle\"}");
        EventOrigin o = EventBuild.origin(c, aimed, YAW, null);
        VortexPath.At first = EventBuild.vortexPaths(c, aimed, YAW, null).get(0).at(0, Vortex.life(c.scale(), c.seconds()));
        assertEquals(first.x(), o.x(), 1e-9);
        assertEquals(first.z(), o.z(), 1e-9);
    }

    @Test
    void aWavesBuildUpStandsOnTheGroundAsWideAndTallAsItsWave() {
        EventDesign d = design("{\"name\":\"w\",\"motion\":\"moving_front\",\"size\":\"big\",\"material\":\"minecraft:water\"}");
        BlockPos aimed = new BlockPos(0, 64, -20);
        EventOrigin o = EventBuild.origin(d, aimed, YAW, null);
        var w = DesignSizes.wave(d.scale(), d.breaks());
        assertEquals(Family.SEA, o.family());
        assertEquals(65, o.y(), 1e-9, "on the ground under its crest, not at the crest's height");
        assertNotNull(o.front());
        assertEquals(w.width, o.front().width(), 1e-9);
        assertEquals(w.height, o.front().height(), 1e-9);
        // it rolls the way it was staged heading (yaw 180: north, -z)
        assertEquals(0, o.front().hx(), 1e-9);
        assertEquals(-1, o.front().hz(), 1e-9);
    }

    @Test
    void aCountdownIsABuildUpItselfAndNothingHoldsIt() {
        EventDesign d = design("{\"name\":\"c\",\"motion\":\"countdown\",\"size\":\"little\",\"at_zero\":\"meteor\"}");
        assertNull(EventBuild.origin(d, new BlockPos(0, 64, 0), YAW, null));
    }

    @Test
    void anEventWithNoOnePlaceBeginsAtTheSpotWhenNobodyIsWatching() {
        EventDesign d = design("{\"name\":\"n\",\"motion\":\"none\",\"size\":\"little\"}");
        EventOrigin o = EventBuild.origin(d, new BlockPos(3, 64, 4), YAW, null);
        assertEquals(Family.EVERYWHERE, o.family());
        assertEquals(3.5, o.x(), 1e-9);
        assertEquals(65, o.y(), 1e-9);
        assertEquals(1, o.radius(), 1e-9, "small rings at the feet, whatever its size");
    }
}
