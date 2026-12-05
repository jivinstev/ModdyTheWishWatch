package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/** {@link BuilderMake#keptSpellings}: how a world finds a make it already kept, after a restart. */
class BuilderMakeKeptSpellingsTest {

    @Test
    void aDesignWithinTheWorldsCapIsOneSpellingAndDoesNotThrow() {
        // a world's design is normally within its cap: then the asked and capped spellings are equal, which Set.of
        // refused with an exception, so the world never found what it had kept
        BuilderSpec bear = new BuilderSpec(BuilderSpec.CURRENT, BuilderSpec.Kind.CREATURE, "preset:bodies/bear", "", 2,
                List.of(), "friendly", 1, "", "", Map.of("spawn", "no"));
        assertEquals(bear.toJson().toString(), BuilderAllowlist.FOR_WORLDS.capped(bear).toJson().toString(),
                "the fixture is within the worlds' cap");
        Set<String> spellings = BuilderMake.keptSpellings(bear);
        assertEquals(Set.of(bear.toJson().toString()), spellings);
    }

    @Test
    void aDesignOverTheCapIsFoundUnderEitherSpelling() {
        BuilderSpec huge = new BuilderSpec(BuilderSpec.CURRENT, BuilderSpec.Kind.CREATURE, "preset:bodies/bear", "", 2,
                List.of(), "friendly", 999, "", "", Map.of("spawn", "no"));
        Set<String> spellings = BuilderMake.keptSpellings(huge);
        assertTrue(spellings.contains(huge.toJson().toString()));
        assertTrue(spellings.contains(BuilderAllowlist.FOR_WORLDS.capped(huge).toJson().toString()));
    }
}
