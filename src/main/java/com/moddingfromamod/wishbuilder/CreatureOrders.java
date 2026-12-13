package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * <b>"Make that golem fight the zombies"</b> (#452): typed words that tell a creature ALREADY in the world what to do,
 * read with no model ({@code marshal/LocalOnly}). The creature is named by what it is ("that golem", "the wolf", "my
 * wolf") or by its name ("make Goliath guard me"); what it should do is one of the Builder's acts for a game mob (Guard,
 * Friendly, Follows you, Stays put) or "Fights…" with whom ({@code fights zombies}). A wish for a NEW creature ("a wolf
 * that fights zombies") is never read here: it names no creature already there.
 *
 * <p>The words only; which creature they mean, and whether it may be changed, is the server's
 * ({@code wish/Rewish}). Pure: {@code CreatureOrdersTest}.
 */
public final class CreatureOrders {

    private CreatureOrders() {
    }

    /**
     * What the words ask: {@code who} the creature's words ("golem", "goliath"), {@code act} a {@link BuilderActs} id or
     * "" when it is only told to fight, {@code foe} whom it fights ("zombies") or "" when it is not.
     */
    public record Order(String who, String act, String foe, boolean his) {
    }

    /** Words that open an order with the creature after them: "make Goliath…", "tell my wolf to…". */
    static final Set<String> ASK = Set.of("make", "tell", "have", "let", "get", "can", "could", "please");
    /** Words that say a creature is one already there: "that golem", "my wolf". */
    static final Set<String> THERE = Set.of("that", "the", "this", "those", "these", "my", "our", "yonder");
    /** Words that never name a creature (a pronoun goes to the re-wish reader, which knows his last make). */
    static final Set<String> NOT_WHO = Set.of("it", "him", "her", "them", "me", "us", "everyone", "everybody", "a", "an",
            "some", "all", "every", "you", "moddy", "something");
    static final Set<String> FIGHT = Set.of("fight", "fights", "attack", "attacks", "battle", "battles", "hunt", "hunts",
            "kill", "kills");
    static final Set<String> SKIP = Set.of("the", "a", "an", "all", "those", "these", "that", "some", "any", "every");
    static final Set<String> FILL = Set.of("to", "please", "now", "go", "and");

    /** The order in {@code text}, or null when it is not one. */
    public static Order read(String text) {
        List<String> t = words(text);
        if (t.size() < 2) {
            return null;
        }
        int at = 0;
        while (at < t.size() && ASK.contains(t.get(at))) {
            at++;
        }
        boolean asked = at > 0;
        if (at < t.size() && (t.get(at).equals("you") || t.get(at).equals("moddy"))) {
            at++;   // "can you make…"
            while (at < t.size() && ASK.contains(t.get(at))) {
                at++;
            }
            asked = true;
        }
        if (at >= t.size()) {
            return null;
        }
        boolean his = t.get(at).equals("my") || t.get(at).equals("our");
        boolean there = THERE.contains(t.get(at));
        if (there) {
            at++;
        }
        if (!asked && !there) {
            return null;   // "goliath fights zombies" with nothing saying he means one already there
        }
        // the creature: up to three words before what it should do
        for (int end = at + 1; end <= Math.min(t.size(), at + 3); end++) {
            List<String> who = t.subList(at, end);
            if (who.stream().anyMatch(NOT_WHO::contains) || who.stream().anyMatch(w -> w.equals("that") || w.equals("who"))) {
                return null;   // "a wolf that…", "make it…", "make me…"
            }
            int v = end;
            while (v < t.size() && FILL.contains(t.get(v))) {
                v++;
            }
            Order o = does(t.subList(v, t.size()), String.join(" ", who), his);
            if (o != null) {
                return o;
            }
        }
        return null;
    }

    /** What the rest of the words ask of the creature, or null when they ask nothing the Builder offers. */
    private static Order does(List<String> t, String who, boolean his) {
        if (t.isEmpty()) {
            return null;
        }
        String all = String.join(" ", t);
        int v = -1;
        if (FIGHT.contains(t.get(0))) {
            v = 1;
        } else if ((t.get(0).equals("go") || t.get(0).equals("goes")) && t.size() > 1 && t.get(1).equals("after")) {
            v = 2;
        }
        if (v > 0) {
            List<String> foe = new ArrayList<>();
            for (String w : t.subList(v, t.size())) {
                if (foe.isEmpty() && SKIP.contains(w)) {
                    continue;
                }
                if (w.equals("for") || w.equals("with") || w.equals("please") || w.equals("now")) {
                    break;
                }
                foe.add(w);
            }
            if (foe.isEmpty() || foe.size() > 3) {
                return null;
            }
            return new Order(who, "", String.join(" ", foe), his);
        }
        for (String[] say : SAYS) {
            if (all.equals(say[0]) || all.startsWith(say[0] + " ") && TAIL.contains(all.substring(say[0].length() + 1))) {
                return new Order(who, say[1], "", his);
            }
        }
        return null;
    }

    /** Words after a phrase that say no more ("guard me now", "stay here please"). */
    static final Set<String> TAIL = Set.of("now", "please", "now please", "for me", "here", "there", "forever");

    /** What he says → the act. Longest first where one starts another. */
    static final List<String[]> SAYS = List.of(
            new String[] {"guard me", BuilderActs.GUARD}, new String[] {"guard my house", BuilderActs.GUARD},
            new String[] {"guard my base", BuilderActs.GUARD}, new String[] {"guard", BuilderActs.GUARD},
            new String[] {"protect me", BuilderActs.GUARD}, new String[] {"defend me", BuilderActs.GUARD},
            new String[] {"be my guard", BuilderActs.GUARD}, new String[] {"be my bodyguard", BuilderActs.GUARD},
            new String[] {"guards me", BuilderActs.GUARD}, new String[] {"protects me", BuilderActs.GUARD},
            new String[] {"keep me safe", BuilderActs.GUARD},
            new String[] {"follow me", "pet"}, new String[] {"follows me", "pet"}, new String[] {"be my pet", "pet"},
            new String[] {"come with me", "pet"},
            new String[] {"stay", "stays"}, new String[] {"stay put", "stays"}, new String[] {"stays", "stays"},
            new String[] {"sit", "stays"},
            new String[] {"be friendly", "friendly"}, new String[] {"be nice", "friendly"},
            new String[] {"be my friend", "friendly"}, new String[] {"stop attacking me", "friendly"},
            new String[] {"be nice to me", "friendly"}, new String[] {"be friendly to me", "friendly"});

    /** Lower-case words, letters and digits only. */
    static List<String> words(String text) {
        List<String> out = new ArrayList<>();
        if (text == null) {
            return out;
        }
        for (String w : text.toLowerCase(Locale.ROOT).replace("'", "").split("[^a-z0-9]+")) {
            if (!w.isEmpty()) {
                out.add(w);
            }
        }
        return out;
    }
}
