package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.moddingfromamod.marshal.PlanFirst;
import com.moddingfromamod.worker.WorkerPrompt;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * <b>Short tool descriptions lose no rule</b> ({@link ToolDescriptions}). Every sentence a tool's
 * full text carries — description and every argument doc — is in the text the agent is served
 * (the summary) or in the tool's manual, verbatim; the manual reaches the agent before the tool can
 * act; and with the setting off nothing the agent reads changes by a byte.
 */
class ShortToolDescriptionsTest {

    private static final String KEY = "moddingfromamod." + ToolDescriptions.KEY;

    @AfterEach
    void reset() {
        System.clearProperty(KEY);
        ToolDescriptions.forget(null);
    }

    private static List<McpTool> tools() {
        return WishAgent.buildTools().all();
    }

    @Test
    void everySummarisedToolExistsAndCannotActBeforeAPlan() {
        List<String> names = new ArrayList<>();
        tools().forEach(t -> names.add(t.name()));
        for (String s : ToolDescriptions.SUMMARIES.keySet()) {
            assertTrue(names.contains(s), "a summary for a tool nobody offers: " + s);
            // the plan is what hands over the manual, so a summarised tool must be one that needs it
            assertTrue(PlanFirst.NEEDS_PLAN.contains(s), s + " is summarised but does not need a plan, "
                    + "so it could act before any manual reached the agent");
            for (var kind : ToolDescriptions.KIND_TOOLS.values()) {
                kind.forEach(k -> assertTrue(ToolDescriptions.SUMMARIES.containsKey(k), k + " is a kind tool with no summary"));
            }
        }
    }

    @Test
    void fullIsTodaysContractByteForByte() {
        String before = WorkerPrompt.text();
        System.setProperty(KEY, "full");
        assertEquals(before, WorkerPrompt.text(), "tooldesc=full changed the prompt");
        for (McpTool t : tools()) {
            assertEquals(t.description(), ToolDescriptions.served(t, ToolDescriptions.Variant.FULL), t.name());
            assertEquals(t.inputSchema(), ToolDescriptions.servedSchema(t, ToolDescriptions.Variant.FULL), t.name());
        }
        assertTrue(!before.contains("MANUALS:"), "the full prompt carries the short arm's manuals line");
    }

    @Test
    void everySentenceOfTheFullTextIsServedOrInTheManual() {
        for (ToolDescriptions.Variant v : List.of(ToolDescriptions.Variant.SHORT, ToolDescriptions.Variant.SHORTER)) {
            for (McpTool t : tools()) {
                String manual = ToolDescriptions.isShortened(t.name()) ? ToolDescriptions.manual(t) : "";
                List<String> sentences = new ArrayList<>(sentences(t.description()));
                for (String doc : ToolDescriptions.argumentDocs(t.inputSchema()).values()) {
                    sentences.addAll(sentences(doc));
                }
                if (ToolDescriptions.isShortened(t.name())) {
                    for (String s : sentences) {
                        assertTrue(manual.contains(s), v + ": a sentence of " + t.name()
                                + "'s full text is not in its manual: «" + s + "»");
                    }
                } else {
                    assertEquals(t.description(), ToolDescriptions.served(t, v), "an unsummarised tool changed: " + t.name());
                    assertEquals(t.inputSchema(), ToolDescriptions.servedSchema(t, v), "an unsummarised schema changed: " + t.name());
                }
            }
        }
    }

    @Test
    void theServedSchemaHasTheSameShape() {
        for (ToolDescriptions.Variant v : List.of(ToolDescriptions.Variant.SHORT, ToolDescriptions.Variant.SHORTER)) {
            for (McpTool t : tools()) {
                assertEquals(stripDocs(t.inputSchema()), stripDocs(ToolDescriptions.servedSchema(t, v)),
                        v + ": " + t.name() + "'s served schema is not the same shape (names, types, enums, required)");
            }
        }
    }

    @Test
    void eachManualFitsOnePlanReply() {
        for (McpTool t : tools()) {
            if (ToolDescriptions.isShortened(t.name())) {
                assertTrue(ToolDescriptions.manual(t).length() <= ToolDescriptions.REPLY_BUDGET,
                        t.name() + "'s manual (" + ToolDescriptions.manual(t).length() + " chars) cannot ride on any plan reply");
            }
        }
    }

