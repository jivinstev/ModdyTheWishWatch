package com.moddingfromamod.event.design;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.event.EventOrigin;
import com.moddingfromamod.event.EventScale;
import com.moddingfromamod.event.shape.FrontShape;
import com.moddingfromamod.event.shape.SkyDrop;
import com.moddingfromamod.event.shape.Vortex;
import com.moddingfromamod.event.shape.VortexPath;
import net.minecraft.core.BlockPos;
import org.junit.jupiter.api.Test;

/**
 * The envelope each motion reports for its build-up, from its own sizes: where it begins and the room it takes. A
 * tornado as tall as its funnel and flaring, starting at its own foot (a swath off to one side, cutting through the
 * aimed spot); a wave a wide thin wall facing the way it rolls; ground events flat; a meteor in the sky; a whirlpool a dip.
 */
class EventOriginTest {

    private static final float YAW = 180f;
    private static final BlockPos AIMED = new BlockPos(10, 64, -30);

    private static EventDesign design(String json) {
        EventDesign.Parsed p = EventDesign.parse(json);
        assertTrue(p.ok(), p.errors().toString());
        return p.design();
    }

    @Test
    void aTornadoIsAsTallAsItsFunnelAndFlaresToItsTop() {
        for (EventScale s : EventScale.values()) {
            EventOrigin o = EventBuild.origin(design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\""
                    + s.name().toLowerCase() + "\"}"), AIMED, YAW, null);
            Vortex.Size z = Vortex.size(s);
            assertEquals(z.height(), o.height(), 1e-9, s + ": its funnel's real height");
            assertEquals(2 * z.foot(), o.width(), 1e-9, s + ": its foot's width");
            assertTrue(o.topScale() > 1, s + ": wider at the top");
            assertEquals(z.top() / z.foot(), o.topScale(), 1e-9);
            assertEquals(65, o.y(), 1e-9, s + ": standing on the ground");
        }
    }

    @Test
    void aLineTornadoBeginsAtItsLineStartAndCutsThroughTheAimedSpot() {
        for (EventScale s : EventScale.values()) {
            EventDesign d = design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"" + s.name().toLowerCase()
                    + "\",\"path\":\"line\"}");
            EventOrigin o = EventBuild.origin(d, AIMED, YAW, null);
            int life = Vortex.life(d.scale(), d.seconds());
            VortexPath p = EventBuild.vortexPaths(d, AIMED, YAW, null).get(0);
            VortexPath.At start = p.lineStart(life);
            assertEquals(start.x(), o.x(), 1e-9, s + ": its build-up plays where its foot starts");
            assertEquals(start.z(), o.z(), 1e-9, s + ": its build-up plays where its foot starts");
            double off = Math.hypot(o.x() - (AIMED.getX() + 0.5), o.z() - (AIMED.getZ() + 0.5));
            assertTrue(off > 1, s + ": a swath starts off the aimed spot, not on it (" + off + ")");
            double nearest = Double.MAX_VALUE;
            for (int t = 0; t <= life; t++) {
                VortexPath.At at = p.at(t, life);
                nearest = Math.min(nearest, Math.hypot(at.x() - (AIMED.getX() + 0.5), at.z() - (AIMED.getZ() + 0.5)));
            }
            assertTrue(nearest <= p.speed() + 1e-6, s + ": the swath passes through the aimed spot (" + nearest + ")");
        }
    }

    @Test
    void aStayingOrWanderingTornadoBeginsOnTheAimedSpotAndACircleOnItsRing() {
        for (String path : new String[] {"stay", "wander", "follow"}) {
            EventOrigin o = EventBuild.origin(design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"medium\",\"path\":\""
                    + path + "\"}"), AIMED, YAW, null);
            assertEquals(10.5, o.x(), 1e-9, path);
            assertEquals(-29.5, o.z(), 1e-9, path);
        }
        EventDesign c = design("{\"name\":\"t\",\"motion\":\"vortex\",\"size\":\"medium\",\"path\":\"circle\"}");
        EventOrigin o = EventBuild.origin(c, AIMED, YAW, null);
        VortexPath.At first = EventBuild.vortexPaths(c, AIMED, YAW, null).get(0).at(0, Vortex.life(c.scale(), c.seconds()));
        assertEquals(first.x(), o.x(), 1e-9);
        assertEquals(first.z(), o.z(), 1e-9);
    }

    @Test
    void aWhirlpoolDips() {
        EventOrigin o = EventBuild.origin(design("{\"name\":\"w\",\"motion\":\"vortex\",\"size\":\"medium\",\"shape\":\"drain\"}"),
                AIMED, YAW, null);
        assertTrue(o.height() < 0, "below its foot: " + o.height());
        assertEquals(-Vortex.drainDepth(Vortex.size(EventScale.MEDIUM)), o.height(), 1e-9);
        assertTrue(o.topScale() < 1, "narrowing to its hole");
    }

    @Test
    void aTidalWaveIsAWideThinWallFacingItsHeading() {
        EventDesign d = design("{\"name\":\"w\",\"motion\":\"moving_front\",\"size\":\"big\",\"material\":\"minecraft:water\"}");
        EventOrigin o = EventBuild.origin(d, AIMED, YAW, null);
        var w = DesignSizes.wave(d.scale(), d.breaks());
        assertEquals(65, o.y(), 1e-9, "on the ground under its crest, not at the crest's height");
        assertEquals(w.width, o.width(), 1e-9, "as wide as the wave");
        assertEquals(FrontShape.THICKNESS, o.depth(), 1e-9, "as thin as the wave");
        assertTrue(o.width() > 3 * o.depth(), "a wall, not a disc");
        assertEquals(w.height, o.height(), 1e-9, "as tall as the wave");
        assertTrue(o.headed());
        assertEquals(0, o.hx(), 1e-9, "rolling the way it was staged (yaw 180: north)");
        assertEquals(-1, o.hz(), 1e-9);
        assertEquals("minecraft:water", o.material());
    }

    @Test
    void groundEventsAreFlatDiscsOnTheGround() {
        for (String json : new String[] {
                "{\"name\":\"c\",\"motion\":\"impact_stamp\",\"size\":\"medium\",\"material\":\"minecraft:stone\"}",
                "{\"name\":\"c\",\"motion\":\"spreading_cracks\",\"size\":\"medium\"}",
                "{\"name\":\"c\",\"motion\":\"layer\",\"size\":\"medium\",\"material\":\"minecraft:water\"}"}) {
            EventOrigin o = EventBuild.origin(design(json), AIMED, YAW, null);
            assertEquals(0, o.height(), 1e-9, json + ": flat");
            assertEquals(65, o.y(), 1e-9, json + ": on the ground");
            assertEquals(o.width(), o.depth(), 1e-9, json + ": round");
            assertTrue(o.width() > 2, json + ": as wide as the event");
            assertFalse(o.atFeet());
        }
    }

    @Test
    void aMeteorIsARoundBodyInTheSkyAndAShowerADiscAtItsDropHeight() {
        EventOrigin m = EventBuild.origin(design("{\"name\":\"m\",\"motion\":\"falling_body\",\"size\":\"medium\","
                + "\"material\":\"minecraft:magma_block\"}"), AIMED, YAW, null);
        assertTrue(m.y() > 65 + 10, "high in the sky: " + m.y());
        assertEquals(m.width(), m.height(), 1e-9, "as tall as it is wide");
        assertTrue(m.height() > 0);
        EventOrigin r = EventBuild.origin(design("{\"name\":\"r\",\"motion\":\"from_the_sky\",\"size\":\"medium\","
                + "\"drop\":\"minecraft:chicken\"}"), AIMED, YAW, null);
        assertEquals(65 + SkyDrop.HEIGHT, r.y(), 1e-9, "at its drop height");
        assertEquals(0, r.height(), 1e-9, "a flat disc");
    }

    @Test
    void aCountdownIsABuildUpItselfAndAPlainEventPlaysAtTheFeet() {
        assertNull(EventBuild.origin(design("{\"name\":\"c\",\"motion\":\"countdown\",\"size\":\"little\",\"at_zero\":\"meteor\"}"),
                AIMED, YAW, null));
        EventOrigin o = EventBuild.origin(design("{\"name\":\"n\",\"motion\":\"none\",\"size\":\"big\"}"), AIMED, YAW, null);
        assertNotNull(o);
        assertTrue(o.atFeet(), "no one place: at the feet of whoever is near");
        assertEquals(10.5, o.x(), 1e-9, "nobody watching: at the spot");
    }
}
