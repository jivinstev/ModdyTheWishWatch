package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import com.moddingfromamod.ui.PickPage;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * #445: "Fights ___" in the Builder (the page after the special moves), the Apprentice's typed words for it on a new
 * creature, and the typed change on one of his own ("make Sparkle fight the zombies").
 */
class BuilderFightsTest {

    private static final BuilderTree TREE = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
    private static final Apprentice APPRENTICE = new Apprentice(TREE, Apprentice.english());

    private static BuilderFlow atMoves() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("creature");
        f.press("species/cat");
        f.press(PickPage.NEXT_ID);
        f.press(PickPage.NEXT_ID);
        assertEquals(BuilderFlow.Step.ABILITIES, f.step());
        return f;
    }

    private static String fights(BuilderSpec spec) {
        var calls = BuilderLowering.lower(spec, "cat_1", LibraryPresets.SHIPPED).stream()
                .filter(c -> c.tool().equals("apply_effect") && c.args().get("effect").getAsString().equals("fights")).toList();
        assertEquals(1, calls.size(), "one fights ability: " + calls);
        return calls.get(0).args().getAsJsonObject("params").get("FIGHTS").getAsString();
    }

    @Test
    @DisplayName("Fights… asks who it fights: Monsters and the animals and monsters, and that is what it fights")
    void theBuilderAsksWhoItFights() {
        BuilderFlow f = atMoves();
        assertTrue(f.press(BuilderFights.ABILITY).say().isEmpty());
        f.press(PickPage.NEXT_ID);
        assertEquals(BuilderFlow.Step.FIGHT_WHO, f.step());
        PickPage page = f.page();
        assertEquals(BuilderFights.TITLE, page.title());
        List<String> ids = page.tiles().stream().map(PickPage.Tile::id).toList();
        assertEquals(BuilderFights.MONSTERS, ids.get(0), "Monsters first: " + ids);
        assertTrue(ids.contains("mob:minecraft:zombie") && ids.contains("mob:minecraft:pig"), ids.toString());
        assertTrue(f.press("player").say().length() > 0, "nothing off the page");
        assertEquals(BuilderFlow.Step.TUNE, f.press("mob:minecraft:zombie").step());
        BuilderSpec spec = f.spec(Map.of());
        assertEquals("mob:minecraft:zombie", spec.opt(BuilderFights.OPT));
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), BuilderAllowlist.REVIEWED.problems(spec).toString());
        assertEquals("minecraft:zombie", fights(spec));
    }

    @Test
    @DisplayName("Back from who it fights is the special moves; taking Fights… off forgets the foe")
    void backAndOff() {
        BuilderFlow f = atMoves();
        f.press(BuilderFights.ABILITY);
        f.press(PickPage.NEXT_ID);
        assertEquals(BuilderFlow.Step.ABILITIES, f.press(PickPage.BACK_ID).step());
        f.press(BuilderFights.ABILITY);   // off
        assertEquals(BuilderFlow.Step.TUNE, f.press(PickPage.NEXT_ID).step(), "no foe to ask without the move");
        assertEquals("", f.spec(Map.of()).opt(BuilderFights.OPT));
    }

    @Test
    @DisplayName("a spec with Fights… and no foe (an older make) fights monsters")
    void unnamedIsMonsters() {
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\","
                + "\"from\":\"preset:species/cat\",\"size\":2,\"name\":\"Mover\",\"powers\":[\"ability:fights\"]}").getAsJsonObject());
        assertEquals("monsters", fights(spec));
    }

    @Test
    @DisplayName("typed: \"a cat that fights zombies\" is a cat with Fights… zombies; \"a cat that fights\" fights monsters")
    void theApprenticeReadsWhoItFights() {
        Apprentice.Pick p = APPRENTICE.match("a cat that fights zombies").offers().get(0);
        BuilderSpec spec = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, p);
        assertEquals(BuilderSpec.Kind.CREATURE, spec.kind(), p.picks().toString());
        assertTrue(spec.powers().contains(BuilderFights.ABILITY), p.picks().toString());
        assertEquals("mob:minecraft:zombie", spec.opt(BuilderFights.OPT), p.picks().toString());
        assertEquals("cat", Catalogue.bare(spec.from()).replace("species/", ""), "the cat is the body, never the zombie");

        Apprentice.Pick q = APPRENTICE.match("a wolf that attacks pigs").offers().get(0);
        BuilderSpec s2 = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, q);
        assertEquals("mob:minecraft:pig", s2.opt(BuilderFights.OPT), q.picks().toString());

        Apprentice.Pick r = APPRENTICE.match("a dragon that fights monsters").offers().get(0);
        BuilderSpec s3 = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, r);
        assertTrue(s3.powers().contains(BuilderFights.ABILITY), r.picks().toString());
        assertEquals(BuilderFights.MONSTERS, s3.opt(BuilderFights.OPT), r.picks().toString());
    }

    @Test
    @DisplayName("typed change: \"make Sparkle fight the zombies\" is a SURE edit, and the editor turns Fights… on")
    void aTypedChangeOnHisCreature() {
        RewishReader reader = new RewishReader(TREE);
        RewishReader.Answer a = reader.read("make Sparkle fight the zombies",
                List.of(new RewishReader.Thing("sparkle", "creature", "Sparkle")), List.of(), "sparkle");
        assertEquals(RewishReader.Intent.EDIT, a.intent(), a.toString());
        assertEquals(RewishReader.Band.SURE, a.band(), a.toString());
        assertTrue(a.ops().contains(BuilderEdit.Op.set(BuilderFights.SLOT, "mob:minecraft:zombie")), a.ops().toString());

        BuilderSpec cat = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\","
                + "\"from\":\"preset:species/cat\",\"size\":2,\"name\":\"Sparkle\"}").getAsJsonObject());
        BuilderEdit.Result r = BuilderEdit.apply(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "sparkle", cat, a.ops());
        assertTrue(r.ok(), r.refusal());
        assertTrue(r.spec().powers().contains(BuilderFights.ABILITY), r.spec().powers().toString());
        assertEquals("minecraft:zombie", fights(r.spec()));
        assertEquals("Sparkle", r.spec().name(), "it is the same creature, changed");
    }

    @Test
    @DisplayName("a real mob keeps nothing to change, so its fight is not the editor's: it says why")
    void aRealMobIsNotTheEditors() {
        BuilderSpec golem = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\","
                + "\"from\":\"mob:minecraft:iron_golem\",\"size\":2,\"name\":\"Golem\"}").getAsJsonObject());
        BuilderEdit.Result r = BuilderEdit.apply(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, "golem", golem,
                List.of(BuilderEdit.Op.set(BuilderFights.SLOT, "mob:minecraft:zombie")));
        assertFalse(r.ok());
        assertNotNull(r.refusal());
        assertTrue(r.refusal().contains("keeps nothing"), r.refusal());
    }

    @Test
    void foeParams() {
        assertEquals("monsters", BuilderFights.param(""));
        assertEquals("monsters", BuilderFights.param(BuilderFights.MONSTERS));
        assertEquals("witherstormmod:wither_storm", BuilderFights.param("mob:witherstormmod:wither_storm"));
        assertTrue(BuilderFights.words(List.of("zombies")).contains("fights zombies"));
        assertFalse(BuilderFights.words(List.of("zombies")).contains("zombies"), "never the bare noun");
    }
}
