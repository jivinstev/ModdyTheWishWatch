package com.moddingfromamod.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;

import com.moddingfromamod.wishbuilder.BuilderExamples;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import com.moddingfromamod.wishbuilder.MakeFacts;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * #3043 A7: a world's rules take off its menus every make that would break one, by the make's facts alone. The closed
 * rules (an islands world's: a wish stays on your own island, no rule for the whole world) hide a Builder rule, a trip to
 * a place or a dimension, and nothing else of the example makes; a world that denies nothing hides nothing.
 */
class RuleMakesTest {

    private static MakeFacts facts(String json) {
        return MakeFacts.of(BuilderSpec.read(JsonParser.parseString(json).getAsJsonObject()));
    }

    @Test
    void closedRulesHideARuleAndATripOffHisBaseAndNothingElse() {
        WorldRules closed = WorldRules.CLOSED;
        assertTrue(RuleMakes.hidesAny(closed));
        for (String ex : BuilderExamples.ONE_PER_KIND) {
            MakeFacts f = facts(ex);
            boolean hidden = RuleMakes.view(closed, f).state() == MakeView.State.HIDDEN;
            boolean should = f.kind().equals("rule") || f.kind().equals("go_to");
            assertEquals(should, hidden, ex + " " + f.tags());
        }
        MakeFacts nether = facts("{\"builder\":1,\"kind\":\"go_to\",\"from\":\"dimension:minecraft:the_nether\"}");
        assertEquals(List.of(MakeFacts.TRAVELS, MakeFacts.OTHER_DIMENSION).stream().sorted().toList(),
                RuleMakes.hiddenBy(closed, nether).stream().sorted().toList());
        MakeFacts mine = facts("{\"builder\":1,\"kind\":\"go_to\",\"from\":\"own:b_castle\"}");
        assertEquals(MakeView.State.ALLOWED, RuleMakes.view(closed, mine).state(), "his own thing is on his own base");
    }

    @Test
    void aWorldThatDeniesNothingHidesNothing() {
        assertFalse(RuleMakes.hidesAny(WorldRules.ALLOW_ALL));
        assertFalse(RuleMakes.hidesAny(null));
        for (String ex : BuilderExamples.ONE_PER_KIND) {
            assertEquals(MakeView.State.ALLOWED, RuleMakes.view(WorldRules.ALLOW_ALL, facts(ex)).state(), ex);
        }
    }

    @Test
    void everyTagItReadsIsInTheVocabulary() {
        for (String tag : RuleMakes.HIDES.keySet()) {
            assertTrue(MakeFacts.TAGS.contains(tag), tag);
        }
    }
}
