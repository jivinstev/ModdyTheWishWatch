package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** An Apprentice pick's "how it acts" reaches the make ("a wolf pet that follows me" made a wild wolf, 2026-12-10). */
class ApprenticeMakeActsTest {

    @Test
    void aPicksActsIsOneOfTheValuesTheMakeIsWrittenFrom() {
        var pick = new Apprentice.Pick("creature", "animal", Map.of("acts", List.of("pet"), "from",
                List.of("mob:minecraft:wolf")));
        assertEquals("pet", ApprenticeMake.values(pick).get(BuilderActs.SLOT));
        var friendly = new Apprentice.Pick("creature", "animal", Map.of("acts", List.of("friendly"), "from",
                List.of("mob:minecraft:wolf")));
        assertEquals("friendly", ApprenticeMake.values(friendly).get(BuilderActs.SLOT));
    }
}
