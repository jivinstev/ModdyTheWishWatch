package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * What a Crafter is told when his typed words read like a change of one of his things that will not be made here. Pure:
 * the words only, from what the re-wish reader read ({@link RewishReader.Answer}). Every line says what the reader thought
 * he meant (which thing, and the change where it read one), so he can tell a wrong guess from a change the Builder lacks.
 */
public final class RewishSay {
    private RewishSay() {
    }

    /** The most unread words quoted back to him: past that it is a sentence of his, not the change it missed. */
    public static final int QUOTE_WORDS = 4;

    /** Plain words for a step up and down of an ordered slot. */
    private static final Map<String, String[]> STEPS = Map.of(
            "size", new String[] {"bigger", "smaller"},
            "strength", new String[] {"stronger", "weaker"},
            "speed", new String[] {"faster", "slower"},
            "floors", new String[] {"taller", "shorter"},
            "fill", new String[] {"make more at a time", "make fewer at a time"});

    /** "your Tumble", "your creature", or "your last wish" when the reader names neither. */
    public static String thing(String name, String kind) {
        if (name != null && !name.isBlank()) {
            return "your " + name.strip();
        }
        if (kind != null && !kind.isBlank() && !kind.contains(":")) {
            return "your " + kind.strip().replace('_', ' ').toLowerCase(Locale.ROOT);
        }
        return "your last wish";
    }

    /** The change the reader read, in plain words ("bigger, with flies"), or "" when it read none. */
    public static String change(List<BuilderEdit.Op> ops) {
        List<String> said = new ArrayList<>();
        for (BuilderEdit.Op op : ops) {
            String w = switch (op.verb()) {
                case STEP -> {
                    String[] s = STEPS.get(op.slot());
                    yield s != null ? (op.by() >= 0 ? s[0] : s[1])
                            : (op.by() >= 0 ? "more " : "less ") + plain(op.slot());
                }
                case ADD -> "with " + plain(op.value());
                case REMOVE -> "without " + plain(op.value());
                default -> op.slot().equals(BuilderFlow.DETAIL) ? "more detailed" : plain(op.value());
            };
            if (!w.isBlank() && !said.contains(w)) {
                said.add(w);
            }
        }
        return String.join(", ", said);
    }

    /** A value's id as a word: "power:flies" → "flies", "ingredient:minecraft:sugar" → "sugar". */
    static String plain(String id) {
        if (id == null) {
            return "";
        }
        String s = id.strip();
        int c = s.lastIndexOf(':');
        return (c >= 0 ? s.substring(c + 1) : s).replace('_', ' ').toLowerCase(Locale.ROOT);
    }

    /** It reads as a change of his thing, but it read no change the Builder can make: new wishes from his words follow. */
    public static String cant(String thing, List<String> unread) {
        String what = unread.isEmpty() || unread.size() > QUOTE_WORDS ? "" : " (\"" + String.join(" ", unread) + "\")";
        return "I think you're trying to change " + thing + what + ", but I can't make that change. "
                + "Here are some new wishes from your words instead!";
    }

    /** It might be a change of his thing, or a wish for something new: new wishes from his words follow. */
    public static String unsure(String thing) {
        return "I wasn't sure if you wanted to change " + thing + " or wish for something new, "
                + "so here are some new wishes from your words!";
    }

    /** A change the Builder CAN make, with instant changes off on this world: where to make it. */
    public static String changeHere(String thing, List<BuilderEdit.Op> ops) {
        String c = change(ops);
        return "I think you want " + thing + (c.isEmpty() ? " changed" : " " + c)
                + ". Changes by typing are off here, so open your wish watch, press ✦ Browse Moddy's Parts, "
                + "and make it again with that change!";
    }
}
