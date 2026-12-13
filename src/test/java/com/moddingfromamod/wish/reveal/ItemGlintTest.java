package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The item glint and its name as a title (#3064): which items, the bigger star, and whose title wins. */
class ItemGlintTest {

    @Test
    void anItemWithANameOfItsOwnGetsItsNameAsATitle() {
        assertEquals("Fireball Sword", ItemGlint.nameFor("Fireball Sword", null, "minecraft", "Diamond Sword",
                "item.minecraft.diamond_sword", 1), "a custom name");
        assertEquals("Jump Boots", ItemGlint.nameFor(null, "Jump Boots", "minecraft", "Jump Boots", null, 1),
                "an item name the wish set");
        assertEquals("The Last Sword", ItemGlint.nameFor(null, null, "the_last_sword", "The Last Sword",
                "item.the_last_sword.the_last_sword", 1), "a mod item given alone");
        assertEquals("FIREBALL SWORD!", CreatureTitle.of(ItemGlint.nameFor("Fireball Sword", null, "minecraft", "", null, 1)).title());
    }

    @Test
    void aPlainItemOrAStackGetsNoTitle() {
        assertNull(ItemGlint.nameFor(null, null, "minecraft", "Diamond", "item.minecraft.diamond", 1), "one plain diamond");
        assertNull(ItemGlint.nameFor(null, null, "minecraft", "Arrow", "item.minecraft.arrow", 64), "64 arrows");
        assertNull(ItemGlint.nameFor("Rocket", null, "minecraft", "Rocket", null, 16), "a named stack: the ×16 says it");
        assertNull(ItemGlint.nameFor(null, null, "somemod", "item.somemod.thing", "item.somemod.thing", 1),
                "never a raw key");
        assertNull(ItemGlint.nameFor(" ", null, "minecraft", "Stick", "item.minecraft.stick", 1), "a blank name");
    }

    @Test
    void theStarIsTwiceThePrototypes() {
        // the prototype's bars: 15 x 0.2 and 10 x 0.2 spaces (a space is 0.125 x 0.25 blocks), owner: "bigger star"
        assertEquals(2 * 15 * 0.125, ItemGlint.STAR_ACROSS, 1e-6);
        assertEquals(2 * 10 * 0.125, ItemGlint.STAR_UP, 1e-6);
        assertEquals(2 * 0.2 * 0.25, ItemGlint.STAR_THICK, 1e-6);
        assertTrue(ItemGlint.STAR_ON < ItemGlint.STAR_FADE_AT && ItemGlint.STAR_FADE_AT + ItemGlint.STAR_FADE <= ItemGlint.STAR_GONE);
        assertTrue(PillarLook.ITEM_SPIN + ItemGlint.STAR_GONE < PillarLook.ITEM_SPIN_END + PillarLook.ITEM_FLY,
                "the star is gone before the item reaches him");
        assertTrue(ItemGlint.particles() <= PillarLook.MAX_PARTICLES_PER_TICK);
    }

    @Test
    void hisOwnTitleIsNeverReplacedBySomeoneElses() {
        long now = 100_000;
        assertTrue(ItemGlint.sends(true, now, now - 10), "his own always");
        assertFalse(ItemGlint.sends(false, now, now - 1_000), "another's while his own is up");
        assertTrue(ItemGlint.sends(false, now, now - ItemGlint.OWN_TITLE_MS), "another's once his own has had its time");
        assertTrue(ItemGlint.sends(false, now, -1), "another's when he has had none");
    }

    @Test
    void theStarHasNoBackgroundBox() {
        assertEquals(0, ItemGlint.STAR_BACKGROUND, "the star's text background must be fully transparent (ARGB 0)");
        assertEquals("\u2588", ItemGlint.STAR_GLYPH, "the bar is a glyph, not a background");
        assertEquals(0xFFFFFF, ItemGlint.STAR_RGB);
    }
}
