package com.moddingfromamod.compat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** {@link LegacySavedDataPath}: where 1.21.x kept each dimension's saved data (KI-42). */
class LegacySavedDataPathTest {

    @Test
    void the_three_vanilla_dimensions_used_their_1_21_folders() {
        assertEquals("data/moddingfromamod_rules.dat", LegacySavedDataPath.file("minecraft", "overworld", "moddingfromamod_rules"));
        assertEquals("DIM-1/data/moddingfromamod_build_ground.dat",
                LegacySavedDataPath.file("minecraft", "the_nether", "moddingfromamod_build_ground"));
        assertEquals("DIM1/data", LegacySavedDataPath.folder("minecraft", "the_end"));
    }

    @Test
    void any_other_dimension_kept_its_dimensions_folder() {
        assertEquals("dimensions/moddingfromamod/arena/data", LegacySavedDataPath.folder("moddingfromamod", "arena"));
        assertEquals("dimensions/minecraft/custom/data", LegacySavedDataPath.folder("minecraft", "custom"));
    }
}
