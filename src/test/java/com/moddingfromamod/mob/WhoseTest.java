package com.moddingfromamod.mob;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** #452: whose a creature is, for the guardrails (never another player's pet or creature, as fighter or as foe). */
class WhoseTest {

    static final String ME = "11111111-2222-4333-8444-555555555555";
    static final String HIM = "99999999-8888-4777-8666-555555555555";

    @Test
    void nobodysIsAnyonesToAsk() {
        assertFalse(Whose.another("", "", "", Set.of("wishmob"), ME));
        assertFalse(Whose.another(null, null, null, null, ME));
    }

    @Test
    void hisOwnIsHis() {
        assertFalse(Whose.another(ME, "", "", Set.of(), ME));
        assertFalse(Whose.another("", ME, "", Set.of(), ME));
        assertFalse(Whose.another("", "", ME, Set.of(CreatureMatch.spawnerTag(ME)), ME));
    }

    @Test
    void anotherPlayersPetTamedOrMadeIsNot() {
        assertTrue(Whose.another(HIM, "", "", Set.of(), ME), "a wish made it his pet");
        assertTrue(Whose.another("", HIM, "", Set.of(), ME), "he tamed it");
        assertTrue(Whose.another("", "", HIM, Set.of(), ME), "a sculpted creature from his design");
        assertTrue(Whose.another("", "", "", Set.of(CreatureMatch.spawnerTag(HIM)), ME), "a wish spawned it for him (his Goliath)");
    }

    @Test
    void aWorldsOwnChampionIsNobodys() {
        String world = com.moddingfromamod.world.WorldOwners.of("arena").toString();
        assertFalse(Whose.another("", "", world, Set.of(), ME));
    }

    @Test
    void withNobodyAskingAnyOwnerIsAnothers() {
        assertTrue(Whose.another(HIM, "", "", Set.of(), null), "the fights hook: is it anybody's at all");
    }
}
