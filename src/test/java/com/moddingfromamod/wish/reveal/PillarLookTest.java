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
    void theMagicianShowsOneRingPerStepAndNeverMoreThanFive() {
        assertEquals(1, PillarLook.magicianRings(0, 0f), "still thinking: one ring");
        assertEquals(1, PillarLook.magicianRings(4, 0f), "on the first step: one ring");
        assertEquals(2, PillarLook.magicianRings(4, 0.25f), "a step done: two");
        assertEquals(4, PillarLook.magicianRings(4, 0.75f));
        assertEquals(PillarLook.MAG_RINGS, PillarLook.magicianRings(4, 1f), "four steps done shows five");
        assertEquals(PillarLook.MAG_RINGS, PillarLook.magicianRings(8, 1f), "capped at five");
        assertEquals(1, PillarLook.magicianRings(3, -1f), "a fraction out of range is clamped");
        assertTrue(PillarLook.magRingY(PillarLook.MAG_RINGS - 1) < PillarLook.COLUMN_H, "the top ring sits on the column");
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
        assertEquals(FanfareTiming.ITEM_HANDOFF, PillarLook.ITEM_TICKS,
                "a served item is given when the handoff hands it over, not before or after");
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
            assertTrue(FanfareTiming.rise(false) + PillarLook.climax(look) <= 5 * 20, look + " lands within 5 s of the tap");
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
        assertEquals(43, PillarLook.MAX_PILLAR_DISPLAYS, "the Magician's full pillar");
        assertTrue(PillarLook.MAX_PILLAR_DISPLAYS <= 53, "never more than the classic pillar's ~53");
        // a blueprint: its ring of tiles, or its grid, never both, inside the handoff cap
        assertTrue(Handoffs.Blueprint.TILES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        assertTrue(PillarLook.GRID_LINES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        assertTrue(PillarLook.GRID_TILES + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        // a creature: its shards and up to four mobs of three parts, plus the column and core
        assertTrue(PillarLook.SHARDS + PillarLook.MAX_ASSEMBLED * 3 + 2 <= PillarLook.MAX_HANDOFF_DISPLAYS);
        assertTrue(3 * Handoffs.Bolt.PANES + 3 <= PillarLook.MAX_HANDOFF_DISPLAYS);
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
    void aWishsSummonsAreReadOffItsCommands() {
        assertEquals(List.of("minecraft:snow_golem", "minecraft:snow_golem"),
                PillarLook.summoned(List.of("summon snow_golem ~ ~ ~", "/summon minecraft:snow_golem 1 2 3 {CustomName:\"x\"}")));
        assertEquals(List.of("minecraft:wolf"), PillarLook.summoned(List.of("execute at @p run summon minecraft:wolf ~ ~ ~")));
        assertEquals(List.of(), PillarLook.summoned(List.of("give @p diamond", "wishmob spawn pet_dragon")));
        assertEquals(List.of(), PillarLook.summoned(List.of("summon moddingfromamod:wish_mob ~ ~ ~")),
                "Moddy's own creatures stand as rigs and are revealed by the early reveal");
        assertEquals(List.of(), PillarLook.summoned(null));
    }
}
