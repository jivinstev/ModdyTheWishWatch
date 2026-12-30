package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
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
     * offered (a recipe, a Builder edit), or null for an ordinary typed wish. {@code sure}: would it be granted as
     * offered, here and now? Asked only when this idea is about to be the one, because it is the dear part.
     */
    public record Candidate(String words, Kind kind, Object grant, BooleanSupplier sure) {
        public Candidate {
            words = words == null ? "" : words.strip();
        }

        /** An idea already known to be sure. */
        public Candidate(String words, Kind kind, Object grant) {
            this(words, kind, grant, () -> true);
        }
    }

    /**
     * What the choice is made from.
     *
     * @param ideas          the candidates of one kind, listed only for a kind whose turn comes: BUILD_ON, changes to
     *                       the newest thing he still keeps; SAME_INTEREST, new makes of another kind in the interest he
     *                       keeps coming back to (empty without a streak); SOMETHING_NEW, new wishes he has not made;
     *                       GO_TO, "take me to my …" for his newest things
     * @param justMade       he made something since the last idea he was offered
     * @param streak         how many of his last three makes are of one kind (1 when they are all different)
     * @param sessionStart   no idea has been offered him yet since he joined
     * @param ignoredInARow  how many ideas in a row he cleared or replaced with his own words
     * @param busy           a wish of his is being made now
     * @param last           the kind of the last idea he was offered, or null
     * @param shown          the words of every idea he was shown and did not send (compared as {@link #key})
     */
    public record Input(Function<Kind, List<Candidate>> ideas, boolean justMade, int streak, boolean sessionStart,
                        int ignoredInARow, boolean busy, Kind last, Set<String> shown) {
        public Input {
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
        for (Kind kind : new LinkedHashSet<>(order(in))) {   // a kind with nothing sure is not asked twice
            Candidate c = first(in.ideas().apply(kind), in.shown(), safe, random);
            if (c != null) {
                return c;
            }
        }
        return null;
    }

    /** The kinds to try, in order, for this moment. */
    static List<Kind> order(Input in) {
        List<Kind> out = new ArrayList<>();
        boolean goToTurn = in.last() != Kind.GO_TO;
        if (in.justMade()) {
            boolean interestTurn = in.streak() >= 2 && in.last() != Kind.SAME_INTEREST;
            if (interestTurn) {
                out.add(Kind.SAME_INTEREST);
            }
            out.add(Kind.BUILD_ON);
            if (!interestTurn && in.streak() >= 2) {
                out.add(Kind.SAME_INTEREST);
            }
            return out;   // right after a make, only what follows from it
        }
        if (in.sessionStart() || in.ignoredInARow() > 0) {
            out.add(Kind.SOMETHING_NEW);
        }
        if (goToTurn) {
            out.add(Kind.GO_TO);
        }
        out.add(Kind.BUILD_ON);
        if (in.streak() >= 2) {
            out.add(Kind.SAME_INTEREST);
        }
        out.add(Kind.SOMETHING_NEW);
        return out;
    }

    /**
     * A random one of these that may be offered, or null. Shuffled first and then asked in turn, so each one that may be
     * offered is as likely as another and only the ones up to it are checked ({@link Candidate#sure} last, the dear one).
     */
    static Candidate first(List<Candidate> kind, Set<String> shown, Predicate<String> safe, Random random) {
        List<Candidate> shuffled = new ArrayList<>(kind);
        Collections.shuffle(shuffled, random);
        for (Candidate c : shuffled) {
            if (offerable(c.words()) && !shown.contains(key(c.words())) && safe.test(c.words())
                    && c.sure().getAsBoolean()) {
                return c;
            }
        }
        return null;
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
