package com.moddingfromamod.species;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.List;
import java.util.Locale;

/**
 * <b>A creature's quality, decided without Minecraft</b>: whether {@code sculpt_creature} was asked for a detailed
 * creature, how a {@link DetailedCreatures} maker's shape replaces the fast one, the words the bar says while a maker
 * works when it says none of its own, and what the agent is told. {@code DetailedSculptRun} carries it out.
 *
 * <p>Fast is the default, everywhere: a detailed creature is made only when the player asked for detail in so many
 * words (or picked "Detail: Detailed" in the Builder), because it makes the player wait about a minute and a half.
 */
public final class DetailedSculpt {

    private DetailedSculpt() {
    }

    /** The argument's name. */
    public static final String ARG = "quality";

    /** How a creature is made. */
    public enum Quality {
        /** The ordinary sculpt, in seconds. The default. */
        FAST("fast"),
        /** A detailed creature, from a {@link DetailedCreatures} maker where a server provides one. */
        HIGH("high");

        public final String word;

        Quality(String word) {
            this.word = word;
        }
    }

    /** The values the schema offers, default first. */
    public static final List<String> WORDS = List.of(Quality.FAST.word, Quality.HIGH.word);

    /** {@code quality} as given: {@code "high"} (any case) is {@link Quality#HIGH}; anything else, or none, is fast. */
    public static Quality of(JsonElement e) {
        if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()) {
            return Quality.FAST;
        }
        return e.getAsString().strip().toLowerCase(Locale.ROOT).equals(Quality.HIGH.word) ? Quality.HIGH : Quality.FAST;
    }

    /** {@link #of(JsonElement)} for a call's arguments. */
    public static Quality of(JsonObject args) {
        return args == null ? Quality.FAST : of(args.get(ARG));
    }

    /** The shape keys a maker's answer may set; everything else stays what the call said. */
    public static final List<String> SHAPE_KEYS = List.of("parts", "kits", "palette", "scale");

    /**
     * <b>The creature's whole shape, when its maker hangs only a few bones of it</b>: an array of parts in
     * {@code sculpt_creature}'s part format, optional in a maker's answer. A maker that draws its creature by other
     * means gives {@code parts} as the few bones to hang and animate (one box per moving part) and this as the whole
     * shape: the carrier, its size, its hit boxes, the seat on its back, the name plate's height and its movement
     * class are decided from it ({@code DisplayRig.spawn(level, at, yaw, rigParts, shapeParts, ...)}), and it is never
     * hung. It may be far over the 64 parts a rig hangs ({@code CreatureSculpt.parseShapeParts} reads up to 4096). Saved
     * in the creature's {@code sculpt.json}, so a reload gets the same carrier. Only a maker sets it: the core drops
     * it from any call ({@link #merged}, {@link #plain}), so the agent cannot.
     */
    public static final String FULL_SHAPE = "full_shape";

    /** The call's arguments as a fast sculpt reads them: no {@link #ARG}, and no {@link #FULL_SHAPE}. */
    public static JsonObject plain(JsonObject call) {
        if (call == null || !(call.has(ARG) || call.has(FULL_SHAPE))) {
            return call;
        }
        JsonObject out = call.deepCopy();
        out.remove(ARG);
        out.remove(FULL_SHAPE);
        return out;
    }

    /** The keys that build on the fast shape, dropped when a maker gives a whole body of {@code parts}. */
    static final List<String> FAST_SHAPE_ONLY = List.of("kits", "start_from", "reshape", "remove", "recolour");

    /** The longest the core waits for a maker before it makes the fast creature instead. */
    public static final long MAX_WAIT_MS = 4 * 60_000L;

    /**
     * The call's arguments with a maker's shape in place of the fast one. A maker that gives {@code parts} gives the
     * whole body, so what built on the fast body (its kits, a {@code start_from} base, a reshape, a removal, a recolour)
     * is dropped; then each of {@link #SHAPE_KEYS} the answer has replaces the call's, and its {@link #FULL_SHAPE} is
     * kept when it gives {@code parts} too (the call's own is always dropped). The id, the name, where it lands and
     * everything else stay the call's. {@code quality} is gone, so the shape is built once, as a fast sculpt is.
     */
    public static JsonObject merged(JsonObject call, JsonObject shape) {
        JsonObject out = call == null ? new JsonObject() : call.deepCopy();
        out.remove(ARG);
        out.remove(FULL_SHAPE);
        if (shape == null) {
            return out;
        }
        if (shape.has(FULL_SHAPE) && shape.get(FULL_SHAPE).isJsonArray()
                && shape.has("parts") && shape.get("parts").isJsonArray()) {
            out.add(FULL_SHAPE, shape.get(FULL_SHAPE).deepCopy());
        }
        if (shape.has("parts") && shape.get("parts").isJsonArray()) {
            FAST_SHAPE_ONLY.forEach(out::remove);
        }
        for (String k : SHAPE_KEYS) {
            if (shape.has(k) && !shape.get(k).isJsonNull()) {
                out.add(k, shape.get(k).deepCopy());
            }
        }
        return out;
    }

    /** The longest name the bar's own words carry before it says "creature" instead. */
    static final int MAX_NAME = 16;

    /**
     * The core's words for a point of a detailed creature's making, when its maker says none of its own (or says
     * something a child must not read): imagining it, sculpting it, teaching it to move, bringing it into the game.
     */
    public static String defaultWords(String name, double fraction) {
        String n = name == null ? "" : name.strip();
        String your = n.isEmpty() || n.length() > MAX_NAME ? "your creature" : "your " + n;
        double f = Double.isNaN(fraction) ? 0 : fraction;
        if (f < 0.25) {
            return "Imagining " + your + "...";
        }
        if (f < 0.5) {
            return "Sculpting " + your + " in 3D...";
        }
        if (f < 0.75) {
            return "Teaching " + your + " to walk...";
        }
        return "Bringing " + your + " into Minecraft...";
    }

    /**
     * A maker's words as a bar may show them: one line, no control characters, at most
     * {@code com.moddingfromamod.wish.WishPlan.MAX_LABEL} long. Blank in, blank out.
     */
    public static String cleanWords(String words, int maxLength) {
        if (words == null) {
            return "";
        }
        String w = words.replaceAll("[\\p{Cntrl}\\p{Cf}]+", " ").replaceAll("\\s+", " ").strip();
        return w.length() > maxLength ? w.substring(0, maxLength).strip() : w;
    }

    /** How a high-quality ask came out, for the agent's reply. */
    public enum Outcome {
        /** The maker made it detailed. */
        MADE,
        /** No maker here: the plain single-player game. */
        NOT_AVAILABLE,
        /** The maker said it could not make this one. */
        NOT_HANDLED,
        /** The maker took longer than {@link #MAX_WAIT_MS}, or failed. */
        FAILED,
        /** The wish was stopped while the maker worked. */
        STOPPED
    }

    /** What the agent reads after the sculpt's own reply. Never shown to the player. */
    public static String noteForAgent(Outcome outcome, String makerNote) {
        String extra = makerNote == null || makerNote.isBlank() ? "" : " " + makerNote.strip();
        return switch (outcome) {
            case MADE -> "\n\nMade in HIGH QUALITY: this is the detailed creature." + extra + " Its looks are "
                    + "finished: the parts you sent did not shape it, so sculpting it again with other parts or colours "
                    + "fixes nothing and makes the child wait again. Go on with the wish.";
            case NOT_AVAILABLE -> "\n\nHIGH QUALITY is not available here, so this is the standard creature, made "
                    + "the fast way. If the child asked for a detailed one, tell them it is the standard kind.";
            case NOT_HANDLED -> "\n\nThe detailed maker could not make this one, so this is the standard creature, "
                    + "made the fast way. It stands in for the detailed one, so this wish teaches no button (no "
                    + "template): the next wish for it asks for the detailed one again." + extra;
            case FAILED -> "\n\nThe detailed creature took too long, so this is the standard creature, made the "
                    + "fast way. Do not ask for high quality again for this wish. It stands in for the detailed one, so "
                    + "this wish teaches no button (no template): the next wish for it asks again.";
            case STOPPED -> "";
        };
    }
}
