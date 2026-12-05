package com.moddingfromamod.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FailureTextTest {
    @Test
    void aMultiLineMessageKeepsEveryLineOnOneLine() {
        String kept = FailureText.keep("the turtle has no name\nrungs:\n  1 modify_mob ok\r\n  2 reload");
        assertFalse(kept.contains("\n"), "one line, so the record's error stays one line of text");
        assertEquals("the turtle has no name\\nrungs:\\n  1 modify_mob ok\\n  2 reload", kept);
    }

    @Test
    void theFirstLineIsStillWhatComesBeforeTheFirstEscape() {
        assertEquals("first", FailureText.keep("first\nsecond").split("\\\\n", 2)[0]);
    }

    @Test
    void aLongMessageIsCutAtAboutTwoKilobytes() {
        String kept = FailureText.keep("x".repeat(10_000));
        assertEquals(FailureText.MAX_CHARS, kept.length());
        assertTrue(kept.endsWith("(cut)"));
    }

    @Test
    void nullStaysNull() {
        assertNull(FailureText.keep(null));
    }
}
