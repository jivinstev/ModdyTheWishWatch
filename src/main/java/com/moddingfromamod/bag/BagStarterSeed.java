package com.moddingfromamod.bag;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

/**
 * <b>Which built-in wishes go into his Wish Bag, once</b> (#360). Pure: no Minecraft.
 *
 * <p>Every child's bag holds the built-in wishes ({@code starter-library/templates.json}) as ordinary bag wishes. Each
 * one is given ONCE per bag: a new child's at his first join, a child who had a bag before this at his next join. The
 * bag records every one it was given ({@link WishBagStore}'s {@code starters}), so one he bins is never put back. In
 * the library's order, at the END of his bag: his own wishes stay first, newest first.
 *
 * <p>For each built-in wish, in the library's order:
 * <ul>
 *   <li>already given to this bag: nothing (binned or not);</li>
 *   <li>already in his bag (he made it, or it was handed to him), or taken off his watch (a bin hides it): not put in,
 *       but recorded as given, so it never comes back after he bins it;</li>
 *   <li>not made on this world (it hides or locks it): not put in and NOT recorded, so it is put in on a later join if
 *       the world comes to allow it;</li>
 *   <li>otherwise: put in, and recorded.</li>
 * </ul>
 */
public final class BagStarterSeed {

    private BagStarterSeed() {
    }

    /**
     * What to do at a join.
     *
     * @param add    the wishes to put in, in the order they go in (the library's)
     * @param record the wishes to record as given without putting them in
     */
    public record Plan(List<String> add, List<String> record) {
        public boolean isEmpty() {
            return add.isEmpty() && record.isEmpty();
        }
    }

    /**
     * @param library    the built-in wishes' recipes, in the library's order
     * @param seeded     the ones this bag was already given
     * @param inBag      the recipes of the wishes already in his bag
     * @param hiddenByHim the recipes he took off his watch (a binned wish is one)
     * @param worldMakes would this world make it for him (asked only of a wish that would otherwise go in)
     */
    public static Plan plan(List<String> library, Set<String> seeded, Set<String> inBag, Set<String> hiddenByHim,
                            Predicate<String> worldMakes) {
        List<String> add = new ArrayList<>();
        List<String> record = new ArrayList<>();
        for (String id : new LinkedHashSet<>(library)) {
            if (id == null || id.isBlank() || seeded.contains(id)) {
                continue;
            }
            if (inBag.contains(id) || hiddenByHim.contains(id)) {
                record.add(id);
            } else if (worldMakes.test(id)) {
                add.add(id);
            }
        }
        return new Plan(List.copyOf(add), List.copyOf(record));
    }
}
