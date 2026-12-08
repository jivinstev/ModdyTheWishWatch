package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.moddingfromamod.world.MakeView;
import com.moddingfromamod.world.RuleMakes;
import com.moddingfromamod.world.WorldRules;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * #401: Go somewhere reaches an installed mod's structures and dimensions (on a "Places from mods" page of their own,
 * offered where a world offers the game's own places and dimensions) and his creatures on "My things"; each pick's make
 * facts say where it goes, so a world's rules hide what would break them, and each lowers to one take_me_to call.
 */
class BuilderGoToModsTest {

    private static final BuilderGoTo.Place TEMPLE = new BuilderGoTo.Place("structure:gtmod:sky_temple", "Sky temple",
            "minecraft:overworld");
    private static final BuilderGoTo.Place KEEP = new BuilderGoTo.Place("structure:gtmod:ember_keep", "Ember keep",
            "minecraft:the_nether");
    private static final BuilderGoTo.Place DREAM = new BuilderGoTo.Place("dimension:gtmod:dreamland", "Dreamland",
            "gtmod:dreamland");

    @BeforeEach
    void install() {
        BuilderGoTo.installed(() -> List.of(TEMPLE, KEEP, DREAM));
    }

    @AfterEach
    void back() {
        BuilderGoTo.installed(null);
    }

    private static BuilderSpec go(String from) {
        return BuilderSpec.read(com.google.gson.JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"" + from + "\"}").getAsJsonObject());
    }

    @Test
    void theModsPlacesAreAPageOfTheirOwn() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderGoTo.MODS_ID)));
        f.press(BuilderGoTo.MODS_ID);
        assertEquals(BuilderFlow.Step.GO_MODS, f.step());
        assertEquals(List.of(TEMPLE.id(), KEEP.id(), DREAM.id()), f.page().tiles().stream().map(t -> t.id()).toList());
        f.press(KEEP.id());
        assertEquals(BuilderFlow.Step.TUNE, f.step());
        BuilderSpec spec = f.spec(Map.of());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), BuilderAllowlist.REVIEWED.problems(spec).toString());
    }

    @Test
    void noModPlacesNoTile() {
        BuilderGoTo.installed(null);
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        assertFalse(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderGoTo.MODS_ID)));
        assertFalse(BuilderAllowlist.REVIEWED.problems(go(TEMPLE.id())).isEmpty());   // not installed: refused
    }

    @Test
    void eachLowersToOneTripAndSaysWhereItGoes() {
        assertEquals(Map.of("structure", "gtmod:sky_temple"), BuilderGoTo.args(TEMPLE.id()));
        assertEquals(Map.of("dimension", "gtmod:dreamland"), BuilderGoTo.args(DREAM.id()));
        assertEquals(Map.of("creature", "1234"), BuilderGoTo.args("own:creature:1234"));
        assertEquals("sky temple", BuilderGoTo.said(TEMPLE.id()));
        assertEquals(List.of("harmless", "travels"), MakeFacts.of(go(TEMPLE.id())).tags().stream()
                .filter(t -> List.of("harmless", "travels", "other_dimension").contains(t)).toList());
        assertTrue(MakeFacts.of(go(KEEP.id())).tags().contains(MakeFacts.OTHER_DIMENSION));
        assertTrue(MakeFacts.of(go(DREAM.id())).tags().contains(MakeFacts.OTHER_DIMENSION));
        assertFalse(MakeFacts.of(go("own:creature:1234")).tags().contains(MakeFacts.TRAVELS));
    }

    @Test
    void closedRulesHideTheModsPlacesAndKeepHisCreatures() {
        assertEquals(MakeView.HIDDEN, RuleMakes.view(WorldRules.CLOSED, MakeFacts.of(go(TEMPLE.id()))));
        assertEquals(MakeView.HIDDEN, RuleMakes.view(WorldRules.CLOSED, MakeFacts.of(go(DREAM.id()))));
        assertEquals(MakeView.ALLOWED, RuleMakes.view(WorldRules.CLOSED, MakeFacts.of(go("own:creature:1234"))));
    }

    @Test
    void hisCreaturesOnMyThings() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        f.mineTo(List.<String[]>of(new String[] {"b_1", "Castle"}, new String[] {"creature:1234", "Fire Pup"}));
        f.press(BuilderGoTo.MINE_ID);
        assertEquals(List.of("My Castle", "My Fire Pup"), f.page().tiles().stream().map(t -> t.label()).toList());
        assertEquals("minecraft:lead", f.page().tiles().get(1).item());
        f.press("own:creature:1234");
        assertTrue(BuilderAllowlist.REVIEWED.problems(f.spec(Map.of())).isEmpty());
    }

    @Test
    void myThingsIsOnePageNewestFirst() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        java.util.List<String[]> many = new java.util.ArrayList<>();
        for (int i = 0; i < 60; i++) {
            many.add(new String[] {"b_" + i, "Hut " + i});
        }
        f.mineTo(many);
        f.press(BuilderGoTo.MINE_ID);
        var tiles = f.page().tiles();   // a page of more than MAX_TILES throws
        assertEquals(com.moddingfromamod.ui.PickPage.MAX_TILES, tiles.size());
        assertEquals("My Hut 0", tiles.get(0).label());
    }
}
