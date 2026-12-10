package com.moddingfromamod.wish.reveal;

/**
 * <b>The item's glint and its name as a title</b> (private #3064), decided without a game. Pure: no Minecraft, so which
 * items get a title, the star's size and who sees whose title are unit-tested ({@code ItemGlintTest}).
 *
 * <p>The item handoff ({@code Handoffs.ItemPop}) keeps its pop, spin and flight. At the moment the item reaches full
 * size ({@link PillarLook#ITEM_SPIN}) a white four-point star flashes on it (two thin bars that always face whoever
 * looks), with sparks, a flash and dust in the wisher's colour, and, when the item has a name of its own, that name
 * shows as a title in the wisher's colour ("FIREBALL SWORD!"), fitted to the screen by the same rule creature titles
 * use ({@link CreatureTitle}). The owner's note on the prototype was "bigger star": the bars are twice the prototype's.
 */
public final class ItemGlint {

    private ItemGlint() {
    }

    // ---- the star ---------------------------------------------------------------------------------------------------

    /** The star's bars are this glyph (a full block), white, drawn as text: never a text background. */
    public static final String STAR_GLYPH = "\u2588";
    public static final int STAR_RGB = 0xFFFFFF;
    /** The bars' text background: fully transparent (0), never the client's default translucent grey. */
    public static final int STAR_BACKGROUND = 0;
    /** The glyph's size at scale 1, in blocks (4 × 8 pixels at 1/40 of a block), and how far its foot is up the line. */
    public static final float GLYPH_W = 0.1f;
    public static final float GLYPH_H = 0.2f;
    public static final float GLYPH_FOOT = 0.0f;

    /** The star's long (across) and short (up) bars, and how thick they are, in blocks: twice the prototype's. */
    public static final float STAR_ACROSS = 3.75f;
    public static final float STAR_UP = 2.5f;
    public static final float STAR_THICK = 0.1f;
    /** It flashes on over this many ticks, holds, fades over {@link #STAR_FADE} from {@link #STAR_FADE_AT}, and goes. */
    public static final int STAR_ON = 2;
    public static final int STAR_FADE_AT = 3;
    public static final int STAR_FADE = 5;
    public static final int STAR_GONE = 10;
    /** The glint's particles: end-rod sparks, electric sparks, the wisher's dust (no flash particle: the star is it). */
    public static final int SPARKS = 10;
    public static final int ELECTRIC = 6;
    public static final int DUST = 10;

    /** The particles the glint sends in its tick: inside one handoff's allowance. */
    public static int particles() {
        return SPARKS + ELECTRIC + DUST;
    }

    // ---- the title --------------------------------------------------------------------------------------------------

    /**
     * The name to show for an item, or null for none. A name of its own: the custom name, else an item name the wish
     * set; else, for one mod item given alone, its own name from the mod's language data. Never for a plain vanilla item
     * or for a stack of more than one (the "×64" label already says what it is, and "ARROW!" reads as a mistake), and
     * never a name that is only its untranslated key.
     *
     * @param customName    the stack's custom name, or null
     * @param setItemName   an item name the wish set on it (its own patch, not the item's default), or null
     * @param namespace     the item's id namespace ({@code minecraft} for a vanilla item)
     * @param hoverName     the name the game reads for it, in English on the server
     * @param translationKey the key that name came from, or null when it is not a translated name
     * @param count         how many
     */
    public static String nameFor(String customName, String setItemName, String namespace, String hoverName,
                                 String translationKey, int count) {
        if (count > 1) {
            return null;
        }
        if (usable(customName, null)) {
            return customName.strip();
        }
        if (usable(setItemName, null)) {
            return setItemName.strip();
        }
        if (namespace != null && !"minecraft".equals(namespace) && usable(hoverName, translationKey)) {
            return hoverName.strip();
        }
        return null;
    }

    private static boolean usable(String name, String key) {
        return name != null && !name.isBlank() && (key == null || !name.strip().equals(key));
    }

    // ---- whose title wins -------------------------------------------------------------------------------------------

    /** A player's own wish's title is his for this long: someone else's title does not replace it meanwhile. */
    public static final long OWN_TITLE_MS = 3_000;

    /**
     * May a title be sent to a player now? His own wish's title always; someone else's only when no title of his own
     * was sent in the last {@link #OWN_TITLE_MS} ({@code ownSentMs} is when his last one was, or a negative number).
     */
    public static boolean sends(boolean own, long nowMs, long ownSentMs) {
        return own || ownSentMs < 0 || nowMs - ownSentMs >= OWN_TITLE_MS;
    }
}
