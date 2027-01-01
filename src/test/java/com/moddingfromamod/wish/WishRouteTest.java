package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Every combination of who, toggle, what was asked and question: the table in {@link WishRoute}. */
class WishRouteTest {

    @Test
    @DisplayName("a Crafter's words always go to the Apprentice: he has no door to the agent")
    void aCrafterIsAlwaysTheApprentices() {
        for (WishMagic prefers : WishMagic.values()) {
            for (WishRoute.Hint hint : WishRoute.Hint.values()) {
                for (boolean question : new boolean[] {false, true}) {
                    assertEquals(WishRoute.Route.APPRENTICE,
                            WishRoute.choose(Crafters.Role.CRAFTER, prefers, hint, question),
                            "crafter, prefers=" + prefers + ", " + hint + ", question=" + question);
                }
            }
        }
    }

    @Test
    @DisplayName("a Magician's default is the Magician; his toggle or asking by name sends a wish to the Apprentice")
    void aMagicianChooses() {
        Crafters.Role w = Crafters.Role.MAGICIAN;
        assertEquals(WishRoute.Route.MAGICIAN, WishRoute.choose(w, WishMagic.MAGICIAN, WishRoute.Hint.AUTO, false));
        assertEquals(WishRoute.Route.APPRENTICE, WishRoute.choose(w, WishMagic.APPRENTICE_FIRST, WishRoute.Hint.AUTO, false), "his toggle");
        assertEquals(WishRoute.Route.APPRENTICE, WishRoute.choose(w, WishMagic.MAGICIAN, WishRoute.Hint.APPRENTICE, false), "/moddy apprentice");
        assertEquals(WishRoute.Route.APPRENTICE, WishRoute.choose(w, WishMagic.MAGICIAN, WishRoute.Hint.APPRENTICE, true),
                "asked for by name, even a question");
        assertEquals(WishRoute.Route.MAGICIAN, WishRoute.choose(w, WishMagic.APPRENTICE_FIRST, WishRoute.Hint.MAGICIAN, false),
                "'Ask Moddy instead' wins over the toggle");
        assertEquals(WishRoute.Route.MAGICIAN, WishRoute.choose(w, WishMagic.APPRENTICE_FIRST, WishRoute.Hint.AUTO, true),
                "a question is the agent's to answer, toggle or not");
    }

    @Test
    @DisplayName("'Apprentice only' is never overridden: not by a question, not by any 'ask the Magician'")
    void apprenticeOnlyReachesNoModel() {
        for (WishRoute.Hint hint : WishRoute.Hint.values()) {
            for (boolean q : new boolean[] {false, true}) {
                assertEquals(WishRoute.Route.APPRENTICE, WishRoute.choose(Crafters.Role.MAGICIAN,
                        WishMagic.APPRENTICE_ONLY, hint, q), hint + " question=" + q);
            }
        }
    }

    @Test
    @DisplayName("the stored words: one for each choice, the old ones still read")
    void theStoredWords() {
        for (WishMagic m : WishMagic.values()) {
            assertEquals(m, WishMagic.of(m.wire()));
        }
        assertEquals(WishMagic.APPRENTICE_FIRST, WishMagic.of("apprentice"), "what a shelf kept before there were three");
        assertEquals(WishMagic.MAGICIAN, WishMagic.of("wizard"));
        assertEquals(null, WishMagic.of("carpet"));
        assertEquals(WishMagic.MAGICIAN, WishMagic.APPRENTICE_ONLY.next(), "the tile comes round again");
    }

    @Test
    @DisplayName("#2314: with Magician mode off, every typed wish goes to the Apprentice, whatever was asked")
    void magicianOffMeansTheApprentice() {
        for (Crafters.Role role : Crafters.Role.values()) {
            for (WishRoute.Hint hint : WishRoute.Hint.values()) {
                for (boolean q : new boolean[]{false, true}) {
                    assertEquals(WishRoute.Route.APPRENTICE, WishRoute.choose(false, role, WishMagic.MAGICIAN, hint, q),
                            role + " " + hint + " question=" + q);
                }
            }
        }
        assertEquals(WishRoute.Route.MAGICIAN,
                WishRoute.choose(true, Crafters.Role.MAGICIAN, WishMagic.MAGICIAN, WishRoute.Hint.AUTO, false));
    }
}
