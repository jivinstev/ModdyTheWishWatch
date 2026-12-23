package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** Which fields of a call fold another tool's call into it, and what the agent reads about the folded call. */
class FoldedCallsTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void finishBuildingsTemplateIsAnAddTemplateWithTheSameFields() {
        JsonObject args = json("{\"subject\":\"dragon\",\"template\":{\"id\":\"dragon\",\"any\":[\"dragon\"],"
                + "\"commands\":[\"wishmob spawn dragon\"],\"say\":\"Here!\",\"note\":\"n\"}}");
        var folds = FoldedCalls.of("finish_building", args, false);
        assertEquals(1, folds.size());
        assertEquals("add_template", folds.get(0).tool());
        assertEquals(args.getAsJsonObject("template"), folds.get(0).args());
        // a copy: the folded call's own rewrites (a datapack function made robust) never touch the carrier's log row
        folds.get(0).args().addProperty("id", "changed");
        assertEquals("dragon", args.getAsJsonObject("template").get("id").getAsString());
    }

    @Test
    void nothingFoldsFromARefusedCallAnEmptyTemplateOrAnotherTool() {
        JsonObject args = json("{\"template\":{\"id\":\"x\",\"commands\":[\"say hi\"]}}");
        assertTrue(FoldedCalls.of("finish_building", args, true).isEmpty(), "a refused carrier is sent again");
        assertTrue(FoldedCalls.of("finish_building", json("{\"template\":{}}"), false).isEmpty());
        assertTrue(FoldedCalls.of("finish_building", json("{\"template\":\"x\"}"), false).isEmpty());
        assertTrue(FoldedCalls.of("finish_wish", args, false).isEmpty());
        assertTrue(FoldedCalls.of("finish_building", null, false).isEmpty());
    }

    @Test
    void aFoldedCallThatFailedSaysSoAndNamesTheToolToRetryWith() {
        var fold = new FoldedCalls.Fold("add_template", new JsonObject(), "template");
        String bad = FoldedCalls.reply(fold, ToolResult.error("NOT SAVED — tp @a"));
        assertTrue(bad.contains("NOT done") && bad.contains("NOT SAVED — tp @a") && bad.contains("call add_template"), bad);
        String good = FoldedCalls.reply(fold, ToolResult.ok("Saved template dragon."));
        assertTrue(good.contains("`template` (add_template): Saved template dragon."), good);
    }

    // ── finish_wish's `template`, folded BEFORE the carrier ─────────────────────────────

    private static final String T = "\"template\":{\"id\":\"night_eyes\",\"all\":[\"night\"],"
            + "\"commands\":[\"effect give @s night_vision infinite\"],\"say\":\"See in the dark!\",\"note\":\"n\"}";

    @Test
    void finishWishsTemplateOnAGrantedWishIsAnAddTemplateFirst() {
        JsonObject args = json("{\"id\":\"abc\",\"verdict\":\"done\"," + T + "}");
        var b = FoldedCalls.before("finish_wish", args, java.util.List.of());
        assertEquals("add_template", b.fold().tool());
        assertEquals(args.getAsJsonObject("template"), b.fold().args());
        assertEquals("", b.note());
        b.fold().args().addProperty("id", "changed");
        assertEquals("night_eyes", args.getAsJsonObject("template").get("id").getAsString(), "a copy");
        // could_be_better and rough are granted too; no verdict at all reads as done, as finish_wish reads it
        assertTrue(FoldedCalls.before("finish_wish",
                json("{\"verdict\":\"could_be_better\"," + T + "}"), java.util.List.of()).fold() != null);
        assertTrue(FoldedCalls.before("finish_wish", json("{" + T + "}"), java.util.List.of()).fold() != null);
    }

    @Test
    void aFailedWishTeachesNoButtonAndIsToldSo() {
        for (String failed : new String[]{"{\"verdict\":\"failed\"," + T + "}", "{\"granted\":false," + T + "}"}) {
            var b = FoldedCalls.before("finish_wish", json(failed), java.util.List.of());
            assertEquals(null, b.fold(), failed);
            assertTrue(b.note().contains("NOT saved") && b.note().contains("granted"), b.note());
        }
    }

    @Test
    void aTemplateThisWishAlreadyTaughtIsNotSavedTwice() {
        var b = FoldedCalls.before("finish_wish", json("{\"verdict\":\"done\"," + T + "}"),
                java.util.List.of("night_eyes"));
        assertEquals(null, b.fold());
        assertTrue(b.note().contains("not saved again") && b.note().contains("night_eyes"), b.note());
        // another button of the same wish is its own button
        assertTrue(FoldedCalls.before("finish_wish", json("{\"verdict\":\"done\"," + T + "}"),
                java.util.List.of("night_castle")).fold() != null);
    }

    @Test
    void noOpenWishTeachesNothing() {
        var b = FoldedCalls.before("finish_wish", json("{\"verdict\":\"done\"," + T + "}"), false, false,
                java.util.List.of());
        assertEquals(null, b.fold());
        assertTrue(b.note().contains("NOT saved"), b.note());
    }

    @Test
    void aWishWaitingForItsPhotoTeachesInFinishBuildingNotHere() {
        var b = FoldedCalls.before("finish_wish", json("{\"verdict\":\"done\"," + T + "}"), true, true,
                java.util.List.of());
        assertEquals(null, b.fold());
        assertTrue(b.note().contains("NOT saved") && b.note().contains("finish_building"), b.note());
    }

    @Test
    void theOldPathsAreUntouched() {
        // no template: nothing before, and finish_building's template still folds AFTER, never before
        assertEquals(FoldedCalls.Before.NOTHING,
                FoldedCalls.before("finish_wish", json("{\"verdict\":\"done\"}"), java.util.List.of()));
        assertEquals(FoldedCalls.Before.NOTHING,
                FoldedCalls.before("finish_building", json("{" + T + "}"), java.util.List.of()));
        assertEquals(FoldedCalls.Before.NOTHING,
                FoldedCalls.before("finish_wish", json("{\"template\":{}}"), java.util.List.of()));
        assertEquals(FoldedCalls.Before.NOTHING,
                FoldedCalls.before("add_template", json("{" + T + "}"), java.util.List.of()));
        assertTrue(FoldedCalls.of("finish_wish", json("{\"verdict\":\"done\"," + T + "}"), false).isEmpty(),
                "finish_wish's template never ALSO runs after the wish closed");
    }

    @Test
    void endedFailedReadsFinishWishsOwnWordsOnly() {
        assertTrue(FoldedCalls.endedFailed(ToolResult.ok("Wish abc12345 ended as FAILED. Now go straight back.")));
        assertTrue(FoldedCalls.endedFailed(ToolResult.ok("a note first\n\nWish abc12345 ended as FAILED.")),
                "a note may be put in front of the answer");
        assertFalse(FoldedCalls.endedFailed(ToolResult.ok("Wish abc12345 ended as DONE.")));
        assertFalse(FoldedCalls.endedFailed(ToolResult.ok("Wish abc12345 already ended as FAILED — this call changed nothing")),
                "an ending from an earlier call is not this call's");
        assertFalse(FoldedCalls.endedFailed(ToolResult.error("Wish abc12345 ended as FAILED.")));
        assertFalse(FoldedCalls.endedFailed(null));
    }
}
