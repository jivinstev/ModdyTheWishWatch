package com.moddingfromamod.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayDeque;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.moddingfromamod.agent.ReplyCap;
import com.moddingfromamod.agent.ToolDescriptions;
import org.junit.jupiter.api.Test;

/** A scripted worker calls again after a refusal that only handed something over to read, and after nothing else. */
class ReadingWorkerTest {

    private static JsonObject result(boolean error, String text) {
        JsonObject c = new JsonObject();
        c.addProperty("type", "text");
        c.addProperty("text", text);
        JsonArray a = new JsonArray();
        a.add(c);
        JsonObject r = new JsonObject();
        r.add("content", a);
        r.addProperty("isError", error);
        return r;
    }

    @Test
    void theRefusalsItReadsPastAreTheServersOwn() {
        assertTrue(ReadingWorker.onlyToRead(ToolDescriptions.MANUAL_FIRST.replace("{tool}", "make_item")));
        assertTrue(ReadingWorker.onlyToRead(ToolDescriptions.MORE_FIRST.replace("{tool}", "make_item")));
        assertTrue(ReadingWorker.onlyToRead(ReplyCap.REST_REFUSAL.replace("{tool}", "make_item")));
    }

    @Test
    void aManualThenARestThenTheAnswer() {
        var replies = new ArrayDeque<>(List.of(
                result(true, ToolDescriptions.MANUAL_FIRST.replace("{tool}", "t")),
                result(true, ReplyCap.REST_REFUSAL.replace("{tool}", "t")),
                result(false, "done")));
        JsonObject got = ReadingWorker.reads(replies::poll);
        assertEquals("done", got.getAsJsonArray("content").get(0).getAsJsonObject().get("text").getAsString());
        assertTrue(replies.isEmpty());
    }

    @Test
    void anyOtherRefusalComesBackAsItWas() {
        var replies = new ArrayDeque<>(List.of(result(true, "PLAN FIRST: call plan_wish"), result(false, "never asked")));
        JsonObject got = ReadingWorker.reads(replies::poll);
        assertTrue(got.get("isError").getAsBoolean());
        assertEquals(1, replies.size(), "a refusal that was not about reading was made again");
        assertFalse(ReadingWorker.onlyToRead(result(false, "MANUAL FIRST: in a successful answer's words")));
    }
}
