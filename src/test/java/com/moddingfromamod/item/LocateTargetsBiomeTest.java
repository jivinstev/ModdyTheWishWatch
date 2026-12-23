package com.moddingfromamod.item;

import java.util.List;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * <b>"Take us to the Candy Cavity": any installed biome, by its id or its name</b> ({@link LocateTargets#biome}).
 *
 * <p>The closed words only knew vanilla places, so a mod's biome was refused, or worse, the agent built a look-alike
 * where he stood. The world's own biome ids are the list now, so a new mod needs no new word.
 */
class LocateTargetsBiomeTest {

    private static final List<String> WORLD = List.of(
            "minecraft:plains", "minecraft:lush_caves", "minecraft:deep_dark",
            "alexscaves:candy_cavity", "alexscaves:primordial_caves", "alexscaves:toxic_caves",
            "moda:crystal_grove", "modb:crystal_grove", "terramod:overworld/misty_peaks");

    private static LocateTargets.Target one(String words) {
        var m = LocateTargets.biome(words, WORLD);
        assertTrue(m.found(), "'" + words + "' found nothing: " + m.choices());
        return m.target();
    }

    @Test
    @DisplayName("a mod's biome by its name, however he says it")
    void byName() {
        for (String w : List.of("Candy Cavity", "the candy cavity", "candy-cavity biome", "candy cavities",
                "candy_cavity", "A Candy Cavity")) {
            var t = one(w);
            assertEquals(List.of("alexscaves:candy_cavity"), t.ids(), w);
            assertEquals(LocateTargets.Kind.BIOME, t.kind(), w);
        }
        assertEquals("the Candy Cavity", one("candy cavity").said());
        assertEquals(List.of("alexscaves:primordial_caves"), one("Primordial Caves").ids());
    }

    @Test
    @DisplayName("a biome by its full id, vanilla's or a mod's")
    void byId() {
        assertEquals(List.of("alexscaves:candy_cavity"), one("alexscaves:candy_cavity").ids());
        assertEquals(List.of("minecraft:deep_dark"), one("minecraft:deep_dark").ids());
        assertEquals(List.of("terramod:overworld/misty_peaks"), one("terramod:overworld/misty_peaks").ids());
        assertFalse(LocateTargets.biome("alexscaves:nowhere", WORLD).found());
    }

    @Test
    @DisplayName("a name two mods share is asked about, never guessed")
    void sharedNameIsAsked() {
        var m = LocateTargets.biome("crystal grove", WORLD);
        assertFalse(m.found());
        assertEquals(List.of("moda:crystal_grove", "modb:crystal_grove"), m.choices());
        assertEquals(List.of("modb:crystal_grove"), one("modb:crystal_grove").ids());
    }

    @Test
    @DisplayName("a name in a folder of ids, and nothing for a name the world lacks")
    void foldersAndMisses() {
        assertEquals(List.of("terramod:overworld/misty_peaks"), one("Misty Peaks").ids());
        var m = LocateTargets.biome("somewhere no one has been", WORLD);
        assertFalse(m.found());
        assertTrue(m.choices().isEmpty());
        assertFalse(LocateTargets.biome("", WORLD).found());
        assertFalse(LocateTargets.biome("candy cavity", List.of()).found());
    }
}
