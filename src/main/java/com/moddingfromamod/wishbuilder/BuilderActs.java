package com.moddingfromamod.wishbuilder;

import java.util.List;

/**
 * <b>How a REAL creature acts</b> (from the R1 ratings: friendly wolves he asked for were wild wolves,
 * a nice warden was a warden). A real mob is summoned as the game makes it; this one choice on its tune
 * dialog then changes it the way the Magician's own {@code modify_mob} does: never attacks him, follows him, or stays
 * where it is put, or guards him (#452: it fights the monsters, the Guard temper a sculpted creature has). Kept in the
 * spec's {@code acts} opt, so a make from before this reads as the game's own.
 *
 * <p>Pure: {@code BuilderActsTest}.
 */
public final class BuilderActs {

    private BuilderActs() {
    }

    /** The spec's opt, the tune control's key and the tree's slot. */
    public static final String SLOT = "acts";
    /** As the game makes it: the default, never stored. */
    public static final String GAME = "game";
    /** #452: guards him, as a sculpted creature's Guard temper does. */
    public static final String GUARD = "guard";

    public record Act(String id, String label, List<String> words) {
    }

    public static final List<Act> ALL = List.of(
            new Act(GAME, "As the game makes it", List.of("as it is", "real one", "normal one")),
            new Act("friendly", "Friendly (never attacks you)", List.of("friendly", "nice", "kind", "gentle", "my friend",
                    "my friends", "frends", "my frends", "be nice", "not scary", "wont hurt me",
                    "doesnt attack me", "never attacks")),
            new Act("pet", "Follows you", List.of("pet", "my pet", "pets", "follows me", "follow me", "tame", "tamed",
                    "loyal", "comes with me", "on my team", "goes with me")),
            new Act("stays", "Stays put", List.of("stays", "stays put", "stays there", "stays home", "doesnt move")),
            // #452: a game mob that guards him, as a sculpted guard does: never against him, and it goes for the monsters
            // (modify_mob friendly + base guardian). "guards" was "Stays put"'s word before; a guard is what it says.
            new Act(GUARD, "Guard (fights monsters)", List.of("guard", "guards", "guards me", "guard dog", "bodyguard",
                    "protects", "protects me", "defends", "defends me", "keeps me safe", "fights monsters",
                    "guards my house")));

    /** The act a game mob that cannot attack anything (a cow) is never offered: it would stand there. */
    public static boolean fights(String id) {
        return GUARD.equals(id);
    }

    public static Act of(String id) {
        for (Act a : ALL) {
            if (a.id().equals(id)) {
                return a;
            }
        }
        return ALL.get(0);
    }
}
