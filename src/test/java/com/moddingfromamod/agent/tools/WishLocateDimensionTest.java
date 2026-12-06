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
}