    @Test
    void theManualComesOnceAndBeforeTheToolActs() {
        System.setProperty(KEY, "short");
        ToolRegistry reg = WishAgent.buildTools();
        McpTool make = reg.byName("make_item");
        McpTool event = reg.byName("stage_event");
        // a plan for an item hands over make_item's manual; set_rule, named, does not fit beside it
        String plan = ToolDescriptions.forPlan("w1", "item", List.of("mcp__wishwatch__set_rule"), reg);
        assertTrue(plan.contains("THE FULL MANUAL FOR make_item") && plan.contains(make.description()), "the item plan lacks make_item's manual");
        assertTrue(plan.contains("Not enough room in this reply for the manual of set_rule"), "an over-budget manual was not deferred by name");
        assertNull(ToolDescriptions.manualFirst("w1", make), "make_item refused although its manual came with the plan");
        assertNotNull(ToolDescriptions.manualFirst("w1", reg.byName("set_rule")), "the deferred manual never came");
        // a tool the plan names, when it fits, comes with the plan
        String eventPlan = ToolDescriptions.forPlan("w4", "event", List.of("set_rule"), reg);
        assertTrue(eventPlan.contains("THE FULL MANUAL FOR stage_event") && eventPlan.contains("THE FULL MANUAL FOR set_rule"),
                "a tool the plan named did not get its manual");
        // a tool the plan did not hand over is refused ONCE, with its whole manual
        String refusal = ToolDescriptions.manualFirst("w1", event);
        assertNotNull(refusal, "stage_event ran on its summary alone");
        assertTrue(refusal.startsWith("MANUAL FIRST: stage_event did not run") && refusal.contains(event.description()));
        assertNull(ToolDescriptions.manualFirst("w1", event), "the manual was refused twice");
        // and not again on a second plan, but anew for the next wish
        assertTrue(!ToolDescriptions.forPlan("w1", "item", List.of(), reg).contains("THE FULL MANUAL"), "a manual was repeated in one wish");
        assertNotNull(ToolDescriptions.manualFirst("w2", event), "the next wish never got the manual");
        // an unsummarised tool is never refused
        assertNull(ToolDescriptions.manualFirst("w3", reg.byName("give_items")));
    }

    @Test
    void underFullNothingIsHandedOverOrRefused() {
        ToolRegistry reg = WishAgent.buildTools();
        assertEquals("", ToolDescriptions.forPlan("w", "item", List.of("set_rule"), reg));
        assertNull(ToolDescriptions.manualFirst("w", reg.byName("make_item")));
    }

    @Test
    void theShortPromptOnlyAddsTheManualsLine() {
        String full = WorkerPrompt.text();
        System.setProperty(KEY, "short");
        String shrt = WorkerPrompt.text();
        assertTrue(shrt.contains("MANUALS:"), "the short prompt does not say how manuals arrive");
        int at = shrt.indexOf(" MANUALS:");
        int end = shrt.indexOf("costs you a turn.", at) + "costs you a turn.".length();
        assertEquals(full, shrt.substring(0, at) + shrt.substring(end), "the short prompt changed something else");
    }

    // ── helpers ────────────────────────────────────────────────────────────────────────────────

    /** Sentences, split after . ! ? followed by space or a line break; blank lines dropped. */
    static List<String> sentences(String text) {
        List<String> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            for (String s : line.split("(?<=[.!?])\\s+")) {
                if (!s.isBlank()) {
                    out.add(s.strip());
                }
            }
        }
        return out;
    }

    private static JsonElement stripDocs(JsonElement e) {
        if (e == null) {
            return null;
        }
        if (e.isJsonObject()) {
            JsonObject c = new JsonObject();
            for (Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) {
                if ("description".equals(x.getKey()) && x.getValue().isJsonPrimitive()) {
                    continue;
                }
                c.add(x.getKey(), stripDocs(x.getValue()));
            }
            return c;
        }
        if (e.isJsonArray()) {
            JsonArray a = new JsonArray();
            e.getAsJsonArray().forEach(x -> a.add(stripDocs(x)));
            return a;
        }
        return e;
    }
}
