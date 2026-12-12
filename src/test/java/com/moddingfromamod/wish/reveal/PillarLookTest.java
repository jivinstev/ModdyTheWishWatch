package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The evolved wish pillar: its timing, its budget and its kill switch, decided without a game. */
class PillarLookTest {

    @Test
    void theKillSwitchPicksTheClassicPillarAndEverythingElseIsEvolved() {
        assertEquals(PillarLook.Style.CLASSIC, PillarLook.styleOf(null, "classic"));
        assertEquals(PillarLook.Style.CLASSIC, PillarLook.styleOf(" CLASSIC ", "evolved"), "the property wins");
        assertEquals(PillarLook.Style.EVOLVED, PillarLook.styleOf("evolved", "classic"), "the property wins");
        assertEquals(PillarLook.Style.EVOLVED, PillarLook.styleOf(null, "evolved"));
        assertEquals(PillarLook.Style.EVOLVED, PillarLook.styleOf(null, null), "unset: the evolved pillar");
        assertEquals(PillarLook.Style.EVOLVED, PillarLook.styleOf("", "nonsense"));
    }

    @Test
    void theApprenticeSnapsInUnderHalfASecond() {
        assertEquals(0, PillarLook.appRingsOn(0));
        assertEquals(1, PillarLook.appRingsOn(PillarLook.snapRingTick(0)));
        assertEquals(PillarLook.APP_RINGS, PillarLook.appRingsOn(PillarLook.snapRingTick(PillarLook.APP_RINGS - 1)));
        assertTrue(PillarLook.snapRingTick(PillarLook.APP_RINGS - 1) <= 8, "three rings on within 0.4 s");
        assertTrue(PillarLook.SNAP_TICKS <= 4, "the beam snaps, it does not rise");
        assertTrue(PillarLook.appRingY(1) > PillarLook.appRingY(0) && PillarLook.appRingY(2) < PillarLook.COLUMN_H);
    }

    @Test
    void theMagiciansColumnFillsWithTenRingsWhileHisBeamRisesWhateverHisPlanSays() {
        assertEquals(1, PillarLook.magicianRings(0), "one ring as the beam starts to rise");
        assertEquals(1, PillarLook.magicianRings(-5), "before it rises: one");
        assertEquals(2, PillarLook.magicianRings(PillarLook.MAG_RING_GAP), "then one more every gap");
        assertTrue(PillarLook.magicianRings(PillarLook.MAG_RISE) == PillarLook.MAG_RINGS, "all ten by the time it has risen");
        assertEquals(PillarLook.MAG_RINGS, PillarLook.magicianRings(72_000), "never more than ten");
        assertTrue(PillarLook.MAG_RINGS >= 8, "a tall column you can't miss, not one easy-to-miss ring");
        for (int k = 1; k < PillarLook.MAG_RINGS; k++) {
            assertTrue(PillarLook.magRingY(k) > PillarLook.magRingY(k - 1), "stacked up the column");
        }
        assertTrue(PillarLook.magRingY(PillarLook.MAG_RINGS - 1) <= PillarLook.COLUMN_H + 0.5, "inside the busy part");
        assertTrue(PillarLook.magRadius(PillarLook.MAG_RINGS - 1) > 1.0, "the top ring still stands clear of the beam");
        // his plan shows as pulses: each step done
        assertEquals(0, PillarLook.stepsDone(4, 0f));
        assertEquals(1, PillarLook.stepsDone(4, 0.25f));
        assertEquals(4, PillarLook.stepsDone(4, 1.5f), "clamped");
        assertEquals(0, PillarLook.stepsDone(0, 1f), "still thinking: no step done");
    }

