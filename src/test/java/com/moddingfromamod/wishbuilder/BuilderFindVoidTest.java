package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** "void" names nothing a search must refuse: the structure void is refused as a structure, a mod's void things are not. */
class BuilderFindVoidTest {

    @Test
    void aModsVoidThingIsFoundAndTheStructureVoidIsNot() {
        assertFalse(BuilderFind.refused("othermod:void_shard"));
        assertFalse(BuilderFind.refused("othermod:void_blossom"));
        assertTrue(BuilderFind.refused("minecraft:structure_void"));
        assertTrue(BuilderFind.refused("othermod:void_portal"), "a portal is still refused by its own word");
    }
}
