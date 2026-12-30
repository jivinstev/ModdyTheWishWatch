package com.moddingfromamod.wishbuilder;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * <b>What "Extra detailed" does to every other choice on a creature's pages.</b> A detailed creature is made by a
 * maker that draws a whole new body ({@code DetailedSculpt.merged} drops what was built on the fast one), so every
 * slot of a sculpted creature's form needs one written answer for it: {@link Answer#HONOURED} (the detailed creature
 * does it as the fast one does), or {@link Answer#OFF} with the words the child reads. Nothing may be dropped without
 * a word. {@code DetailedSlotsTest} fails a slot of the form with no row, a row for a slot that is gone, an OFF row with
 * no words, and an OFF row the Builder still sends.
 *
 * <p>Slots come OFF -> HONOURED as a mechanism for them is built and checked by eye on a detailed creature (parts by a
 * remake from words, colours on the mesh); the plan is the private repository's research on detailed creatures.
 */
public final class DetailedSlots {

    private DetailedSlots() {
    }

    /** How a detailed creature answers a slot. */
    public enum Answer {
        /** Done as on the fast creature: it lives on the carrier, or the maker gets it. */
        HONOURED,
        /** Not done on a detailed creature: the Builder does not offer it with detail on, and says so. */
        OFF
    }

    /** {@code words}: what the child reads, for an OFF row (else empty). */
    public record Row(Answer answer, String words) {
    }

    /** The form these rows answer for: a ready-made creature or a Builder body (BuilderTree's form id). */
    public static final String FORM = "creature/ready";

    /** The second line of the "Extra detailed" tile when parts were added. */
    static final String PARTS_WORDS = "Added parts are left off";

    /** The tune dialog's Colours is not shown with detail on; the tile says so on its own line. */
    static final String COLOUR_WORDS = "Keeps its own colours";

    /** The tune dialog's Size is not shown with detail on. */
    static final String SIZE_WORDS = "Stays its own size";

    public static final Map<String, Row> ROWS = new LinkedHashMap<>();

    private static void row(String slot, Answer a, String words) {
        ROWS.put(slot, new Row(a, words));
    }

    static {
        row("from", Answer.HONOURED, "");          // the body; a vehicle is offered no detail (BuilderFlow.detailed)
        row("detail", Answer.HONOURED, "");        // the slot itself
        row("powers", Answer.HONOURED, "");        // on the carrier
        row("temper", Answer.HONOURED, "");        // on the carrier
        row("abilities", Answer.HONOURED, "");     // apply_effect calls, on the carrier
        row("foe", Answer.HONOURED, "");           // whom "Fights..." fights, on the carrier
        row("speed", Answer.HONOURED, "");         // on the carrier
        row("strength", Answer.HONOURED, "");      // health and damage, on the carrier
        row("count", Answer.HONOURED, "");         // copies of the one detailed creature
        row("mobsize", Answer.OFF, SIZE_WORDS);    // the mesh does not follow the rig's scale yet
        row("parts", Answer.OFF, PARTS_WORDS);
        row("scheme", Answer.OFF, COLOUR_WORDS);
    }

    /** The "Extra detailed" tile's lines: its wait, then what it leaves as it is. */
    static List<String> tileLines(boolean partsAdded) {
        return partsAdded
                ? List.of(BuilderFlow.DETAIL_LINE, PARTS_WORDS, COLOUR_WORDS + ", " + SIZE_WORDS.toLowerCase(java.util.Locale.ROOT))
                : List.of(BuilderFlow.DETAIL_LINE, COLOUR_WORDS + ", " + SIZE_WORDS.toLowerCase(java.util.Locale.ROOT));
    }
}
