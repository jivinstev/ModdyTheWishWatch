package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/**
 * <b>"Extra detailed" never drops a choice without a word.</b> Every slot of a sculpted creature's form has a row in
 * {@link DetailedSlots}; an OFF row has words, and the tile shows them; an OFF slot is not in a detailed make's spec
 * (so nothing is sent for the maker to drop); a Builder body made detailed is detailed; a vehicle is offered no
 * detail.
 */
class DetailedSlotsTest {

    static final BuilderTree TREE = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);

    static BuilderTree.Form form() {
        String[] k = DetailedSlots.FORM.split("/");
        for (BuilderTree.Kind kind : TREE.kinds()) {
            if (kind.id().equals(k[0])) {
                return kind.form(k[1]);
            }
        }
        throw new AssertionError("no form " + DetailedSlots.FORM);
    }

    @Test
    void everySlotOfTheCreatureFormHasOneRowAndOffRowsSayWhy() {
        TreeSet<String> slots = new TreeSet<>();
        form().slots().forEach(s -> slots.add(s.id()));
        assertTrue(slots.contains(BuilderFlow.DETAIL), "the form offers detail");
        List<String> wrong = new ArrayList<>();
        for (String s : slots) {
            if (!DetailedSlots.ROWS.containsKey(s)) {
                wrong.add(s + ": a slot with no row: say what a detailed creature does with it (DetailedSlots)");
            }
        }
        DetailedSlots.ROWS.forEach((s, r) -> {
            if (!slots.contains(s)) {
                wrong.add(s + ": a row for a slot that is gone");
            }
            if (r.answer() == DetailedSlots.Answer.OFF && r.words().isBlank()) {
                wrong.add(s + ": OFF with no words for the child");
            }
        });
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }

    @Test
    void theTileSaysWhatItLeavesAsItIs() {
        String all = String.join(" ", DetailedSlots.tileLines(true)).toLowerCase(java.util.Locale.ROOT);
        String plain = String.join(" ", DetailedSlots.tileLines(false)).toLowerCase(java.util.Locale.ROOT);
        DetailedSlots.ROWS.forEach((s, r) -> {
            if (r.answer() == DetailedSlots.Answer.OFF) {
                assertTrue(all.contains(r.words().toLowerCase(java.util.Locale.ROOT)), s + ": the tile does not say " + r.words());
                if (!s.equals("parts")) {
                    assertTrue(plain.contains(r.words().toLowerCase(java.util.Locale.ROOT)), s + ": the tile does not say " + r.words());
                }
            }
        });
        assertFalse(plain.contains(DetailedSlots.PARTS_WORDS.toLowerCase(java.util.Locale.ROOT)), "no parts, no parts line");
    }

    /** A Builder body the form offers that is not a vehicle (a bear where there is one). */
    static String body() {
        List<String> ids = new ArrayList<>();
        form().slots().stream().filter(s -> s.id().equals("from")).findFirst().orElseThrow()
                .entries().forEach(e -> ids.add(e.id()));
        return ids.stream().filter(i -> i.endsWith("bodies/bear")).findFirst()
                .orElseThrow(() -> new AssertionError("no bear body in " + ids));
    }

    /** A make of the form with every slot's first entry picked, detailed or not. */
    static BuilderSpec make(String body, boolean detailed) {
        Map<String, List<String>> picks = new LinkedHashMap<>();
        for (BuilderTree.Slot s : form().slots()) {
            if (s.id().equals("from")) {
                picks.put("from", List.of(body));
            } else if (s.id().equals(BuilderFlow.DETAIL)) {
                if (detailed) {
                    picks.put(s.id(), List.of(BuilderFlow.DETAIL_TILE));
                }
            } else if (!s.entries().isEmpty() && s.id().matches("parts|scheme|mobsize")) {
                picks.put(s.id(), List.of(s.entries().get(s.entries().size() - 1).id()));
            }
        }
        return ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE,
                new Apprentice.Pick("creature", "ready", picks));
    }

    @Test
    void anOffSlotIsNotInADetailedMakesSpec() {
        BuilderSpec fast = make(body(), false);
        BuilderSpec high = make(body(), true);
        assertEquals(BuilderFlow.HIGH, high.opt(BuilderFlow.DETAIL), "the Apprentice's detailed bear is detailed: " + high);
        assertFalse(BuilderParts.chosen(fast).isEmpty() || fast.scheme().isEmpty() || fast.opt("mobsize").isEmpty(),
                "the fast make takes parts, a scheme and a size (else this test proves nothing): " + fast);
        assertTrue(BuilderParts.chosen(high).isEmpty(), "parts are OFF: " + high);
        assertTrue(high.scheme().isEmpty(), "colours are OFF: " + high);
        assertTrue(high.opt("mobsize").isEmpty(), "size is OFF: " + high);
        assertEquals(2, high.size(), "its own size step too: " + high);
    }

    @Test
    void aBuilderBodyMadeDetailedIsDetailed() {
        JsonObject a = BuilderLoweringTest.call(BuilderLowering.lower(make(body(), true), "bear_1",
                LibraryPresets.SHIPPED), "sculpt_creature").args();
        assertEquals("high", a.get("quality").getAsString(), "a detailed Builder body must ask for detail");
    }

    @Test
    void aVehicleIsOfferedNoDetail() {
        for (String body : List.of("truck", "boat", "plane")) {
            BuilderFlow f = BuilderFlow.editing(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "v_1",
                    BuilderSpec.read(BuilderSpecTest.j("{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:bodies/" + body + "\"}")));
            assertFalse(f.detailed(), body + " is a vehicle: no Extra detailed");
        }
        BuilderFlow bear = BuilderFlow.editing(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "b_1",
                BuilderSpec.read(BuilderSpecTest.j("{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:bodies/bear\"}")));
        assertTrue(bear.detailed(), "a bear body is offered detail");
    }
}
