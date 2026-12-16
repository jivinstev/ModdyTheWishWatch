package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The naming convention and the engine every driven mechanism shares. */
class RedstoneScriptTest {

    @Test
    void namesFollowTheConvention() {
        assertEquals("rs.m.vault", RedstoneScript.mechTag("vault"));
        assertEquals("rs.m.vault.in.2", RedstoneScript.inTag("vault", 2));
        assertEquals("rs.m.vault.out", RedstoneScript.outTag("vault"));
        // a moved switch finds its mechanism by reading this tag back
        var m = MechanismSwitches.IN_TAG.matcher(RedstoneScript.inTag("song_2", 3));
        assertTrue(m.matches());
        assertEquals("song_2", m.group(1));
        assertEquals("3", m.group(2));
    }

    @Test
    void noMechanismIdCanTakeARolesTag() {
        // a mechanism named "song" once tagged every one of its markers a song marker
        for (String role : java.util.List.of(RedstoneScript.IN, RedstoneScript.OUT, RedstoneScript.TOGGLE,
                RedstoneScript.SCRIPT, RedstoneScript.SONG, RedstoneScript.NOTE, RedstoneScript.LATCH,
                RedstoneScript.RESET, RedstoneScript.PULSE)) {
            String name = role.substring("rs.".length());
            assertFalse(RedstoneScript.mechTag(name).equals(role), role);
            assertFalse(RedstoneScript.inTag(name, 0).equals(role), role);
            assertFalse(RedstoneScript.outTag(name).equals(role), role);
        }
    }

    @Test
    void theEngineReadsEverySwitchKindAndOnlyChangesAFeedWhenItMust() {
        String s = RedstoneScript.engine();
        assertTrue(s.contains("clock tick"));
        assertTrue(s.contains("function feed()"));
        assertTrue(s.contains("run function moddy_redstone:feed"));
        for (String t : RedstoneScript.ON_TESTS) {
            assertTrue(s.contains(t), t);
        }
        assertTrue(s.contains("if block ~ ~ ~ minecraft:air run setblock ~ ~ ~ minecraft:redstone_block"));
        assertTrue(s.contains("if block ~ ~ ~ minecraft:redstone_block run setblock ~ ~ ~ minecraft:air"));
        RedstoneScript.OBJECTIVES.forEach(o -> assertTrue(s.contains("objectives add " + o + " dummy"), o));
        assertFalse(s.matches("(?s).*setblock -?\\d.*"), "no coordinates");
    }

    @Test
    void anAlarmLatchesUntilItsResetAndPulsesWhileOn() {
        String s = RedstoneScript.engine();
        assertTrue(s.contains("function latch()"));
        assertTrue(s.contains("tag=" + RedstoneScript.LATCH), "a latched feed runs the latch");
        assertTrue(s.contains("tag=" + RedstoneScript.RESET), "the reset marker is read");
        assertTrue(s.contains("tag=!" + RedstoneScript.RESET), "a reset is not an ordinary switch");
        assertTrue(s.contains("tag=" + RedstoneScript.PULSE), "an alarm's feed pulses");
        assertTrue(s.contains("#engine rs_id " + RedstoneScript.VERSION), "the engine records its version");
    }
}
