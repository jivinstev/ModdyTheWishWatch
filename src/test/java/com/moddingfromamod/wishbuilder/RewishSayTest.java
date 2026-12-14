package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The lines a Crafter is told when his words read like a change that will not be made here say what was read. */
class RewishSayTest {
    @Test
    void theThingIsNamedByItsNameThenItsKind() {
        assertEquals("your Tumble", RewishSay.thing("Tumble", "creature"));
        assertEquals("your creature", RewishSay.thing(null, "creature"));
        assertEquals("your magic block", RewishSay.thing(" ", "magic_block"));
        assertEquals("your last wish", RewishSay.thing(null, null));
    }

    @Test
    void theChangeItReadIsSaidInPlainWords() {
        assertEquals("bigger, with flies", RewishSay.change(List.of(BuilderEdit.Op.step("size", 1),
                BuilderEdit.Op.add("powers", "power:flies"))));
        assertEquals("slower", RewishSay.change(List.of(BuilderEdit.Op.step("speed", -1))));
        assertEquals("gold", RewishSay.change(List.of(BuilderEdit.Op.set("scheme", "gold"))));
        assertEquals("without mane", RewishSay.change(List.of(BuilderEdit.Op.remove("parts", "kit:mane"))));
        assertEquals("sugar", RewishSay.change(List.of(BuilderEdit.Op.set("ingredient", "ingredient:minecraft:sugar"))));
        assertEquals("more windows", RewishSay.change(List.of(BuilderEdit.Op.step("windows", 1))));
        assertEquals("", RewishSay.change(List.of()));
    }

    @Test
    void aChangeItCannotMakeQuotesShortWordsAndOffersNewWishes() {
        String line = RewishSay.cant("your Tumble", List.of("top", "hat"));
        assertTrue(line.contains("trying to change your Tumble (\"top hat\")"), line);
        assertTrue(line.contains("can't make that change"), line);
        assertTrue(line.contains("new wishes from your words"), line);
        String long_ = RewishSay.cant("your Tumble", List.of("a", "b", "c", "d", "e"));
        assertFalse(long_.contains("\""), "a long run of unread words is not quoted: " + long_);
    }

    @Test
    void anUnsureReadSaysSo() {
        String line = RewishSay.unsure("your boots");
        assertTrue(line.contains("wasn't sure if you wanted to change your boots or wish for something new"), line);
    }

    @Test
    void aChangeTheBuilderCanMakeSaysWhichChange() {
        String line = RewishSay.changeHere("your Tumble", List.of(BuilderEdit.Op.step("size", 1)));
        assertTrue(line.startsWith("I think you want your Tumble bigger."), line);
        assertTrue(line.contains("Browse Moddy's Parts"), line);
        assertTrue(RewishSay.changeHere("your Tumble", List.of()).startsWith("I think you want your Tumble changed."));
    }
}
