package com.moddingfromamod.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** The question form: what a client is sent, and what it refuses to be built with. */
class AskDialogTest {

    private static final AskDialog.Button YES = new AskDialog.Button("This one", "moddy a");
    private static final AskDialog.Button NO = new AskDialog.Button("That one", "moddy b");
    private static final AskDialog.Line LINE = new AskDialog.Line("Which one?");

    @Test
    @DisplayName("buttons of one size, no input, and nothing for closing it to run")
    void closingItAnswersNothing() {
        var j = new AskDialog("T", List.of(LINE), List.of(YES, NO)).json();
        assertEquals("minecraft:multi_action", j.get("type").getAsString());
        assertFalse(j.has("exit_action"), "Escape on Java and the ✕ on Bedrock would run it");
        assertFalse(j.has("inputs"), "with an input Geyser draws the buttons as a dropdown");
        assertTrue(j.get("can_close_with_escape").getAsBoolean());
        var a = j.getAsJsonArray("actions");
        assertEquals(2, a.size());
        assertEquals(a.get(0).getAsJsonObject().get("width"), a.get(1).getAsJsonObject().get("width"), "neither answer stands out");
        assertEquals("moddy a", a.get(0).getAsJsonObject().getAsJsonObject("action").get("command").getAsString());
    }

    @Test
    @DisplayName("an address is shown and opens an https page, or is not there")
    void anAddressIsSafe() {
        String s = new AskDialog("T", List.of(new AskDialog.Line("More at ", "example.com", "https://example.com")), List.of(YES)).json().toString();
        assertTrue(s.contains("open_url") && s.contains("\"text\":\"example.com\""));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog.Line("x ", "example.com", "http://example.com"));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog.Line("x ", "", "https://example.com"));
    }

    @Test
    @DisplayName("one or two answers, a few short lines, and plain commands")
    void itStaysAQuestion() {
        assertThrows(IllegalArgumentException.class, () -> new AskDialog("T", List.of(LINE), List.of()));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog("T", List.of(LINE), List.of(YES, NO, YES)));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog("T", List.of(), List.of(YES)));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog("T", java.util.Collections.nCopies(6, LINE), List.of(YES)));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog.Line("x".repeat(121)));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog.Button("Go", "/moddy a"));
        assertThrows(IllegalArgumentException.class, () -> new AskDialog.Button("Go", "moddy $(x)"));
    }
}
