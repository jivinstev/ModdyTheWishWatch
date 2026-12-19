package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
}
