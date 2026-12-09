package com.moddingfromamod.wish.reveal;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** A built creature's name as a title that stays on the screen ({@link CreatureTitle}). */
class CreatureTitleTest {

    @Test
    void aShortNameIsTheTitleAsBefore() {
        CreatureTitle.Lines l = CreatureTitle.of("Icicle");
        assertEquals("ICICLE!", l.title());
        assertNull(l.subtitle());
        assertEquals("ROCK GOLEM!", CreatureTitle.of("Rock Golem").title());
        assertNull(CreatureTitle.of("  "));
        assertNull(CreatureTitle.of(null));
    }

    @Test
    void theFilmedNameThatRanOffTheScreenNowFits() {
        // "ICICLE THE PENGUIN!" ran past both edges of an 854-wide window
        assertTrue(CreatureTitle.width("ICICLE THE PENGUIN!") > CreatureTitle.TITLE_MAX, "the measure sees the overrun");
        CreatureTitle.Lines l = CreatureTitle.of("Icicle the Penguin");
        assertEquals("ICICLE!", l.title());
        assertEquals("Icicle the Penguin", l.subtitle(), "nothing of the name is lost");
    }

    @Test
    void aLeadingArticleIsDroppedFromTheBigTitle() {
        CreatureTitle.Lines l = CreatureTitle.of("The Stone Guardian of the Old Mountain");
        assertEquals("STONE GUARDIAN!", l.title());
        assertEquals("The Stone Guardian of the Old Mountain", l.subtitle());
    }

    @Test
    void everythingFitsHoweverLong() {
        String[] names = {"Supercalifragilisticexpialidocious", "Wwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwwww",
                "Bob", "Sir Reginald Fluffington the Third, Destroyer of Socks and Guardian of the Couch", "ドラゴンの王様と小さな友達"};
        for (String n : names) {
            CreatureTitle.Lines l = CreatureTitle.of(n);
            assertTrue(CreatureTitle.width(l.title()) <= CreatureTitle.TITLE_MAX, n + " -> " + l.title());
            assertTrue(l.subtitle() == null || CreatureTitle.width(l.subtitle()) <= CreatureTitle.SUBTITLE_MAX,
                    n + " -> " + l.subtitle());
            assertTrue(l.title().endsWith("!"), l.title());
        }
        assertTrue(CreatureTitle.of("Supercalifragilisticexpialidocious").title().endsWith("…!"), "a word too long is cut");
    }
}
