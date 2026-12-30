package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Arrays;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** #171, #188: a dark patch of the stage is not the creature's face, whichever way the film reads the face. */
class FacePixelsTest {

    private static final int STAGE = 0xD0D8E0, DARK = 0x080808, SKIN = 0xD8A488, HAIR = 0x6B3E1F, MOUTH = 0xB02020, SHIRT = 0x2040A0;

    private static void box(int[][] px, int x0, int y0, int x1, int y1, int c) {
        for (int y = y0; y <= y1; y++) {
            Arrays.fill(px[y], x0, x1 + 1, c);
        }
    }

    /** A head: hair on top, a skin face with two eyes and a mouth, a blue shirt under it. */
    private static int[][] head() {
        int[][] px = new int[120][160];
        box(px, 0, 0, 159, 119, STAGE);
        box(px, 60, 30, 99, 44, HAIR);
        box(px, 60, 45, 99, 74, SKIN);
        box(px, 66, 52, 71, 56, DARK);
        box(px, 88, 52, 93, 56, DARK);
        box(px, 72, 64, 87, 67, MOUTH);
        box(px, 55, 75, 104, 119, SHIRT);
        return px;
    }

    /**
     * The same before a floor whose far edge the client drew unlit: a strip at the horizon that touches his hair on both
     * sides. Filmed on 2026-12-30 (one row, 230 pixels each side, the creature itself drawn right).
     */
    private static int[][] onADarkHorizon() {
        int[][] px = head();
        box(px, 0, 36, 59, 36, DARK);
        box(px, 100, 36, 159, 36, DARK);
        return px;
    }

    /** From above, the same strip lies over his head: the frame vanillapitch read as "the head did not tilt up". */
    private static int[][] underADarkHorizon() {
        int[][] px = head();
        box(px, 0, 8, 159, 11, DARK);
        return px;
    }

    @Test
    @DisplayName("the eyes and the mouth are the face, and nothing else is")
    void aGoodFrame() {
        assertEquals(30 + 30 + 64, VanillaPitchClientTest.Frame.of(head()).face());
        assertEquals(30 + 30 + 64, VanillaHairClientTest.Census.of(head()).face());
    }

    @Test
    @DisplayName("with a dark strip of floor touching his hair or above him, both films read the same face as without it")
    void aDarkFloorIsNotHisFace() {
        for (int[][] px : new int[][][] {onADarkHorizon(), underADarkHorizon()}) {
            assertEquals(VanillaPitchClientTest.Frame.of(head()), VanillaPitchClientTest.Frame.of(px));
            assertEquals(VanillaHairClientTest.Census.of(head()), VanillaHairClientTest.Census.of(px));
        }
    }

    @Test
    @DisplayName("the fault vanillahair looks for still shows: a face coming through the hair is counted, with the hair round it")
    void aFaceThroughTheHairStillCounts() {
        int[][] px = head();
        box(px, 60, 45, 99, 74, HAIR);
        box(px, 66, 52, 71, 56, DARK);
        box(px, 88, 52, 93, 56, DARK);
        var c = VanillaHairClientTest.Census.of(px);
        assertEquals(60, c.face());
        assertEquals(28 * 5 - 60, c.hairInFace());
        assertEquals(0, c.skinInFace());
    }
}
