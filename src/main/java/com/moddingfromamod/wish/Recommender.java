package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.Predicate;

/**
 * <b>Which idea goes in the wish box</b> (#202): one wish a person would say, that mostly follows from what the player
 * just made. The candidates arrive already made and already checked (each one read as a sure wish on the local tiers,
 * each one fitted to this world); this class only decides between them, by the issue's rules:
 * <ol>
 *   <li>nothing while a wish is in progress, and nothing after two ideas in a row were ignored, until he makes something;</li>
 *   <li>right after a make, BUILD ON it ("make my dragon bigger"); after two or three makes of one kind, the SAME
 *       INTEREST in another kind, every other time;</li>
 *   <li>at the start of a session, or after an idea was ignored, SOMETHING NEW;</li>
 *   <li>when a thing he made stands far away, GO TO it, rotated in (never twice running);</li>
 *   <li>never an idea he was shown and did not send; never one longer than the box shows; never one the safety sweep
 *       stops; always a sentence, never a label.</li>
 * </ol>
 * One idea or none, never a menu. Pure: no Minecraft.
 */
public final class Recommender {

    private Recommender() {
    }

    /** The three kinds of idea, and "go to it" (#202, #203). */
    public enum Kind { BUILD_ON, SAME_INTEREST, SOMETHING_NEW, GO_TO }

    /** The longest idea the wish box shows on one line: a longer one is never offered. */
    public static final int LONGEST = 60;

    /**
     * One idea that could go in the box. {@code grant} is opaque here: how the caller grants it when it is sent as
     * offered (a recipe, a Builder edit), or null for an ordinary typed wish.
     */
    public record Candidate(String words, Kind kind, Object grant) {
        public Candidate {
            words = words == null ? "" : words.strip();
        }
    }

    /**
     * What the choice is made from.
     *
     * @param buildOn        changes to the newest thing he still keeps, each one sure
     * @param sameInterest   new makes of another kind in the interest he keeps coming back to (empty without a streak)
     * @param somethingNew   new wishes he has not made
     * @param goTo           "take me to my …" for each thing of his that stands far away
     * @param justMade       he made something since the last idea he was offered
     * @param streak         how many of his last three makes are of one kind (1 when they are all different)
     * @param sessionStart   no idea has been offered him yet since he joined
     * @param ignoredInARow  how many ideas in a row he cleared or replaced with his own words
     * @param busy           a wish of his is being made now
     * @param last           the kind of the last idea he was offered, or null
     * @param shown          the words of every idea he was shown and did not send (compared as {@link #key})
     */
    public record Input(List<Candidate> buildOn, List<Candidate> sameInterest, List<Candidate> somethingNew,
                        List<Candidate> goTo, boolean justMade, int streak, boolean sessionStart, int ignoredInARow,
                        boolean busy, Kind last, Set<String> shown) {
        public Input {
            buildOn = List.copyOf(buildOn);
            sameInterest = List.copyOf(sameInterest);
            somethingNew = List.copyOf(somethingNew);
            goTo = List.copyOf(goTo);
            shown = Set.copyOf(shown);
        }
    }

    /** Two ideas in a row ignored: the box stays empty until he makes something. */
    public static final int BACK_OFF_AFTER = 2;

    /** The idea for his box, or null. {@code safe}: the safety sweep every filled line passes. */
    public static Candidate choose(Input in, Predicate<String> safe, Random random) {
        if (in.busy() || in.ignoredInARow() >= BACK_OFF_AFTER) {
            return null;
        }
        for (List<Candidate> kind : order(in)) {
            Candidate c = first(kind, in.shown(), safe, random);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /** The kinds to try, in order, for this moment. */
    static List<List<Candidate>> order(Input in) {
        List<List<Candidate>> out = new ArrayList<>();
        boolean goToTurn = in.last() != Kind.GO_TO;
        if (in.justMade()) {
            boolean interestTurn = in.streak() >= 2 && in.last() != Kind.SAME_INTEREST;
            if (interestTurn) {
                out.add(in.sameInterest());
            }
            out.add(in.buildOn());
            if (!interestTurn && in.streak() >= 2) {
                out.add(in.sameInterest());
            }
            return out;   // right after a make, only what follows from it
        }
        if (in.sessionStart() || in.ignoredInARow() > 0) {
            out.add(in.somethingNew());
        }
        if (goToTurn) {
            out.add(in.goTo());
        }
        out.add(in.buildOn());
        if (in.streak() >= 2) {
            out.add(in.sameInterest());
        }
        out.add(in.somethingNew());
        return out;
    }

    /** A random one of these that may be offered, or null. */
    static Candidate first(List<Candidate> kind, Set<String> shown, Predicate<String> safe, Random random) {
        List<Candidate> ok = new ArrayList<>();
        for (Candidate c : kind) {
            if (offerable(c.words()) && !shown.contains(key(c.words())) && safe.test(c.words())) {
                ok.add(c);
            }
        }
        return ok.isEmpty() ? null : ok.get(random.nextInt(ok.size()));
    }

    /**
     * May these words go in the box at all: a sentence (a capital first, at least two words, no label's colon, dash or
     * exclamation marks), and no longer than {@link #LONGEST}.
     */
    public static boolean offerable(String words) {
        if (words == null || words.isBlank() || words.length() > LONGEST) {
            return false;
        }
        String w = words.strip();
        if (!Character.isUpperCase(w.charAt(0)) || w.split("\\s+").length < 2) {
            return false;
        }
        return !w.contains("!") && !w.contains(" - ") && !w.contains(":") && !w.contains("{") && !w.contains("}");
    }

    /** The words as compared for "shown before": case, spacing and punctuation ignored. */
    public static String key(String words) {
        return words == null ? "" : words.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").strip();
    }

    /**
     * A starter's phrase as an idea: a capital first, shouting (an all-capitals word of four letters or more; "TNT" stays) and exclamation marks taken out ("boots that let me
     * DOUBLE JUMP!!!" → "Boots that let me double jump").
     */
    public static String sentence(String phrase) {
        if (phrase == null) {
            return "";
        }
        String s = phrase.replace("!", "").replaceAll("\\s+", " ").strip();
        StringBuilder out = new StringBuilder();
        for (String w : s.split(" ")) {
            if (w.length() > 3 && w.equals(w.toUpperCase(Locale.ROOT)) && w.chars().anyMatch(Character::isLetter)) {
                w = w.toLowerCase(Locale.ROOT);
            }
            if (w.equals("i")) {
                w = "I";
            }
            out.append(out.length() == 0 ? "" : " ").append(w);
        }
        String t = out.toString();
        return t.isEmpty() ? t : Character.toUpperCase(t.charAt(0)) + t.substring(1);
    }
}
