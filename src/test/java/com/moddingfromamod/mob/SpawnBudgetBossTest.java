package com.moddingfromamod.mob;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.wishbuilder.BuilderEvents;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/** #379: a mod's boss is a boss when the game says so, and an event may drop one (the budget brings one). */
class SpawnBudgetBossTest {

    @AfterEach
    void back() {
        SpawnBudget.useGameBoss(null);
    }

    @Test
    void aModsBossIsABossWhenTheGameSaysSo() {
        assertEquals(SpawnBudget.Kind.VANILLA, SpawnBudget.classify("gtmod:titan", true), "off the game: ordinary");
        SpawnBudget.useGameBoss(id -> id.equals("gtmod:titan"));
        assertEquals(SpawnBudget.Kind.BOSS, SpawnBudget.classify("gtmod:titan", true));
        assertEquals(1, SpawnBudget.perWish(SpawnBudget.Kind.BOSS));
        assertEquals(SpawnBudget.Kind.VANILLA, SpawnBudget.classify("gtmod:sprite", true));
        assertEquals(null, SpawnBudget.classify("gtmod:titan", false), "a thing that is not a mob is never counted");
        assertEquals(SpawnBudget.Kind.BOSS, SpawnBudget.classify("minecraft:warden", true), "the vanilla list still holds");
    }

    @Test
    void anEventMayDropABossAndItsTileSaysSo() {
        assertTrue(BuilderEvents.boss("minecraft:wither"));
        assertFalse(BuilderEvents.boss("minecraft:pig"));
        assertTrue(BuilderEvents.found("minecraft:warden") != null, "a boss is offered on an event page now");
    }
}
