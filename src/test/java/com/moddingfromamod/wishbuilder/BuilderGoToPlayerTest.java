package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.moddingfromamod.agent.PlayerReach;
import com.moddingfromamod.world.MakeView;
import com.moddingfromamod.world.RuleMakes;
import com.moddingfromamod.world.WorldRules;
import org.junit.jupiter.api.Test;

/**
 * Go somewhere to another player: a "Players" page of the players online, a pick that lowers to take_me_to with
 * {@code player}, and a {@code visits_player} make fact a world's {@code player_reach} rule hides when it is not open.
 * The rule itself defaults to open, except on a world that keeps a wish on his own base.
 */
class BuilderGoToPlayerTest {

    private static WorldRules rules(String json) {
        return WorldRules.parse("{\"store\":\"world-rules\",\"v\":1,\"world\":\"t\",\"rules\":[" + json + "]}", "t").rules();
    }

    private static BuilderSpec go(String from) {
        return BuilderSpec.read(com.google.gson.JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"go_to\",\"from\":\"" + from + "\"}").getAsJsonObject());
    }

    @Test
    void playerReachIsOpenUnlessTheWorldKeepsAWishOnHisBase() {
        assertEquals(PlayerReach.Mode.OPEN, rules("").playerReach());
        assertEquals(PlayerReach.Mode.OPEN, WorldRules.ALLOW_ALL.playerReach());
        assertEquals(PlayerReach.Mode.OFF, WorldRules.CLOSED.playerReach());
        assertEquals(PlayerReach.Mode.OFF,
                rules("{\"id\":\"r\",\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}").playerReach());
    }

    @Test
    void thePlayersPageListsWhoIsOnAndLowersToAVisit() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        assertTrue(f.page().tiles().stream().anyMatch(t -> t.id().equals(BuilderGoTo.PLAYERS_ID)));
        f.playersTo(List.of("Sam", "Ava"));
        f.press(BuilderGoTo.PLAYERS_ID);
        assertEquals(BuilderFlow.Step.GO_PLAYERS, f.step());
        assertEquals(List.of("Sam", "Ava"), f.page().tiles().stream().map(t -> t.label()).toList());
        f.press("player:Sam");
        BuilderSpec spec = f.spec(Map.of());
        assertTrue(BuilderAllowlist.REVIEWED.problems(spec).isEmpty(), BuilderAllowlist.REVIEWED.problems(spec).toString());
        assertEquals(Map.of("player", "Sam"), BuilderGoTo.args(spec.from()));
        assertTrue(MakeFacts.of(spec).tags().contains(MakeFacts.VISITS_PLAYER));
    }

    @Test
    void nobodyElseOnIsATileThatMakesNothing() {
        BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        f.press("go_to");
        f.playersTo(List.of());
        f.press(BuilderGoTo.PLAYERS_ID);
        assertEquals(List.of(BuilderFlow.NOBODY_ID), f.page().tiles().stream().map(t -> t.id()).toList());
        f.press(BuilderFlow.NOBODY_ID);
        assertEquals(BuilderFlow.Step.GO_PLAYERS, f.step());
    }

    @Test
    void aWorldWhosePlayerReachIsNotOpenHidesAVisit() {
        var visit = MakeFacts.of(go("player:Sam"));
        assertEquals(MakeView.ALLOWED, RuleMakes.view(rules(""), visit));
        assertEquals(MakeView.HIDDEN, RuleMakes.view(
                rules("{\"id\":\"r\",\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}"), visit));
        assertEquals(MakeView.HIDDEN, RuleMakes.view(WorldRules.CLOSED, visit));
        assertTrue(RuleMakes.hidesAny(rules("{\"id\":\"r\",\"type\":\"player_reach\",\"params\":{\"mode\":\"off\"}}")));
        assertFalse(RuleMakes.hidesAny(rules("")));
    }
}
