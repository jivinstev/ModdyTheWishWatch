package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * <b>"Take me to my castle" typed into the wish box</b> (#3043 A7): the words ask to go to one of his own things, and
 * the Apprentice opens his "My things" page narrowed to the ones those words name ({@code BuilderMenus.openMine}). Pure.
 *
 * <p>Only the whole wish counts: a going word, then {@code my <thing>} ("tp me to my house", "go back to my treehouse",
 * "i want to go to my farm"). "My castle needs a tower" and "take me to a castle" are not this ("a castle" is a place
 * the Go somewhere page finds). The common ways a child spells the going words are read as those words ("tak", "telaport").
 *
 * <p>Its twin is {@code tools/apprentice_lib.py} {@code visit_target}; both are held to the cases in
 * {@code src/test/resources/apprentice/visit-asks.json}.
 */
public final class ApprenticeVisit {

    private ApprenticeVisit() {
    }

    /** A child's spelling of a going word, read as that word. */
    static final Map<String, String> SPELT = Map.ofEntries(
            Map.entry("tak", "take"), Map.entry("taek", "take"), Map.entry("tkae", "take"), Map.entry("brng", "bring"),
            Map.entry("telaport", "teleport"), Map.entry("teliport", "teleport"), Map.entry("teleprt", "teleport"),
            Map.entry("telport", "teleport"), Map.entry("wanna", "want to"), Map.entry("plz", "please"),
            Map.entry("pls", "please"), Map.entry("mi", "me"), Map.entry("bak", "back"), Map.entry("mah", "my"));

    private static final String FILL = "(?:moddy|please|ok|okay|so|um|hey|now|again|right now|quick|quickly)";
    private static final Pattern ASKS = Pattern.compile("(?:" + FILL + " )*"
            + "(?:(?:can you|could you|will you|i want to|i would like to|let me|i need to) )?"
            + "(?:(?:take|bring|send|teleport|tp|warp|zap|get) (?:me )?|(?:go|travel|fly|warp|teleport|tp|get|head) )"
            + "(?:back |home |right |straight )?(?:to |into |inside |over to )?my (.+?)(?: " + FILL + ")*");

    /** #401: the same going words to a place that is not his ("take me to the sky temple", "go to a dreamland"). */
    private static final Pattern PLACE = Pattern.compile("(?:" + FILL + " )*"
            + "(?:(?:can you|could you|will you|i want to|i would like to|let me|i need to) )?"
            + "(?:(?:take|bring|send|teleport|tp|warp|zap|get) (?:me )?|(?:go|travel|fly|warp|teleport|tp|get|head) )"
            + "(?:right |straight )?(?:to |into |inside |over to )(?:a |an |the |some )?(.+?)(?: " + FILL + ")*");

    /**
     * #401: the place the whole wish asks to go to when it is not one of his things ("sky temple" in "take me to the sky
     * temple"), or null. Python {@code visit_place_target}; the shared cases are {@code visit-asks.json}'s {@code places}.
     */
    public static String placeTarget(String words) {
        String c = canon(words);
        if (target(words) != null) {
            return null;
        }
        Matcher m = PLACE.matcher(c);
        if (!m.matches()) {
            return null;
        }
        String x = m.group(1).strip();
        return x.isEmpty() || x.startsWith("my ") || x.split(" ").length > 4 ? null : x;
    }

    /** The words as the pattern reads them: lower case, punctuation gone, a child's spellings read. */
    static String canon(String words) {
        String s = words == null ? "" : words.toLowerCase(Locale.ROOT).replace('’', '\'');
        List<String> out = new ArrayList<>();
        for (String t : s.split("[^a-z0-9']+")) {
            t = t.replaceAll("'", "");
            if (!t.isEmpty()) {
                out.add(SPELT.getOrDefault(t, t));
            }
        }
        return String.join(" ", out);
    }

    /** The thing the whole wish asks to go to ("castle", "big tower"), or null when it does not ask that. */
    public static String target(String words) {
        Matcher m = ASKS.matcher(canon(words));
        if (!m.matches()) {
            return null;
        }
        String x = m.group(1).replaceFirst("^(?:own |very own )", "").strip();
        return x.isEmpty() || x.split(" ").length > 4 ? null : x;
    }

    /**
     * Does {@code name} (his building's) answer {@code said} (the words he typed for it)? Every word he typed is in the
     * name, as it is or one letter off ("castel" for "castle"), or the whole name is in his words.
     */
    public static boolean names(String said, String name) {
        String a = BuilderTree.normal(said == null ? "" : said);
        String b = BuilderTree.normal(name == null ? "" : name);
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        if ((" " + a + " ").contains(" " + b + " ")) {
            return true;
        }
        List<String> theirs = List.of(b.split(" "));
        for (String w : a.split(" ")) {
            boolean found = false;
            for (String n : theirs) {
                if (n.equals(w) || n.equals(w + "s") || w.equals(n + "s") || (w.length() >= 4 && near(w, n))) {
                    found = true;
                    break;
                }
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    /** One letter changed, added, dropped, or two swapped. */
    static boolean near(String a, String b) {
        if (Math.abs(a.length() - b.length()) > 1) {
            return false;
        }
        int[] prev = new int[b.length() + 1];
        int[] prev2 = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
                if (i > 1 && j > 1 && a.charAt(i - 1) == b.charAt(j - 2) && a.charAt(i - 2) == b.charAt(j - 1)) {
                    cur[j] = Math.min(cur[j], prev2[j - 2] + 1);
                }
            }
            int[] t = prev2;
            prev2 = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()] <= 1;
    }
}
