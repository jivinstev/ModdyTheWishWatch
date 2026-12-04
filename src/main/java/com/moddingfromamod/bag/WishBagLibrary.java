package com.moddingfromamod.bag;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * <b>The Wish Bag as the library</b> (#203 step 3), behind the {@link #KNOB} setting, on by default since it was
 * measured on Java and a Bedrock phone (owner, 2026-12-04). With it on, a hotbar wish in the bag is an <b>endless source</b>: its cell is a stack of
 * {@link #STACK}, taking from it (any vanilla move: pick up, half, shift-click, a number key, a drag) gives a copy to
 * hold and the cell fills back up; putting a wish back simply returns it (it joins the one already there, never a
 * second cell). A held copy is used up one wish at a time, so the count in the hand is a convenience, not a limit: a
 * world that limits wishes still does it where it always has, when the wish fires.
 *
 * <p>This class is the rule for the bag's list after a click ({@link #settle}), pure: an entry is any {@code T} (an
 * {@code ItemStack} in the game, a record in the tests). {@link WishBagMenu} runs every click as vanilla runs it,
 * reconciles the page ({@link WishBagPages#reconcile}), then settles the wishes with this.
 */
public final class WishBagLibrary {

    private WishBagLibrary() {
    }

    /** The setting: {@code on} (the default) makes the bag the library; {@code off} keeps it as it was. */
    public static final String KNOB = com.moddingfromamod.config.SettingsCatalog.BAG_LIBRARY;

    /** How many uses a stack taken from the library holds. */
    public static final int STACK = 16;

    /**
     * The system property that sets it on a server, where the setting has no line in the server's file:
     * {@code -Dmoddingfromamod.bag.library=off} (a dev run's {@code -Ptestprops="bag.library=off"}). It wins over the
     * setting, as {@code BuilderSettings.BROWSE_PROPERTY} does.
     */
    public static final String PROPERTY = "moddingfromamod.bag.library";

    /** Is the library on? ON when unset. */
    public static boolean on() {
        Boolean t = forTest;
        if (t != null) {
            return t;
        }
        String p = System.getProperty(PROPERTY);
        if (p != null) {
            return "on".equalsIgnoreCase(p.trim()) || "true".equalsIgnoreCase(p.trim());
        }
        return "on".equals(com.moddingfromamod.config.ModdySettings.get(KNOB).orElse("on"));
    }

    private static volatile Boolean forTest;

    /** Test seam: on, off, or null for the setting. */
    public static void onForTest(Boolean on) {
        forTest = on;
    }

    /**
     * The bag after a click, with its wishes settled: every wish that was in it before is still in it, where it was;
     * a wish put in that it already held is the same one, not a second; a wish new to it goes to the front; every wish
     * is a full stack. Everything that is not a wish is exactly as {@code reconciled} has it.
     *
     * @param before     the bag before the click, newest first
     * @param reconciled the bag as the click left it ({@link WishBagPages#reconcile})
     * @param recipe     an entry's wish (its recipe), or null for a thing that is not a wish
     * @param full       a wish entry as a full library stack
     */
    public static <T> List<T> settle(List<T> before, List<T> reconciled, Function<T, String> recipe, UnaryOperator<T> full) {
        // the wishes before, once each, at the index each first held
        Map<String, Integer> at = new LinkedHashMap<>();
        Map<String, T> was = new LinkedHashMap<>();
        for (int i = 0; i < before.size(); i++) {
            String r = recipe.apply(before.get(i));
            if (r != null && !at.containsKey(r)) {
                at.put(r, i);
                was.put(r, before.get(i));
            }
        }
        List<T> fresh = new ArrayList<>();          // wishes new to the bag, in the order they arrived
        Set<String> freshSeen = new HashSet<>();
        List<T> rest = new ArrayList<>();           // every entry that is not a wish
        for (T e : reconciled) {
            String r = recipe.apply(e);
            if (r == null) {
                rest.add(e);
            } else if (!at.containsKey(r) && freshSeen.add(r)) {
                fresh.add(full.apply(e));
            }
        }
        List<T> out = new ArrayList<>(rest);
        // the wishes it held go back where they were, in index order, so a take leaves the cell as it was
        for (Map.Entry<String, Integer> e : at.entrySet()) {
            out.add(Math.min(e.getValue(), out.size()), full.apply(was.get(e.getKey())));
        }
        out.addAll(0, fresh);
        return out;
    }
}