    @Test
    void aPlanStepsPulseRunsUpTheRingsFromTheFoot() {
        assertEquals(1, PillarLook.pulseScale(0, -1), 1e-9, "no pulse: plain size");
        assertEquals(1 + PillarLook.PULSE_SWELL, PillarLook.pulseScale(0, 0), 1e-9, "it starts at the bottom ring");
        assertEquals(1 + PillarLook.PULSE_SWELL, PillarLook.pulseScale(5, 5L * PillarLook.PULSE_RING_TICKS), 1e-9,
                "and reaches ring 5 later");
        assertEquals(1, PillarLook.pulseScale(0, 5L * PillarLook.PULSE_RING_TICKS), 1e-9, "the bottom ring is back by then");
        long top = (long) (PillarLook.MAG_RINGS - 1) * PillarLook.PULSE_RING_TICKS + PillarLook.PULSE_WIDTH;
        for (int k = 0; k < PillarLook.MAG_RINGS; k++) {
            assertEquals(1, PillarLook.pulseScale(k, top), 1e-9, "the pulse has left the column");
        }
    }

    @Test
    void theBeamIsLightInTheWishersColourAndRunsIntoTheSkyBeam() {
        assertEquals(PillarLook.FAR_H, PillarLook.BEAM_H, 1e-6, "no end partway up: as tall as the sky beam");
        assertTrue(PillarLook.CORE_W < PillarLook.GLOW_W && PillarLook.GLOW_W < PillarLook.FAR_W, "thin core, glow, far beam");
        for (PillarPalette p : PillarPalette.PLAYERS) {
            int glow = PillarLook.glowArgb(p), core = PillarLook.coreArgb(p);
            assertEquals(p.halo() & 0xFFFFFF, glow & 0xFFFFFF, p.name() + ": the glow is his colour");
            assertTrue((glow >>> 24) < 0xFF && (core >>> 24) < 0xFF, p.name() + ": see-through, light not a post");
            assertTrue((glow >>> 24) < (core >>> 24), p.name() + ": the core is the brighter heart");
            int h = p.halo() & 0xFFFFFF;
            for (int sh = 0; sh <= 16; sh += 8) {
                int hc = (h >> sh) & 0xFF, cc = (core >> sh) & 0xFF;
                assertTrue(cc >= hc, p.name() + ": the core is his colour lifted toward white");
            }
        }
        assertNotEquals(PillarLook.coreArgb(PillarPalette.PLAYERS.get(1)), PillarLook.coreArgb(PillarPalette.PLAYERS.get(2)),
                "two wishers' cores differ");
    }

    @Test
    void theItemFliesLongEnoughToSeeAndLandsBeforeItIsGiven() {
        assertTrue(PillarLook.ITEM_FLY >= 12, "a flight you can follow by eye (it was 4 ticks)");
        assertEquals(0, PillarLook.itemFlight(PillarLook.ITEM_SPIN_END), 1e-9);
        assertEquals(1, PillarLook.itemFlight(PillarLook.ITEM_SPIN_END + PillarLook.ITEM_FLY), 1e-9);
        assertTrue(PillarLook.ITEM_TICKS - (PillarLook.ITEM_SPIN_END + PillarLook.ITEM_FLY) >= FxGlide.easeFor(1),
                "held at his hands while the client's glide lands");
        assertEquals(0, PillarLook.itemArc(0, 6), 1e-9);
        assertTrue(PillarLook.itemArc(0.5, 6) > 1, "an arc you can see");
        assertEquals(1, PillarLook.itemShrink(0.5), 1e-9, "full size in flight");
        assertEquals(0, PillarLook.itemShrink(1), 1e-9, "into his hands");
    }

    @Test
    void theMagiciansRingsTurnForeverAndAlternate() {
        // periodic: a 40 s wait (800 ticks) and an hour (72,000) are on the same loop, never a stop or a jump
        double a0 = PillarLook.glyphAngle(0, 0, 0);
        double a72 = PillarLook.glyphAngle(0, 0, 72);
        assertEquals(a0, a72, 1e-9, "one full turn in 72 ticks");
        assertEquals(PillarLook.glyphAngle(0, 0, 800), PillarLook.glyphAngle(0, 0, 800 + 72_000), 1e-6);
        double step = PillarLook.glyphAngle(0, 0, 4) - a0;
        double back = PillarLook.glyphAngle(1, 0, 4) - PillarLook.glyphAngle(1, 0, 0);
        assertTrue(PillarLook.MAG_EASE > PillarLook.MAG_POSE_EVERY, "each pose is eased past the next one: no halt");
        assertTrue(step > 0 && back < 0, "ring 0 turns one way, ring 1 the other");
        for (long t = 0; t < 2000; t += 4) {
            double a = PillarLook.glyphAngle(2, 3, t);
            assertTrue(a >= 0 && a < Math.PI * 2, "an angle stays in one turn");
        }
        assertEquals(PillarLook.glyphs(7, 1, 2), PillarLook.glyphs(7, 1, 2), "a wish's glyphs never flicker");
        assertTrue(PillarLook.glyphs(7, 1, 2).matches("[a-z]{2}"));
    }

