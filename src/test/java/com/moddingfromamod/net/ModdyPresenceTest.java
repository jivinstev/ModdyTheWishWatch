package com.moddingfromamod.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The presence channel's id: one per Moddy release, always a valid resource path. */
class ModdyPresenceTest {

    @Test
    @DisplayName("the version is in the path, made a valid resource path")
    void theVersionIsInThePath() {
        assertEquals("present/1.4.2", ModdyPresence.channelPath("1.4.2"));
        assertEquals("present/1.4.2_mc1.21.8", ModdyPresence.channelPath("1.4.2+mc1.21.8"));
        assertEquals("present/2.0.0-beta_1", ModdyPresence.channelPath(" 2.0.0-BETA 1 "));
        assertEquals("present/unknown", ModdyPresence.channelPath(""));
        assertEquals("present/unknown", ModdyPresence.channelPath(null));
        for (String v : new String[] { "1.4.2", "1.4.2+mc1.21.8", "Ä/ß:!", "" }) {
            assertTrue(ResourceLocation.isValidPath(ModdyPresence.channelPath(v)), v);
        }
    }

    @Test
    @DisplayName("two releases are two channels, so a guest on another release reads as a stock client")
    void twoReleasesTwoChannels() {
        assertNotEquals(ModdyPresence.channelPath("1.4.2"), ModdyPresence.channelPath("1.4.3"));
    }
}
