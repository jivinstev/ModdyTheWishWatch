package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ui.PickPage;
import com.moddingfromamod.ui.TuneDialog;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * #452: Guard and "Fights…" for a game mob (a new one, and one already in the world) in the Builder, the Apprentice and
 * the lowering: what a sculpted creature gets, a game mob gets, through {@code modify_mob}.
 */
class GameMobGuardAndFightsTest {

    private static final BuilderTree TREE = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
    private static final Apprentice APPRENTICE = new Apprentice(TREE, Apprentice.english());

    private static BuilderSpec spec(String json) {
        return BuilderSpec.read(JsonParser.parseString(json).getAsJsonObject());
    }

    private static JsonObject modifyMob(BuilderSpec spec) {
        var calls = BuilderLowering.lower(spec, "made_1", LibraryPresets.SHIPPED).stream()
                .filter(c -> c.tool().equals("modify_mob")).toList();
        assertEquals(1, calls.size(), "one modify_mob: " + calls);
        return calls.get(0).args();
    }

    @Test
    @DisplayName("Guard on a new game mob is modify_mob friendly + the guardian base, on the ones this wish made")
    void guardOnANewGameMob() {
        JsonObject m = modifyMob(spec("{\"builder\":1,\"kind\":\"creature\",\"from\":\"mob:minecraft:iron_golem\","
                + "\"size\":2,\"opts\":{\"acts\":\"guard\"}}"));
        assertTrue(m.get("friendly").getAsBoolean());
        assertEquals("guardian", m.get("base").getAsString());
        assertEquals("@made", m.get("target").getAsString());
        assertFalse(m.has("fights"));
    }

    @Test
    @DisplayName("Fights… on a new game mob is modify_mob's fights, never a sculpted creature's apply_effect")
    void fightsOnANewGameMob() {
        BuilderSpec s = spec("{\"builder\":1,\"kind\":\"creature\",\"from\":\"mob:minecraft:wolf\",\"size\":2,"
                + "\"powers\":[\"ability:fights\"],\"opts\":{\"fights\":\"mob:minecraft:zombie\"}}");
        JsonObject m = modifyMob(s);
        assertEquals("minecraft:zombie", m.get("fights").getAsString());
        assertFalse(m.has("friendly"), "a wild wolf that fights stays wild: " + m);
        assertTrue(BuilderLowering.lower(s, "made_1", LibraryPresets.SHIPPED).stream()
                .noneMatch(c -> c.tool().equals("apply_effect")));
        assertTrue(BuilderAllowlist.REVIEWED.problems(s).isEmpty(), BuilderAllowlist.REVIEWED.problems(s).toString());
        assertTrue(MakeFacts.of(s).has(MakeFacts.FIGHTS));
    }

    @Test
    @DisplayName("a game mob takes no other power: a body's powers are a sculpted creature's")
    void noOtherPower() {
        assertThrows(IllegalArgumentException.class, () -> BuilderLowering.lower(spec("{\"builder\":1,\"kind\":"
                + "\"creature\",\"from\":\"mob:minecraft:wolf\",\"size\":2,\"powers\":[\"power:flies\"]}"), "x",
                LibraryPresets.SHIPPED));
    }

