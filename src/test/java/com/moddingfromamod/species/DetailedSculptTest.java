package com.moddingfromamod.species;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** A creature's quality: fast unless "high" was asked, how a maker's shape replaces the fast one, and the bar's words. */
class DetailedSculptTest {

    private static JsonObject j(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void fastIsTheDefaultAndOnlyHighIsHigh() {
        assertEquals(DetailedSculpt.Quality.FAST, DetailedSculpt.of(j("{}")));
        assertEquals(DetailedSculpt.Quality.FAST, DetailedSculpt.of((JsonObject) null));
        assertEquals(DetailedSculpt.Quality.FAST, DetailedSculpt.of(j("{\"quality\":\"fast\"}")));
        assertEquals(DetailedSculpt.Quality.FAST, DetailedSculpt.of(j("{\"quality\":\"ultra\"}")));
        assertEquals(DetailedSculpt.Quality.FAST, DetailedSculpt.of(j("{\"quality\":true}")));
        assertEquals(DetailedSculpt.Quality.HIGH, DetailedSculpt.of(j("{\"quality\":\"high\"}")));
        assertEquals(DetailedSculpt.Quality.HIGH, DetailedSculpt.of(j("{\"quality\":\" HIGH \"}")));
        assertEquals("fast", DetailedSculpt.WORDS.get(0), "the schema lists the default first");
    }

    @Test
    void aMakersPartsAreTheWholeBodyAndTheCallKeepsEverythingElse() {
        JsonObject call = j("{\"id\":\"dragon\",\"name\":\"Ember\",\"at\":\"castle:roof\",\"quality\":\"high\","
                + "\"start_from\":\"cat\",\"kits\":[{\"kit\":\"wing\",\"on\":\"body\"}],\"health\":40,"
                + "\"parts\":[{\"name\":\"body\"}],\"palette\":[\"red\"]}");
        JsonObject out = DetailedSculpt.merged(call, j("{\"parts\":[{\"name\":\"a\"},{\"name\":\"b\"}],\"id\":\"other\","
                + "\"name\":\"Other\",\"health\":1}"));
        assertEquals(2, out.getAsJsonArray("parts").size(), "the maker's parts");
        assertFalse(out.has("kits"), "the fast kits are not stuck on a detailed body");
        assertFalse(out.has("start_from"), "nor is a base under it");
        assertFalse(out.has("quality"), "built once, as a fast sculpt is");
        assertEquals("dragon", out.get("id").getAsString(), "the id is the call's");
        assertEquals("Ember", out.get("name").getAsString(), "and the name");
        assertEquals("castle:roof", out.get("at").getAsString(), "and where it lands");
        assertEquals(40, out.get("health").getAsInt(), "and its stats");
        assertEquals("red", out.getAsJsonArray("palette").get(0).getAsString(), "a palette the maker left alone stays");
        assertTrue(call.has("quality"), "the call itself is untouched");
    }

    @Test
    void noShapeIsTheFastCallWithoutQuality() {
        JsonObject out = DetailedSculpt.merged(j("{\"id\":\"x\",\"quality\":\"high\",\"kits\":[]}"), null);
        assertFalse(out.has("quality"));
        assertTrue(out.has("kits"), "the fast shape is kept whole");
    }

    @Test
    void theCoresWordsMoveThroughTheFourSteps() {
        assertEquals("Imagining your dragon...", DetailedSculpt.defaultWords("dragon", 0));
        assertEquals("Sculpting your dragon in 3D...", DetailedSculpt.defaultWords("dragon", 0.3));
        assertEquals("Teaching your dragon to walk...", DetailedSculpt.defaultWords("dragon", 0.6));
        assertEquals("Bringing your dragon into Minecraft...", DetailedSculpt.defaultWords("dragon", 0.9));
        assertEquals("Imagining your creature...", DetailedSculpt.defaultWords("", 0));
        assertEquals("Imagining your creature...", DetailedSculpt.defaultWords("a very long name indeed", 0));
        for (double f = 0; f <= 1; f += 0.05) {
            assertTrue(DetailedSculpt.defaultWords("Sparkle dog", f).length() <= com.moddingfromamod.wish.WishPlan.MAX_LABEL);
        }
    }

    @Test
    void aMakersWordsAreOneShortLine() {
        assertEquals("Sculpting it", DetailedSculpt.cleanWords("  Sculpting\n\tit​ ", 48));
        assertEquals("abcde", DetailedSculpt.cleanWords("abcdefgh", 5));
        assertEquals("", DetailedSculpt.cleanWords(null, 5));
    }

    @Test
    void theAgentIsToldPlainlyWhatItGot() {
        assertTrue(DetailedSculpt.noteForAgent(DetailedSculpt.Outcome.NOT_AVAILABLE, "").contains(
                "HIGH QUALITY is not available here, so this is the standard creature"));
        assertTrue(DetailedSculpt.noteForAgent(DetailedSculpt.Outcome.MADE, "two wings left out").contains(
                "two wings left out"));
        assertTrue(DetailedSculpt.noteForAgent(DetailedSculpt.Outcome.MADE, "").contains("sculpting it again"),
                "a made one is finished: a second make costs the child the whole wait again");
        assertTrue(DetailedSculpt.noteForAgent(DetailedSculpt.Outcome.NOT_HANDLED, "").contains("standard creature"));
        assertTrue(DetailedSculpt.noteForAgent(DetailedSculpt.Outcome.FAILED, "").contains("standard creature"));
    }
}
