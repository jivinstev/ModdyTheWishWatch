package com.moddingfromamod.wish;

/**
 * <b>Which magic a player chose for their typed wishes</b>: the wish box's dropdown and the 📖 page's tile, one setting,
 * kept on their shelf under the {@link #wire} word.
 *
 * <p>Three choices, because two different things were one: "answer fast, and ask the Magician when you are not sure"
 * ({@link #APPRENTICE_FIRST}) may still use AI, and a player who wants none needs a choice that never does
 * ({@link #APPRENTICE_ONLY}): nothing they type is handed on, and no page offers to. Pure.
 */
public enum WishMagic {
    /** Every typed wish goes to the Magician's model. */
    MAGICIAN("magician", true),
    /** The Apprentice answers when it is sure; anything else goes on to the Magician. */
    APPRENTICE_FIRST("apprentice", true),
    /** The Apprentice, and nothing else, ever: no generative AI. */
    APPRENTICE_ONLY("apprentice_only", false);

    private final String wire;
    private final boolean mayUseAi;

    WishMagic(String wire, boolean mayUseAi) {
        this.wire = wire;
        this.mayUseAi = mayUseAi;
    }

    /** The word it is stored and sent as: one command word, never changed once shipped (it is on players' shelves). */
    public String wire() {
        return wire;
    }

    /** May a wish typed under this choice reach a generative model? */
    public boolean mayUseAi() {
        return mayUseAi;
    }

    /** The next choice, as the 📖 page's tile turns through them. */
    public WishMagic next() {
        return values()[(ordinal() + 1) % values().length];
    }

    /** The choice a word names, or null. {@code wizard} is the Magician's word before the rename. */
    public static WishMagic of(String wire) {
        for (WishMagic m : values()) {
            if (m.wire.equals(wire)) {
                return m;
            }
        }
        return "wizard".equals(wire) ? MAGICIAN : null;
    }
}
