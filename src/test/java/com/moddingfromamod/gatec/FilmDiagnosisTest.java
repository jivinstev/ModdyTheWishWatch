package com.moddingfromamod.gatec;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * A rig film that fails on a CI runner must say why in the job log (#171): the verdict carries every frame's
 * fingerprint, mean brightness and camera, and the quantities the oracle read, so nobody needs the artifact.
 */
class FilmDiagnosisTest {

    private static FilmDiagnosis.PixelReader solid(int rgb) {
        return (x, y) -> rgb;
    }

    @Test
    @DisplayName("a frame's fingerprint tells two pictures apart and its mean brightness reads 0-255")
    void fingerprintAndBrightness() {
        var d = new FilmDiagnosis(0);
        var black = d.frame(64, 32, solid(0x000000), "eye (0,0,0)", 100);
        var white = d.frame(64, 32, solid(0xFFFFFF), "eye (0,0,0)", 200);
        var white2 = d.frame(64, 32, solid(0xFFFFFF), "eye (0,0,0)", 300);
        assertEquals(0.0, black.brightness(), 1e-9);
        assertEquals(255.0, white.brightness(), 1e-9);
        assertNotEquals(black.hash(), white.hash());
        assertEquals(white.hash(), white2.hash());
        // one pixel on the sample grid changed is a different picture
        var dot = d.frame(64, 32, (x, y) -> x == 8 && y == 8 ? 0x010000 : 0xFFFFFF, "eye", 400);
        assertNotEquals(white.hash(), dot.hash());
        String r = d.report();
        assertTrue(r.contains("4 frame(s) taken"), r);
        assertTrue(r.contains("identical consecutive frames (a stale picture?): #2=#3"), r);
        assertTrue(r.contains("mean brightness 255.0  camera eye (0,0,0)"), r);
    }

    @Test
    @DisplayName("a measure shows its latest value and the readings that led to it")
    void measures() {
        var d = new FilmDiagnosis(0);
        d.measure("carrier pitch @above", -20.0);
        d.measure("carrier pitch @above", -36.9);
        d.measure("shadow px cow", "0");
        String r = d.report();
        assertTrue(r.contains("carrier pitch @above = -36.900   (readings: -20.000, -36.900)"), r);
        assertTrue(r.contains("shadow px cow = 0"), r);
        assertFalse(r.contains("frames:"), "no frame taken, no frame list: " + r);
    }

    @Test
    @DisplayName("hundreds of frames list the first and the last, and say how many were left out")
    void bounded() {
        var d = new FilmDiagnosis(0);
        for (int i = 0; i < 300; i++) {
            int c = i;
            d.frame(8, 8, solid(c), "eye", i);
        }
        for (int i = 0; i < 50; i++) {
            d.measure("m", i);
        }
        String r = d.report();
        assertTrue(r.contains("#1 at"), r);
        assertTrue(r.contains("#300 at"), r);
        assertFalse(r.contains("#100 at"), r);
        assertTrue(r.contains("... " + (300 - FilmDiagnosis.KEEP_FIRST - FilmDiagnosis.KEEP_LAST)
                + " frame(s) not listed ..."), r);
        assertTrue(r.contains("m = 49.000"), r);
        assertFalse(r.contains("37.000"), "history keeps the last " + FilmDiagnosis.KEEP_HISTORY + ": " + r);
        assertTrue(r.lines().count() < 60, "the report stays readable in a job log: " + r.lines().count());
    }
}
