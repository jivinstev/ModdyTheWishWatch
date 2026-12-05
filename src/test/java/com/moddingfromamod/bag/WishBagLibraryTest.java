package com.moddingfromamod.bag;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** #203 step 3: the library's rule, on records. "w:x" is a wish (recipe x), anything else one of his things. */
class WishBagLibraryTest {

    /** An entry: its name and its count. */
    record E(String name, int n) {
        @Override
        public String toString() {
            return name + "×" + n;
        }
    }

    private static String wish(E e) {
        return e.name().startsWith("w:") ? e.name().substring(2) : null;
    }

    private static E full(E e) {
        return new E(e.name(), WishBagLibrary.STACK);
    }

    private static List<E> settle(List<E> before, List<E> after) {
        return WishBagLibrary.settle(before, after, WishBagLibraryTest::wish, WishBagLibraryTest::full);
    }

    private static final int F = WishBagLibrary.STACK;

    /** The page as vanilla left it, reconciled the way the menu does. */
    private static List<E> click(List<E> bag, List<E> after) {
        List<E> before = new ArrayList<>(bag);
        while (before.size() < WishBagPages.PER_PAGE) before.add(null);
        List<E> now = new ArrayList<>(after);
        while (now.size() < WishBagPages.PER_PAGE) now.add(null);
        return WishBagPages.reconcile(bag, 0, before, now, E::equals, e -> e == null ? 0 : e.n());
    }

    @Test
    void takingAWishLeavesItsCellFull() {
        List<E> bag = List.of(new E("sword", 1), new E("w:dragon", F), new E("w:castle", F));
        List<E> taken = click(bag, java.util.Arrays.asList(new E("sword", 1), null, new E("w:castle", F)));
        assertEquals(bag, settle(bag, taken), "the dragon's cell is full again, where it was");
        List<E> half = click(bag, List.of(new E("sword", 1), new E("w:dragon", F / 2), new E("w:castle", F)));
        assertEquals(bag, settle(bag, half), "half a stack taken: full again");
    }

    @Test
    void hisOwnThingsAreTakenAsBefore() {
        List<E> bag = List.of(new E("sword", 1), new E("w:dragon", F));
        List<E> taken = click(bag, java.util.Arrays.asList(null, new E("w:dragon", F)));
        assertEquals(List.of(new E("w:dragon", F)), settle(bag, taken), "a real thing taken out is gone from the bag");
    }

    @Test
    void aWishPutBackJoinsItsOwnAndANewOneGoesFirst() {
        List<E> bag = List.of(new E("sword", 1), new E("w:dragon", F));
        List<E> back = new ArrayList<>(List.of(new E("w:dragon", 3)));
        back.addAll(bag);
        assertEquals(bag, settle(bag, back), "never a second dragon cell");
        List<E> fresh = new ArrayList<>(List.of(new E("w:cat", 1)));
        fresh.addAll(bag);
        assertEquals(List.of(new E("w:cat", F), new E("sword", 1), new E("w:dragon", F)), settle(bag, fresh),
                "a wish new to the bag goes first, as a full stack");
    }

    @Test
    void aBagFilledBeforeTheLibraryIsSettledOnce() {
        List<E> old = List.of(new E("w:dragon", 1), new E("sword", 1), new E("w:dragon", 1));
        assertEquals(List.of(new E("w:dragon", F), new E("sword", 1)), settle(old, old),
                "one cell per wish, each full");
    }
}
