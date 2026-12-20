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
 * act; short is what runs when nothing is set; and under {@code tooldesc=full}, the A/B arm, nothing the agent
 * reads differs by a byte from each tool's own text.
 */
class ShortToolDescriptionsTest {

    private static final String KEY = "moddingfromamod." + ToolDescriptions.KEY;
    private static final String PARTS = "moddingfromamod.manualparts";

    @AfterEach
    void reset() {
        System.clearProperty(KEY);
        System.clearProperty(PARTS);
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
    void shortIsTheDefault() {
        System.clearProperty(KEY);
        assertEquals(ToolDescriptions.Variant.SHORT, ToolDescriptions.variant(), "an unset tooldesc is not short");
        assertEquals("short", ToolDescriptions.label());
        System.setProperty(KEY, "short");
        String shrt = WorkerPrompt.text();
        System.clearProperty(KEY);
        assertEquals(shrt, WorkerPrompt.text(), "the default prompt is not the short one");
        System.setProperty(KEY, "full");
        assertEquals(ToolDescriptions.Variant.FULL, ToolDescriptions.variant(), "tooldesc=full is no longer selectable");
        System.setProperty(KEY, "shorter");
        assertEquals(ToolDescriptions.Variant.SHORTER, ToolDescriptions.variant());
    }

    @Test
    void fullIsEachToolsOwnTextByteForByte() {
        System.setProperty(KEY, "full");
        String before = WorkerPrompt.text();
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
                        if (manual.contains(s)) {
                            continue;
                        }
                        // a repeat the short manual says once; the words that still say it must be in it
                        var said = com.moddingfromamod.agent.tools.MakeItemTool.SAID_ONCE_IN_THE_MANUAL.entrySet()
                                .stream().filter(c -> "make_item".equals(t.name()) && c.getKey().contains(s)).findFirst();
                        assertTrue(said.isPresent(), v + ": a sentence of " + t.name()
                                + "'s full text is not in its manual: «" + s + "»");
                        assertTrue(manual.contains(said.get().getValue()), "make_item's manual cut «" + s
                                + "» as said once, but no longer says «" + said.get().getValue() + "»");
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
    void everyPartFitsOneReply() {
        // Muse Code cuts any MCP reply at 32,768 bytes and the Claude CLI swaps one over 50,000 characters
        // for a file path; a manual reaches the agent only in parts that each fit under the cap.
        int room = ToolDescriptions.REPLY_CAP_BYTES - ToolDescriptions.bytes(ToolDescriptions.MORE_FIRST) - 400;
        for (McpTool t : tools()) {
            if (!ToolDescriptions.isShortened(t.name())) {
                continue;
            }
            if (t instanceof ToolDescriptions.Sectioned sec) {
                int core = ToolDescriptions.bytes(ToolDescriptions.corePartForDump(t));
                assertTrue(core <= room, t.name() + "'s core (" + core + " bytes) does not fit one reply");
                for (var e : sec.manualSections().entrySet()) {
                    int b = ToolDescriptions.bytes(ToolDescriptions.sectionPartForDump(t, e.getKey(), e.getValue()));
                    assertTrue(b <= room, t.name() + " — " + e.getKey() + " (" + b + " bytes) does not fit one reply");
                }
            } else {
                int b = ToolDescriptions.bytes(ToolDescriptions.manual(t));
                assertTrue(b <= room, t.name() + "'s manual (" + b + " bytes) does not fit one reply; section it");
            }
        }
    }

    @Test
    void makeItemsMenusAreServedUpFront() {
        // A first call is often written before any manual arrives: without the names, make_item guessed icons and
        // effects that do not exist, and a sword wished as the strongest never got attack_damage.
        for (ToolDescriptions.Variant v : List.of(ToolDescriptions.Variant.SHORT, ToolDescriptions.Variant.SHORTER)) {
            McpTool make = WishAgent.buildTools().byName("make_item");
            JsonObject props = ToolDescriptions.servedSchema(make, v).getAsJsonObject("properties");
            String effect = props.getAsJsonObject("effect").get("description").getAsString();
            for (var e : com.moddingfromamod.datapack.ItemCatalogue.load().all()) {
                assertTrue(effect.matches("(?s).*\\b" + java.util.regex.Pattern.quote(e.id()) + "\\b.*"),
                        v + ": the served effect argument does not name " + e.id());
            }
            String keys = props.getAsJsonObject("properties").get("description").getAsString();
            for (var r : com.moddingfromamod.datapack.ItemProperties.rules()) {
                assertTrue(keys.contains(r.key()), v + ": the served properties argument does not name " + r.key());
            }
            assertTrue(keys.contains("attack_damage (1–40)"), v + ": attack_damage is served without its range");
            String shape = props.getAsJsonObject("shape").get("description").getAsString();
            for (String sh : com.moddingfromamod.datapack.ItemCatalogue.SHAPES) {
                assertTrue(shape.contains(sh), v + ": the served shape argument does not name " + sh);
            }
            String icon = props.getAsJsonObject("icon").get("description").getAsString();
            for (String i : List.of("sword", "wand", "machine", "dragon", "cupcake")) {
                assertTrue(icon.contains(i), v + ": the served icon argument does not name " + i);
            }
        }
    }

    @Test
    void everyEffectAndPropertyHasItsSection() {
        System.setProperty(KEY, "short");
        ToolRegistry reg = WishAgent.buildTools();
        ToolDescriptions.Sectioned make = (ToolDescriptions.Sectioned) reg.byName("make_item");
        Map<String, String> sec = make.manualSections();
        for (var e : com.moddingfromamod.datapack.ItemCatalogue.load().all()) {
            assertTrue(sec.containsKey("effect " + e.id()), "make_item has no section for effect " + e.id());
        }
        for (var r : com.moddingfromamod.datapack.ItemProperties.rules()) {
            assertTrue(sec.containsKey("property " + r.key()), "make_item has no section for property " + r.key());
        }
        // and a call that uses them asks for exactly those
        JsonObject args = com.google.gson.JsonParser.parseString("{\"shape\":\"machine\",\"effect\":\"hurt+freeze\","
                + "\"properties\":{\"unbreakable\":true},\"variants\":[{\"base_item\":\"bow\"}]}").getAsJsonObject();
        assertEquals(List.of("shape machine", "effect hurt", "effect freeze", "properties", "property unbreakable", "base_item"),
                make.manualSectionsFor(args));
        ToolDescriptions.Sectioned fx = (ToolDescriptions.Sectioned) reg.byName("apply_effect");
        for (var e : com.moddingfromamod.datapack.EffectCatalogue.load().all()) {
            assertTrue(fx.manualSections().containsKey("effect " + e.id()), "apply_effect has no section for " + e.id());
        }
    }

    @Test
    void theManualComesOnceAndBeforeTheToolActs() {
        System.setProperty(KEY, "short");
        ToolRegistry reg = WishAgent.buildTools();
        McpTool make = reg.byName("make_item");
        McpTool event = reg.byName("stage_event");
        // a plan for an item hands over make_item's CORE; set_rule, named, does not fit beside it in a small budget
        String plan = ToolDescriptions.forPlan("w1", "item", List.of("mcp__wishwatch__set_rule"), reg,
                ToolDescriptions.bytes(ToolDescriptions.corePartForDump(make)) + 10);
        assertTrue(plan.contains("THE MANUAL FOR make_item") && plan.contains(((ToolDescriptions.Sectioned) make).manualCore()),
                "the item plan lacks make_item's core");
        assertTrue(plan.contains("Not enough room in this reply for the manual of set_rule"), "an over-budget manual was not deferred by name");
        assertNull(ToolDescriptions.manualFirst("w1", make), "make_item refused although its core came with the plan");
        // a call that names an effect RUNS, and that effect's part comes with its answer, once
        JsonObject hurt = com.google.gson.JsonParser.parseString("{\"effect\":\"hurt\"}").getAsJsonObject();
        assertNull(ToolDescriptions.manualFirst("w1", make, hurt), "make_item refused for a part although its core was read");
        String after = ToolDescriptions.partsAfterCall("w1", make, hurt, true);
        assertTrue(after.startsWith("MORE OF THE MANUAL: this make_item call RAN") && after.contains("effect hurt")
                && !after.contains(((ToolDescriptions.Sectioned) make).manualCore()), "the effect part is wrong: " + after);
        assertEquals("", ToolDescriptions.partsAfterCall("w1", make, hurt, true), "the effect part was handed over twice");
        // with manualparts=first the call is refused once, with that effect's part, then runs
        System.setProperty(PARTS, "first");
        JsonObject fire = com.google.gson.JsonParser.parseString("{\"effect\":\"ignite\"}").getAsJsonObject();
        assertEquals("", ToolDescriptions.partsAfterCall("w1", make, fire, true), "parts came after under manualparts=first");
        String part = ToolDescriptions.manualFirst("w1", make, fire);
        assertNotNull(part, "make_item ran with effect hurt unread");
        assertTrue(part.startsWith("MANUAL FIRST: make_item did not run") && part.contains("effect ignite")
                && !part.contains(((ToolDescriptions.Sectioned) make).manualCore()), "the effect part is wrong: " + part.substring(0, 200));
        assertNull(ToolDescriptions.manualFirst("w1", make, fire), "the effect part was handed over twice");
        System.clearProperty(PARTS);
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
        assertTrue(!ToolDescriptions.forPlan("w1", "item", List.of(), reg).contains("MANUAL FOR"), "a manual was repeated in one wish");
        assertNotNull(ToolDescriptions.manualFirst("w2", event), "the next wish never got the manual");
        // an unsummarised tool is never refused
        assertNull(ToolDescriptions.manualFirst("w3", reg.byName("give_items")));
    }

    @Test
    void underFullNothingIsHandedOverOrRefused() {
        System.setProperty(KEY, "full");
        ToolRegistry reg = WishAgent.buildTools();
        assertEquals("", ToolDescriptions.forPlan("w", "item", List.of("set_rule"), reg));
        assertNull(ToolDescriptions.manualFirst("w", reg.byName("make_item")));
    }

    @Test
    void theShortPromptOnlyAddsTheManualsLine() {
        System.setProperty(KEY, "full");
        String full = WorkerPrompt.text();
        System.setProperty(KEY, "short");
        String shrt = WorkerPrompt.text();
        assertTrue(shrt.contains("MANUALS:"), "the short prompt does not say how manuals arrive");
        int at = shrt.indexOf(" MANUALS:");
        assertTrue(shrt.contains("MAKE WHAT HE NAMED:"), "the short prompt does not say a summary is not a smaller menu");
        int end = shrt.indexOf("author_datapack can make it.", at) + "author_datapack can make it.".length();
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
