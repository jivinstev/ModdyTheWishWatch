package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.moddingfromamod.world.MakeView;
import com.moddingfromamod.world.RuleMakes;
import com.moddingfromamod.world.WorldRules;
import org.junit.jupiter.api.Test;

/**
 * #446: Go somewhere to a creature near him: a "Creatures near me" page of the kinds near him, nearest first, a pick
 * that lowers to take_me_to with {@code creature: "nearby:<kind>"}, and the Apprentice's typed words to its name.
 */
class BuilderGoToCreaturesTest {

    private static BuilderSpec go(String from) {
        return BuilderSpec.read(com.google.gson.JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"" + from + "\"}").getAsJsonObject());
    }

    @Test
    void thePageListsTheKindsNearHimAndLowersToTakeMeToCreature() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderGoTo.CREATURES_ID)));
        f.nearbyTo(List.of(new String[] {"nearby:witherstormmod:wither_storm", "Wither Storm"},
                new String[] {"nearby:minecraft:ghast", "Ghast"}));
        f.press(BuilderGoTo.CREATURES_ID);
        assertEquals(BuilderFlow.Step.GO_CREATURES, f.step());
        assertEquals(List.of("Wither Storm", "Ghast"), f.page().tiles().stream().map(t -> t.label()).toList(),
                "nearest first, in the game's own words for another mod's creature");
        f.press("nearby:witherstormmod:wither_storm");
        BuilderSpec spec = f.spec(Map.of());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), BuilderAllowlist.REVIEWED.problems(spec).toString());
        assertEquals(Map.of("creature", "nearby:witherstormmod:wither_storm"), BuilderGoTo.args(spec.from()));
        assertTrue(MakeFacts.of(spec).tags().containsAll(List.of(MakeFacts.TRAVELS, MakeFacts.HARMLESS)));
        assertEquals("the wither storm", BuilderGoTo.said(spec.from()));
    }

    @Test
    void noCreaturesNearIsATileThatMakesNothing() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        f.nearbyTo(List.of());
        f.press(BuilderGoTo.CREATURES_ID);
        assertEquals(List.of(BuilderFlow.NO_CREATURES_ID), f.page().tiles().stream().map(t -> t.id()).toList());
        f.press(BuilderFlow.NO_CREATURES_ID);
        assertEquals(BuilderFlow.Step.GO_CREATURES, f.step());
        // and a kind that is not on the page is refused
        f.press("nearby:minecraft:ghast");
        assertEquals(BuilderFlow.Step.GO_CREATURES, f.step());
    }

    @Test
    void aWorldThatKeepsAWishOnHisBaseHidesIt() {
        var visit = MakeFacts.of(go("nearby:minecraft:ghast"));
        assertEquals(MakeView.ALLOWED, RuleMakes.view(WorldRules.ALLOW_ALL, visit));
        assertEquals(MakeView.HIDDEN, RuleMakes.view(WorldRules.CLOSED, visit));
    }

    @Test
    void theApprenticesWordsNameTheCreature() {
        assertEquals("wither storm", ApprenticeVisit.placeTarget("take me to the wither storm"));
        assertEquals("frostmaw", ApprenticeVisit.placeTarget("moddy tp me to the frostmaw please"));
        assertTrue(ApprenticeVisit.names("wither storm", "Wither Storm"));
        assertTrue(ApprenticeVisit.names("ghast", "ghast"));
        // "my" is still his own things
        assertEquals("dragon", ApprenticeVisit.target("take me to my dragon"));
        assertEquals(null, ApprenticeVisit.placeTarget("take me to my dragon"));
    }

    @Test
    void aNearbyPickIsACatalogueId() {
        assertEquals(null, Catalogue.problem("nearby:minecraft:ghast"));
        assertEquals("minecraft:ghast", BuilderGoTo.nearby("nearby:minecraft:ghast"));
        assertTrue(BuilderGoTo.offered("nearby:minecraft:ghast"));
        assertEquals("Wither storm", BuilderGoTo.label("nearby:witherstormmod:wither_storm"));
    }
}
