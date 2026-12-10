package com.moddingfromamod.datapack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

/** Whom "fights" goes for (#445): a kind, one of his creatures, or monsters, and never a player. */
class FightFoesTest {

    private static final Map<String, String> KINDS = Map.of("zombie", "minecraft:zombie", "zombies", "minecraft:zombie",
            "frostmaw", "mowziesmobs:frostmaw", "witherstormmod:wither_storm", "witherstormmod:wither_storm",
            "player", "minecraft:player");
    private static final Function<String, String> MOB = KINDS::get;
    private static final Function<String, String> SPECIES = w -> w.equals("spikor") ? "Spikor" : null;
    private static final Function<String, String> TAG = w -> "wishmob_" + w;

    private static FightFoes.Foes of(String w) {
        return FightFoes.of(w, MOB, SPECIES, TAG);
    }

    @Test
    void aKindIsItsType() {
        FightFoes.Foes f = of("zombies");
        assertTrue(f.ok());
        assertEquals(",type=minecraft:zombie,tag=!" + EffectVictims.PROXY_TAG, f.clause());
        assertEquals("zombies", f.words());
        assertEquals(",type=witherstormmod:wither_storm,tag=!" + EffectVictims.PROXY_TAG,
                of("witherstormmod:wither_storm").clause());
        assertEquals("wither storms", of("witherstormmod:wither_storm").words());
        assertEquals("frostmaws", of("Frostmaw").words());
    }

    @Test
    void hisOwnCreatureIsItsTag() {
        FightFoes.Foes f = of("spikor");
        assertEquals(",tag=wishmob_spikor,tag=!" + EffectVictims.PROXY_TAG, f.clause());
        assertEquals("Spikor", f.words());
    }

    @Test
    void monstersAreTheHostileTag() {
        assertEquals(",type=" + EffectVictims.MONSTERS_TAG + ",tag=!" + EffectVictims.PROXY_TAG, of("monsters").clause());
    }

    @Test
    void neverAPlayer() {
        for (String w : new String[]{"me", "players", "player", "the child"}) {
            FightFoes.Foes f = of(w);
            assertFalse(f.ok(), w);
            assertTrue(f.refusal().contains("never set on a player"), f.refusal());
        }
        // "everyone" means every creature but him
        assertTrue(of("everyone").clause().contains("type=!minecraft:player"));
    }

    @Test
    void anUnknownCreatureOrNothingIsRefusedWithWhy() {
        assertFalse(of("bunnyzilla").ok());
        assertNotNull(of("").refusal());
        assertNotNull(of(null).refusal());
    }

    @Test
    void wordsReadLikeAChildSaysThem() {
        assertEquals("iron golems", FightFoes.wordsFor("minecraft:iron_golem"));
        assertEquals("endermen", FightFoes.wordsFor("minecraft:enderman"));
        assertEquals("wolves", FightFoes.wordsFor("minecraft:wolf"));
        assertEquals("sheep", FightFoes.wordsFor("minecraft:sheep"));
    }
}