    @Test
    void everyHandoffEndsInsideTheRevealsDeadlineAndTheItemIsGivenWhenTheFanfareGivesIt() {
        assertTrue(PillarLook.CREATURE_LOCK > PillarLook.CREATURE_CLOSE && PillarLook.CREATURE_CLOSE > PillarLook.CREATURE_ORBIT);
        assertTrue(PillarLook.CREATURE_ORBIT > PillarLook.COMMIT_TICKS);
        assertTrue(PillarLook.ITEM_TICKS > PillarLook.ITEM_SPIN_END,
                "a served item is given when the handoff lands it (ServedFanfare waits ITEM_TICKS), not before");
        assertTrue(PillarLook.ITEM_SPIN_END <= PillarLook.ITEM_TICKS && PillarLook.ITEM_SPIN_END - PillarLook.ITEM_SPIN == 16,
                "one turn: four quarter turns of four ticks");
        for (int t : new int[]{PillarLook.CREATURE_TICKS, PillarLook.ITEM_TICKS, PillarLook.EVENT_TICKS,
                PillarLook.FIZZLE_TICKS}) {
            assertTrue(t * 50L < Reveals.FINALE_DEADLINE_MS, t + " ticks would outlast the finale's deadline");
        }
        // a served creature's mob arrives (hidden) before the lock, never after it
        assertTrue(PillarLook.climax(Reveals.Look.CREATURE) < PillarLook.CREATURE_LOCK);
        assertTrue(PillarLook.climax(Reveals.Look.EVENT) <= PillarLook.EVENT_PULSE);
        assertEquals(0, PillarLook.climax(null), "a building runs at once: its blueprint is its moment");
        for (Reveals.Look look : Reveals.Look.values()) {
            assertTrue(FanfareTiming.rise(false, true) + PillarLook.climax(look) <= 5 * 20, look + " lands within 5 s of the tap");
        }
    }

    @Test
    void aSmallBuildRisesAsAWaveBottomFirstFromHisSide() {
        assertTrue(PillarLook.smallBuild(1) && PillarLook.smallBuild(PillarLook.SMALL_BUILD));
        assertFalse(PillarLook.smallBuild(0) || PillarLook.smallBuild(PillarLook.SMALL_BUILD + 1));
        assertEquals(1, PillarLook.wavePerTick(10));
        assertEquals(38, PillarLook.wavePerTick(1500));
        assertTrue(PillarLook.wavePerTick(1500) * PillarLook.WAVE_TICKS >= 1500, "the wave finishes in its time");
        // bottom layer first, whatever the distance; then nearer him first
        assertTrue(PillarLook.waveKey(100, 64, 100, 0, 0) < PillarLook.waveKey(0, 65, 0, 0, 0));
        assertTrue(PillarLook.waveKey(1, 64, 1, 0, 0) < PillarLook.waveKey(5, 64, 5, 0, 0));
        assertTrue(PillarLook.waveKey(0, -64, 0, 0, 0) < PillarLook.waveKey(0, -63, 0, 0, 0), "below sea level too");
        assertTrue(PillarLook.BLUEPRINT_LEAD > PillarLook.BUILD_GRID, "the grid is seen before the first block");
    }

