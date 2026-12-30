package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.moddingfromamod.ui.PickPage;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * "Extra detailed" on a sculpted creature's powers page: the Builder, the Apprentice and a typed change all lower to
 * the call the Magician's agent makes, {@code sculpt_creature} with {@code quality: "high"}, in the same order
 * (plan_wish, sculpt_creature, finish_building); fast, the default, lowers to the call it always did.
 */
class BuilderDetailTest {

    private static final BuilderTree TREE = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
    private static final String CAT = "{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\",\"name\":\"Sparkle\"}";

    private static BuilderSpec spec(String json) {
        return BuilderSpec.read(BuilderSpecTest.j(json));
    }

    private static JsonObject sculpt(BuilderSpec spec) {
        return BuilderLoweringTest.call(BuilderLowering.lower(spec, "sparkle", LibraryPresets.SHIPPED), "sculpt_creature").args();
    }

    @Test
    void detailedLowersToQualityHighInTheAgentsOrder() {
        BuilderSpec detailed = spec("{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\",\"opts\":{\"detail\":\"high\"}}");
        List<BuilderLowering.Call> calls = BuilderLowering.lower(detailed, "mine_1", LibraryPresets.SHIPPED);
        List<String> tools = BuilderLoweringTest.tools(calls);
        assertEquals("plan_wish", tools.get(0));
        assertEquals("sculpt_creature", tools.get(1));
        assertEquals("finish_building", tools.get(tools.size() - 1));
        assertEquals("high", calls.get(1).args().get("quality").getAsString());
    }

    @Test
    void fastIsTheDefaultAndSendsNoQuality() {
        assertFalse(sculpt(spec(CAT)).has("quality"), "a fast make lowers to the very call it did before");
        assertFalse(sculpt(spec("{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\",\"opts\":{\"detail\":\"fast\"}}"))
                .has("quality"));
    }

    @Test
    @DisplayName("the powers page offers Extra detailed, off, last, so no older tile moves; a press keeps it in the spec")
    void thePowersPageOffersExtraDetailed() {
        BuilderFlow f = BuilderFlow.editing(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "sparkle", spec(CAT));
        BuilderFlowTest.toPowers(f);
        assertEquals(BuilderFlow.Step.POWERS, f.step());
        List<PickPage.Tile> tiles = f.powerTiles();
        PickPage.Tile last = tiles.get(tiles.size() - 1);
        assertEquals(BuilderFlow.DETAIL_TILE, last.id());
        assertEquals("Extra detailed", last.label());
        assertFalse(last.selected(), "fast is the default");
        assertEquals("", f.spec(Map.of()).opt(BuilderFlow.DETAIL), "fast is written as nothing");
        f.press(BuilderFlow.DETAIL_TILE);
        assertTrue(f.powerTiles().get(tiles.size() - 1).selected());
        assertEquals("high", f.spec(Map.of()).opt(BuilderFlow.DETAIL));
        f.press(BuilderFlow.DETAIL_TILE);
        assertEquals("", f.spec(Map.of()).opt(BuilderFlow.DETAIL), "a second press takes it off");
    }

    @Test
    void aDetailedCreatureReopensWithItOn() {
        BuilderFlow f = BuilderFlow.editing(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "sparkle",
                spec("{\"builder\":1,\"kind\":\"creature\",\"from\":\"preset:species/cat\",\"opts\":{\"detail\":\"high\"}}"));
        BuilderFlowTest.toPowers(f);
        assertTrue(f.powerTiles().stream().anyMatch(t -> t.id().equals(BuilderFlow.DETAIL_TILE) && t.selected()));
        assertEquals("high", f.spec(Map.of()).opt(BuilderFlow.DETAIL));
    }

    @Test
    void aRealAnimalIsNotOfferedDetail() {
        BuilderTree.Kind creature = TREE.kinds().stream().filter(k -> k.id().equals("creature")).findFirst().orElseThrow();
        for (BuilderTree.Form form : creature.forms()) {
            boolean asks = form.slots().stream().anyMatch(s -> s.id().equals(BuilderFlow.DETAIL));
            assertEquals(form.id().equals("ready"), asks, "Detail on the creature form " + form.id());
        }
    }

    @Test
    void theEditorSetsDetailed() {
        BuilderEdit.Result r = BuilderEdit.apply(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "sparkle", spec(CAT),
                List.of(BuilderEdit.Op.set(BuilderFlow.DETAIL, BuilderFlow.DETAIL_TILE)));
        assertTrue(r.ok(), r.refusal());
        assertEquals("high", r.spec().opt(BuilderFlow.DETAIL));
        assertEquals("Sparkle", r.spec().name(), "the same creature, changed");
        assertEquals("high", sculpt(r.spec()).get("quality").getAsString());
    }

    @Test
    @DisplayName("a typed change: \"make Sparkle more detailed\" sets Detailed, and lowers to quality high")
    void aTypedChangeMakesItDetailed() {
        RewishReader reader = new RewishReader(TREE);
        for (String words : List.of("make Sparkle more detailed", "make sparkle realistic", "make it really detailed")) {
            RewishReader.Answer a = reader.read(words,
                    List.of(new RewishReader.Thing("sparkle", "creature", "Sparkle")), List.of(), "sparkle");
            assertEquals(RewishReader.Intent.EDIT, a.intent(), words + ": " + a);
            assertTrue(a.ops().contains(BuilderEdit.Op.set(BuilderFlow.DETAIL, BuilderFlow.DETAIL_TILE)), words + ": " + a.ops());
            BuilderEdit.Result r = BuilderEdit.apply(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "sparkle", spec(CAT), a.ops());
            assertTrue(r.ok(), r.refusal());
            assertEquals("high", sculpt(r.spec()).get("quality").getAsString(), words);
        }
        assertEquals("more detailed", RewishSay.change(List.of(BuilderEdit.Op.set(BuilderFlow.DETAIL, BuilderFlow.DETAIL_TILE))));
        assertTrue(RewishReader.readsSlot("creature", BuilderFlow.DETAIL));
        assertFalse(RewishReader.readsSlot("building", BuilderFlow.DETAIL));
    }

    @Test
    @DisplayName("the Apprentice: \"a really detailed cat\" makes the cat Detailed; \"a cat\" makes it fast")
    void theApprenticeReadsDetailFromHisWords() {
        Apprentice apprentice = new Apprentice(TREE, Apprentice.english());
        Apprentice.Pick detailed = apprentice.match("a really detailed cat").offers().get(0);
        assertEquals("species/cat", detailed.first("from"));
        assertEquals(BuilderFlow.DETAIL_TILE, detailed.first(BuilderFlow.DETAIL));
        BuilderSpec s = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, detailed);
        assertEquals("high", s.opt(BuilderFlow.DETAIL));
        JsonObject a = sculpt(s);
        assertNotNull(a.get("quality"));
        assertEquals("high", a.get("quality").getAsString());

        Apprentice.Pick plain = apprentice.match("a cat").offers().get(0);
        assertEquals("", plain.first(BuilderFlow.DETAIL));
        assertFalse(sculpt(ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, plain)).has("quality"));
    }
}