    @Test
    @DisplayName("the Builder offers a wolf Fights… (its one move), who it fights, then Guard among how it acts")
    void theBuilderOffersAWolfFightsAndGuard() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("creature");
        assertEquals(BuilderFlow.Step.ABILITIES, f.press("mob:minecraft:wolf").step());
        assertEquals(List.of(BuilderFights.ABILITY), f.page().tiles().stream().map(PickPage.Tile::id).toList());
        f.press(BuilderFights.ABILITY);
        assertEquals(BuilderFlow.Step.FIGHT_WHO, f.press(PickPage.NEXT_ID).step());
        assertEquals(BuilderFlow.Step.TUNE, f.press("mob:minecraft:zombie").step());
        TuneDialog.Choice acts = (TuneDialog.Choice) f.tune().inputs().stream()
                .filter(i -> i instanceof TuneDialog.Choice c && c.key().equals(BuilderActs.SLOT)).findFirst().orElseThrow();
        assertTrue(acts.options().stream().anyMatch(o -> o.id().equals(BuilderActs.GUARD)), acts.options().toString());
        BuilderSpec s = f.spec(Map.of(BuilderActs.SLOT, BuilderActs.GUARD));
        assertEquals(BuilderActs.GUARD, s.opt(BuilderActs.SLOT));
        assertEquals("mob:minecraft:zombie", s.opt(BuilderFights.OPT));
        assertEquals(List.of(BuilderFights.ABILITY), s.powers());
        assertTrue(BuilderAllowlist.REVIEWED.problems(s).isEmpty(), BuilderAllowlist.REVIEWED.problems(s).toString());
        JsonObject m = modifyMob(s);
        assertEquals("guardian", m.get("base").getAsString());
        assertEquals("minecraft:zombie", m.get("fights").getAsString());
        // Back from the moves is the creature page; skipping the move asks no foe
        BuilderFlow g = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        g.press("creature");
        g.press("mob:minecraft:wolf");
        assertEquals(BuilderFlow.Step.TUNE, g.press(PickPage.NEXT_ID).step());
        assertTrue(g.spec(Map.of()).powers().isEmpty());
    }

    @Test
    @DisplayName("a cow cannot fight: no Fights… page, no Guard, and a Guard sent anyway is not kept")
    void aCowNeither() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("creature");
        assertEquals(BuilderFlow.Step.TUNE, f.press("mob:minecraft:cow").step());
        TuneDialog.Choice acts = (TuneDialog.Choice) f.tune().inputs().stream()
                .filter(i -> i instanceof TuneDialog.Choice c && c.key().equals(BuilderActs.SLOT)).findFirst().orElseThrow();
        assertTrue(acts.options().stream().noneMatch(o -> o.id().equals(BuilderActs.GUARD)));
        assertEquals("", f.spec(Map.of(BuilderActs.SLOT, BuilderActs.GUARD)).opt(BuilderActs.SLOT));
    }

    private static BuilderFlow atChangeHow() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("creature");
        List<String> body = f.page().tiles().stream().map(PickPage.Tile::id).toList();
        while (!f.page().tiles().stream().map(PickPage.Tile::id).toList().contains(BuilderInWorld.TILE_ID)) {
            f.press(PickPage.NEXT_ID);   // the creature page's last tile
            assertFalse(f.page().tiles().stream().map(PickPage.Tile::id).toList().equals(body), "no creature-near-me tile");
        }
        assertEquals(BuilderFlow.Step.CHANGE_WHO, f.press(BuilderInWorld.TILE_ID).step());
        assertTrue(f.wantsNearby());
        f.nearbyTo(List.of(new String[] {"nearby:minecraft:iron_golem", "Iron Golem"},
                new String[] {"nearby:wishmob:spikor", "Spikor"}));
        assertEquals(List.of("nearby:minecraft:iron_golem"), f.page().tiles().stream().map(PickPage.Tile::id).toList(),
                "a game mob only: a sculpted creature of his is changed from his own things");
        assertEquals(BuilderFlow.Step.CHANGE_HOW, f.press("nearby:minecraft:iron_golem").step());
        return f;
    }

    @Test
    @DisplayName("a creature already here: picked near him, told to fight, lowered to ONE modify_mob on it by its id")
    void aCreatureAlreadyHereFights() {
        BuilderFlow f = atChangeHow();
        List<String> how = f.page().tiles().stream().map(PickPage.Tile::id).toList();
        assertEquals(List.of("act:guard", BuilderFights.ABILITY, "act:friendly", "act:pet", "act:stays"), how);   // Guard first
        assertEquals(BuilderFlow.Step.FIGHT_WHO, f.press(BuilderFights.ABILITY).step());
        assertEquals(BuilderFlow.Step.CHANGE_HOW, f.press(PickPage.BACK_ID).step());
        f.press(BuilderFights.ABILITY);
        assertEquals(BuilderFlow.Step.TUNE, f.press("mob:minecraft:zombie").step());
        assertTrue(f.tune().inputs().isEmpty(), "nothing to tune: a confirm");
        BuilderSpec s = f.spec(Map.of());
        assertTrue(BuilderInWorld.is(s));
        assertEquals("", s.name(), "it keeps its own name");
        assertTrue(BuilderAllowlist.REVIEWED.problems(s).isEmpty(), BuilderAllowlist.REVIEWED.problems(s).toString());
        String id = "0f5c1a2b-3c4d-4e5f-8a9b-0c1d2e3f4a5b";
        var calls = BuilderLowering.lower(s.withOpt(BuilderInWorld.UUID, id), "x", LibraryPresets.SHIPPED);
        List<String> tools = calls.stream().map(BuilderLowering.Call::tool).toList();
        assertEquals(1, tools.stream().filter("modify_mob"::equals).count(), tools.toString());
        assertTrue(tools.stream().noneMatch(t -> t.equals("run_command") || t.equals("apply_effect")),
                "nothing summoned, nothing sculpted: " + tools);
        JsonObject m = calls.get(tools.indexOf("modify_mob")).args();
        assertEquals("one", m.get("scope").getAsString());
        assertEquals("@uuid:" + id, m.get("target").getAsString());
        assertEquals("minecraft:zombie", m.get("fights").getAsString());
        assertFalse(m.has("friendly"), "a wild golem told to fight stays wild: no hearts");
        assertEquals("Telling the iron golem to fight zombies...", BuilderWords.making(s, false));
        assertEquals("The iron golem will fight zombies now!", BuilderWords.ready(s));
        assertFalse(BuilderMake.keepable(s), "a change of a creature already here is not kept");
        assertTrue(MakeFacts.of(s).has(MakeFacts.FIGHTS));
    }

    @Test
    @DisplayName("a creature already here told to guard is friendly + the guardian base; follow and stay are modify_mob's own")
    void aCreatureAlreadyHereGuards() {
        BuilderFlow f = atChangeHow();
        assertEquals(BuilderFlow.Step.TUNE, f.press("act:guard").step());
        JsonObject m = modifyMob(f.spec(Map.of()));
        assertTrue(m.get("friendly").getAsBoolean());
        assertEquals("guardian", m.get("base").getAsString());
        assertEquals("minecraft:iron_golem", m.get("target").getAsString(), "no id yet: the nearest of its kind");
        BuilderFlow g = atChangeHow();
        g.press("act:pet");
        assertTrue(modifyMob(g.spec(Map.of())).get("follow").getAsBoolean());
        BuilderFlow h = atChangeHow();
        h.press("act:stays");
        assertTrue(modifyMob(h.spec(Map.of())).has("stay"));
    }

    @Test
    @DisplayName("a creature that cannot fight is offered no Guard and no Fights…")
    void aCowAlreadyHere() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("creature");
        while (f.page().tiles().stream().noneMatch(t -> t.id().equals(BuilderInWorld.TILE_ID))) {
            f.press(PickPage.NEXT_ID);
        }
        f.press(BuilderInWorld.TILE_ID);
        f.nearbyTo(List.<String[]>of(new String[] {"nearby:minecraft:cow", "Cow"}));
        f.press("nearby:minecraft:cow");
        assertEquals(List.of("act:friendly", "act:pet", "act:stays"),
                f.page().tiles().stream().map(PickPage.Tile::id).toList());
        assertTrue(f.press("act:guard").say().length() > 0);
    }

    @Test
    @DisplayName("the Apprentice: \"a wolf that fights zombies\" offers a real wolf that fights them; \"guards me\" is Guard")
    void theApprenticeReadsAGameMobsFightAndGuard() {
        Apprentice.Pick wolf = APPRENTICE.match("a wolf that fights zombies").offers().stream()
                .filter(p -> p.form().equals("animal")).findFirst().orElseThrow();
        assertEquals("mob:minecraft:wolf", wolf.first("from"));
        assertEquals("mob:minecraft:zombie", wolf.first(BuilderFights.SLOT));
        BuilderSpec s = ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE, wolf);
        assertEquals(List.of(BuilderFights.ABILITY), s.powers(), wolf + " -> " + Apprentice.filled(TREE, wolf) + " -> " + s.toJson());
        assertEquals("minecraft:zombie", modifyMob(s).get("fights").getAsString());
        Apprentice.Pick guard = APPRENTICE.match("a wolf that guards me").offers().stream()
                .filter(p -> p.form().equals("animal")).findFirst().orElseThrow();
        assertEquals(BuilderActs.GUARD, guard.first(BuilderActs.SLOT));
        assertEquals("guardian", modifyMob(ApprenticeMake.spec(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED, TREE,
                guard)).get("base").getAsString());
        var cow = new Apprentice.Pick("creature", "animal", Map.of("from", List.of("mob:minecraft:cow"),
                BuilderFights.SLOT, List.of("mob:minecraft:zombie")));
        assertFalse(Apprentice.problems(TREE, cow).isEmpty(), "a cow cannot fight");
    }
}
