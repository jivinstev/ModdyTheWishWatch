package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

/** Gate A: {@code /moddy forget}'s choices and words ({@link CharacterForget}), pure. */
class CharacterForgetTest {

    static final UUID HIM = UUID.fromString("00000000-0000-0000-0000-000000000001");
    static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    static Wish wish(String text, UUID who) {
        return Wish.create(text, WishSource.COMMAND, 1L, who, "p", "minecraft:overworld", 0, 0, 0);
    }

    @Test
    void makeHimAgainIsHisOwnNewestWishForThatCharacter() {
        Map<String, String> classified = Map.of(
                "make me Puffo", "Puffo",
                "a really detailed puffo please", "Puffo",
                "make me Spikor", "Spikor",
                "Puffo for my friend", "Puffo");
        List<Wish> recent = List.of(wish("make me Puffo", HIM), wish("a really detailed puffo please", HIM),
                wish("make me Spikor", HIM), wish("Puffo for my friend", OTHER), wish("a house", HIM));
        assertEquals(Optional.of("a really detailed puffo please"),
                CharacterForget.lastWishFor(recent, HIM, "puffo", t -> Optional.ofNullable(classified.get(t))),
                "his newest wish for Puffo; another player's wish is never his to remake");
        assertEquals(Optional.empty(),
                CharacterForget.lastWishFor(recent, HIM, "zorblat", t -> Optional.ofNullable(classified.get(t))));
    }

    @Test
    void theRemakeLinkIsAWishOfHisWords() {
        assertEquals("/wish a really detailed puffo", CharacterForget.remakeCommand("a really detailed puffo\n"));
        assertNull(CharacterForget.remakeCommand("x".repeat(300)), "too long for a chat command: no link");
    }

    @Test
    void theWordsNameTheCharacterAndPromiseTheWorldIsUntouched() {
        String w = CharacterForget.forgotWords("Puffo");
        assertTrue(w.contains("Puffo") && w.contains("from scratch") && w.contains("stays"), w);
        assertTrue(CharacterForget.listWords(List.of()).contains("hasn't kept"));
        assertTrue(CharacterForget.listWords(List.of("Puffo", "Spikor")).contains("Puffo, Spikor"));
        assertTrue(CharacterForget.listWords(List.of("Puffo")).contains("/moddy forget"));
    }
}