    @Test
    void theSpeedBudgetHolds() {
        assertTrue(3 + PillarLook.APP_RINGS * PillarLook.APP_TILES <= PillarLook.MAX_PILLAR_DISPLAYS);
        assertEquals(103, PillarLook.MAX_PILLAR_DISPLAYS, "the Magician's full column: three beams and ten rings of ten");
        // the pillars' own allowance: two full Magician columns and an Apprentice's pillar at once, outside SHARED
        assertTrue(FxBudget.MAX_PILLAR_DISPLAYS >= 2 * PillarLook.MAX_PILLAR_DISPLAYS + 3 + PillarLook.APP_RINGS * PillarLook.APP_TILES);
        assertTrue(FxBudget.MAX_PILLAR_DISPLAYS <= 256, "bounded: a crowd's pillars cannot grow without end");
        // a blueprint: its ring of tiles, or its grid, never both, inside the handoff cap
        assertTrue(Handoffs.Blueprint.TILES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        assertTrue(PillarLook.GRID_LINES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        assertTrue(PillarLook.GRID_TILES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        // a creature: its shards and up to four mobs of three parts, plus the column and core
        assertTrue(PillarLook.SHARDS + PillarLook.MAX_ASSEMBLED * 3 + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        // an event: its build-up's biggest family (the bolt and beam are gone by then)
        assertTrue(BuildUp.TALL_PANES + 1 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        FxBudget shared = new FxBudget(FxBudget.MAX_DISPLAYS, FxBudget.MAX_PARTICLES_PER_TICK);
        PillarLook.Budget b = new PillarLook.Budget(shared);
        assertEquals(40, b.take(5, 40));
        assertEquals(PillarLook.MAX_PARTICLES_PER_TICK - 40, b.take(5, 40), "the rest of this tick's allowance");
        assertEquals(0, b.take(5, 1), "nothing more this tick");
        assertEquals(1, b.take(6, 1), "a new tick, a new allowance");
        assertEquals(0, b.take(6, -3));
        // the shared FxBudget is the server's: two effects together never pass its cap in one tick
        FxBudget tight = new FxBudget(0, 60);
        PillarLook.Budget one = new PillarLook.Budget(tight), two = new PillarLook.Budget(tight);
        assertEquals(PillarLook.MAX_PARTICLES_PER_TICK, one.take(9, 100));
        assertEquals(60 - PillarLook.MAX_PARTICLES_PER_TICK, two.take(9, 100), "the shared cap trims the second effect");
    }

    @Test
    void theColourIsTheWishersGlassAlways() {
        assertEquals("minecraft:light_blue_stained_glass", PillarLook.glassOf(PillarPalette.CYAN));
        assertEquals("minecraft:red_stained_glass", PillarLook.glassOf(PillarPalette.WORLD));
        for (PillarPalette p : PillarPalette.PLAYERS) {
            assertTrue(PillarLook.glassOf(p).matches("minecraft:[a-z_]+_stained_glass"), p.name());
        }
        assertNotEquals(PillarLook.glassOf(PillarPalette.PLAYERS.get(1)), PillarLook.glassOf(PillarPalette.PLAYERS.get(2)));
    }

    @Test
    void thePlayersAreTheSevenColoursAndNoneIsWhite() {
        // owner 2026-12-10: no white player colour; the world keeps crimson
        assertEquals(List.of("cyan", "violet", "lime", "gold", "pink", "orange", "blue"),
                PillarPalette.PLAYERS.stream().map(PillarPalette::name).toList());
        for (PillarPalette p : PillarPalette.PLAYERS) {
            assertNotEquals("minecraft:white_stained_glass", PillarLook.glassOf(p), p.name());
            assertNotEquals("minecraft:red_stained_glass", PillarLook.glassOf(p), p.name() + ": crimson is the world's");
        }
    }

    @Test
    void aWishsSummonsAreReadOffItsCommands() {
        assertEquals(List.of("minecraft:snow_golem", "minecraft:snow_golem"),
                PillarLook.summoned(List.of("summon snow_golem ~ ~ ~", "/summon minecraft:snow_golem 1 2 3 {CustomName:\"x\"}")));
        assertEquals(List.of("minecraft:wolf"), PillarLook.summoned(List.of("execute at @p run summon minecraft:wolf ~ ~ ~")));
        assertEquals(List.of(), PillarLook.summoned(List.of("give @p diamond", "wishmob spawn pet_dragon")));
        assertEquals(List.of(), PillarLook.summoned(List.of("summon moddingfromamod:wish_mob ~ ~ ~")),
                "Moddy's own creatures stand as rigs and are revealed by the early reveal");
        assertEquals(List.of(), PillarLook.summoned(null));
    }

    @Test
    void theBuildUpKeepsTheRipplesClockAndAnEventIsHeldNoLongerThanItsHandoff() {
        assertTrue(PillarLook.RIPPLE_PULSE > PillarLook.RIPPLE_CONV && PillarLook.RIPPLE_END > PillarLook.RIPPLE_PULSE);
        assertEquals(PillarLook.RIPPLE_PULSE, BuildUp.PULSE, "the event is let out when the ripple let it out");
        assertEquals(PillarLook.RIPPLE_END, BuildUp.END, "and the handoff ends when it did");
        // a held event is let out by the build-up's pulse long before EventCue's own cap
        assertTrue((PillarLook.EVENT_FIRE + PillarLook.ORIGIN_WAIT + PillarLook.BOLT_TICKS + PillarLook.RIPPLE_PULSE) * 50L
                <= EventCue.HOLD_MS, "the hold outlasts the longest way to the pulse");
        assertTrue(BuildUp.PULSE * 50L <= EventCue.HOLD_MS, "and the way to a build-up's pulse with no pillar");
        assertTrue(PillarLook.climax(Reveals.Look.EVENT) < PillarLook.EVENT_FIRE,
                "a served event is staged right after the commit, so its build-up can meet it");
    }

    @Test
    void anEventOriginIsAnEnvelope() {
        var o = new com.moddingfromamod.event.EventOrigin(1, 2, 3, 3, 4, 0, 0, 5, 0, null, false);
        assertEquals(1, o.width(), 1e-9, "never narrower than a block");
        assertEquals(1, o.topScale(), 1e-9, "no top given: as wide as its foot");
        assertEquals(0.6, o.hx(), 1e-9, "its heading is a unit way");
        assertEquals(5, o.distanceTo(4, 6, 3), 1e-9);
        assertFalse(com.moddingfromamod.event.EventOrigin.flat(0, 0, 0, 8, null).headed());
        assertEquals(4, com.moddingfromamod.event.EventOrigin.flat(0, 0, 0, 8, null).radius(), 1e-9);
    }

    @Test
    void aServedModdyCreatureRunsAsItsHandoffStartsSoItIsBuiltFromItsParts() {
        // the handoff takes a rig over only until its first part could lock: a wishmob spawn at the climax stood up
        // after the handoff had ended (a served pet dragon appeared unbuilt and never came to him with hearts)
        assertEquals(0, PillarLook.climax(Reveals.Look.CREATURE, List.of("wishmob spawn pet_dragon")));
        assertEquals(0, PillarLook.climax(Reveals.Look.CREATURE,
                List.of("execute at @p run wishmob spawn pet_dragon ~ ~ ~", "summon minecraft:wolf ~ ~ ~")));
        assertTrue(0 < AssemblyPlan.FIRST_LOCK_FROM + PillarLook.COMMIT_TICKS);
        // a vanilla mob is hidden as it joins and shown at the lock: still the climax
        assertEquals(PillarLook.climax(Reveals.Look.CREATURE),
                PillarLook.climax(Reveals.Look.CREATURE, List.of("summon minecraft:wolf ~ ~ ~")));
        assertEquals(PillarLook.climax(Reveals.Look.CREATURE),
                PillarLook.climax(Reveals.Look.CREATURE, List.of("wishmob list")));
        assertEquals(PillarLook.climax(Reveals.Look.EVENT),
                PillarLook.climax(Reveals.Look.EVENT, List.of("wishmob spawn pet_dragon")));
        assertEquals(PillarLook.climax(Reveals.Look.CREATURE), PillarLook.climax(Reveals.Look.CREATURE, null));
    }
}
