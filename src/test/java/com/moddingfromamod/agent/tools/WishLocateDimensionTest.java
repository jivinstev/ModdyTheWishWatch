package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

/** Which dimension {@code locate structure} searches: his own unless the structure generates only elsewhere (#3044). */
class WishLocateDimensionTest {

    @Test
    void searchesWhereTheStructureCanGenerate() {
        String over = "minecraft:overworld";
        String end = "minecraft:the_end";
        assertEquals(end, WishLocate.searchDimension(over, List.of(end)), "an End-only structure from the Overworld");
        assertEquals(over, WishLocate.searchDimension(over, List.of(over, end)), "his own when it generates there");
        assertEquals(end, WishLocate.searchDimension(end, List.of(over, end)), "his own when it generates there");
        assertEquals("minecraft:the_nether", WishLocate.searchDimension(end, List.of("minecraft:the_nether", "examplemod:sky")),
                "the first that can, in the game's order");
        assertEquals(over, WishLocate.searchDimension(over, List.of()), "none can: his own (the search says not found)");
        assertEquals(over, WishLocate.searchDimension(over, null), "unknown: his own, as before");
    }

    /** Where he stands in a column with a roof: under the roof, on solid ground, never in the rock or the lava. */
    @Test
    void standsOnTheHighestOpenGroundUnderTheRoof() {
        // a Nether column: bedrock floor 0-4, lava sea to 31, netherrack 32-70, air 71-122, bedrock roof 123-127
        java.util.function.IntPredicate solid = y -> y <= 4 || (y >= 32 && y <= 70) || y >= 123;
        java.util.function.IntPredicate free = y -> y >= 71 && y <= 122;
        assertEquals(71, WishLocate.standY(126, 0, solid, free), "on the netherrack, not on the roof or the floor");
        // all rock: nowhere to stand
        assertEquals(Integer.MIN_VALUE, WishLocate.standY(126, 0, y -> true, y -> false));
        // a one-block gap is too low for him
        assertEquals(Integer.MIN_VALUE, WishLocate.standY(126, 0, y -> y != 50, y -> y == 50));
        // lava is neither solid nor free: an open lava sea has no ground
        assertEquals(Integer.MIN_VALUE, WishLocate.standY(126, 0, y -> y <= 4 || y >= 123, y -> y >= 32 && y <= 122));
    }
}
