package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.moddingfromamod.ui.PickPage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** #3043 A7: Go somewhere → "My things" → one of his buildings → take_me_to it. */
class BuilderGoToMineTest {

    @AfterEach
    void forget() {
        BuilderGoTo.ownNames(null);
    }

    private static BuilderFlow atWhere() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        assertEquals(BuilderFlow.Step.GO_WHERE, f.step());
        return f;
    }

    @Test
    void myThingsLeadsToHisBuildingsAndATripToOne() {
        BuilderGoTo.ownNames(id -> id.equals("b_castle") ? "Castle" : null);
        BuilderFlow f = atWhere();
        assertEquals(BuilderGoTo.MINE_ID, f.page().tiles().get(0).id(), "My things comes first");
        assertTrue(f.wantsMine());
        f.mineTo(List.of(new String[] {"b_castle", "Castle"}, new String[] {"b_tower", "Big Tower"}));
        assertFalse(f.wantsMine());
        f.press(BuilderGoTo.MINE_ID);
        assertEquals(BuilderFlow.Step.GO_MINE, f.step());
        assertEquals(List.of("My Castle", "My Big Tower"), f.page().tiles().stream().map(PickPage.Tile::label).toList());
        f.press("own:b_castle");
        assertEquals(BuilderFlow.Step.TUNE, f.step());
        BuilderSpec spec = f.spec(Map.of());
        assertEquals("own:b_castle", spec.from());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), "" + BuilderAllowlist.REVIEWED.problems(spec));
        String calls = BuilderLowering.lower(spec, "g_1", LibraryPresets.SHIPPED).toString();
        assertTrue(calls.contains("take_me_to") && calls.contains("\"what\":\"b_castle\""), calls);
        assertEquals("My Castle", BuilderGoTo.label(spec.from()));
        assertTrue(MakeFacts.of(spec).tags().contains(MakeFacts.HARMLESS));
        assertFalse(MakeFacts.of(spec).tags().contains(MakeFacts.TRAVELS), "his own thing is on his own base");
    }

    @Test
    void nothingBuiltYetMakesNothing() {
        BuilderFlow f = atWhere();
        f.mineTo(List.of());
        f.press(BuilderGoTo.MINE_ID);
        assertEquals(1, f.page().tiles().size());
        assertFalse(f.press(f.page().tiles().get(0).id()).say().isEmpty(), "the 'nothing built yet' tile makes nothing");
        assertEquals(BuilderFlow.Step.GO_MINE, f.step());
        f.press("own:b_not_his");
        assertEquals(BuilderFlow.Step.GO_MINE, f.step(), "a building not on his list is refused");
    }

    @Test
    void walkedWithNoPlayerTheStandInIsAHarmlessTrip() {
        BuilderFlow f = atWhere();
        f.press(BuilderGoTo.MINE_ID);
        assertEquals(List.of(BuilderGoTo.ANY_OWN), f.page().tiles().stream().map(PickPage.Tile::id).toList());
        f.press(BuilderGoTo.ANY_OWN);
        assertEquals(BuilderFlow.Step.TUNE, f.step());
        assertFalse(MakeFacts.of(f.spec(Map.of())).tags().contains(MakeFacts.TRAVELS));
    }
}
