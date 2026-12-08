package com.moddingfromamod.wishbuilder;

import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * <b>"What do I do now?" typed into the wish box</b> (#3043 A7(b)): the Apprentice answers it the way the watch's
 * 📖 What do I do now? does, from his own goal list ({@code world/GoalGuide}), with no model and no make. Pure.
 *
 * <p>Only the WHOLE wish counts: "what do I do now" is the guide's, "what do I do with a saddle" is a question about a
 * saddle and is not. A few words that change nothing ("moddy", "please", "now", "help") may stand around it, and the
 * common ways a child spells the question words are read as those words ("wat", "whats", "nxt", "im stuk").
 *
 * <p>Its twin is {@code tools/apprentice_lib.py} {@code asks_next}; both are held to the cases in
 * {@code src/test/resources/apprentice/guide-asks.json}.
 */
public final class ApprenticeGuide {

    private ApprenticeGuide() {
    }

    /** A child's spelling of a question word, read as that word. */
    static final Map<String, String> SPELT = Map.ofEntries(
            Map.entry("wat", "what"), Map.entry("wut", "what"), Map.entry("wht", "what"), Map.entry("whta", "what"),
            Map.entry("waht", "what"), Map.entry("whatt", "what"), Map.entry("whats", "what is"), Map.entry("wats", "what is"),
            Map.entry("wuts", "what is"), Map.entry("im", "i am"), Map.entry("nxt", "next"), Map.entry("nex", "next"),
            Map.entry("nexxt", "next"), Map.entry("nxet", "next"), Map.entry("stuk", "stuck"), Map.entry("stcuk", "stuck"),
            Map.entry("shud", "should"), Map.entry("shoud", "should"), Map.entry("shold", "should"),
            Map.entry("sposed", "supposed"), Map.entry("suposed", "supposed"), Map.entry("supossed", "supposed"),
            Map.entry("sopposed", "supposed"), Map.entry("supposd", "supposed"), Map.entry("du", "do"), Map.entry("dew", "do"),
            Map.entry("noe", "now"), Map.entry("nw", "now"), Map.entry("i'm", "i am"), Map.entry("what's", "what is"));

    private static final String FILL = "(?:moddy|please|pls|plz|ok|okay|so|um|umm|hey|help|help me|now|then|here|again)";
    private static final String WHEN = "(?: now| next| then| here| after this| after that)?";
    private static final String CORE = "(?:"
            + "what (?:do|should|can|shall|must) i do" + WHEN
            + "|what (?:do|should) i do (?:now|next) moddy"
            + "|what (?:is|comes) next"
            + "|what now|what next"
            + "|what (?:am|was) i supposed to do" + WHEN
            + "|what (?:do|should) i (?:have|need|got) to do" + WHEN
            + "|what is my (?:next )?goal"
            + "|where (?:do|should) i go" + WHEN
            + "|i am stuck(?: what (?:do|should) i do" + WHEN + ")?"
            + ")";
    private static final Pattern ASKS = Pattern.compile("(?:" + FILL + " )*" + CORE + "(?: " + FILL + ")*");

    /** The words as the pattern reads them: lower case, punctuation gone, a child's spellings read. */
    static String canon(String words) {
        String s = words == null ? "" : words.toLowerCase(Locale.ROOT).replace('’', '\'');
        StringBuilder out = new StringBuilder();
        for (String t : s.split("[^a-z']+")) {
            t = t.replaceAll("^'+|'+$", "");
            if (t.isEmpty()) {
                continue;
            }
            String r = SPELT.getOrDefault(t, t.replace("'", ""));
            out.append(out.length() == 0 ? "" : " ").append(r);
        }
        return out.toString();
    }

    /** True when the whole wish asks what to do next. */
    public static boolean asks(String words) {
        String c = canon(words);
        return !c.isEmpty() && ASKS.matcher(c).matches();
    }
}
