package com.moddingfromamod.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** The "fights" order's rules (#445): what is an order, never a player, and nothing while it arrives. */
class FightOrderTest {

    private static final Set<String> FIGHTER = Set.of(FightOrder.FIGHTER_TAG, "wolfy");

    @Test
    void aZeroKillHitByACreatureOnAFighterIsAnOrder() {
        assertEquals(FightOrder.Answer.AIM,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, true, false, FIGHTER, false));
    }

    @Test
    void aRealHitIsNeverCaught() {
        // any damage at all, another type, no creature behind it, or a creature not told to fight: vanilla's
        assertEquals(FightOrder.Answer.NOT_AN_ORDER,
                FightOrder.decide(0.5f, FightOrder.ORDER_DAMAGE, true, false, FIGHTER, false));
        assertEquals(FightOrder.Answer.NOT_AN_ORDER,
                FightOrder.decide(0f, "minecraft:mob_attack", true, false, FIGHTER, false));
        assertEquals(FightOrder.Answer.NOT_AN_ORDER,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, false, false, FIGHTER, false));
        assertEquals(FightOrder.Answer.NOT_AN_ORDER,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, true, false, Set.of("wolfy"), false));
    }

    @Test
    void neverSetOnAPlayer() {
        assertEquals(FightOrder.Answer.NEVER_A_PLAYER,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, true, true, FIGHTER, false));
    }

    @Test
    void aCreatureStillArrivingWaits() {
        // hidden by SummonWatch (its tag), or held with no AI by RigAssembly: the attack starts after the arrival
        Set<String> hidden = Set.of(FightOrder.FIGHTER_TAG, FightOrder.ARRIVING_TAG);
        assertEquals(FightOrder.Answer.WAIT,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, true, false, hidden, false));
        assertEquals(FightOrder.Answer.WAIT,
                FightOrder.decide(0f, FightOrder.ORDER_DAMAGE, true, false, FIGHTER, true));
    }

    @Test
    void theArrivingTagIsTheOneSummonWatchPutsOn() {
        assertEquals(com.moddingfromamod.wish.reveal.SummonWatch.HIDDEN_TAG, FightOrder.ARRIVING_TAG);
    }

    @Test
    void theCueIsForANewOrderNotForEveryReAim() {
        assertTrue(FightOrder.cue(false, -1, 100), "the first order cues");
        assertFalse(FightOrder.cue(true, -1, 100), "already going for it: no cue");
        assertFalse(FightOrder.cue(false, 100, 100 + FightOrder.CUE_GAP_TICKS - 1), "a new foe too soon: no cue");
        assertTrue(FightOrder.cue(false, 100, 100 + FightOrder.CUE_GAP_TICKS), "a new foe later: a cue");
    }
}
