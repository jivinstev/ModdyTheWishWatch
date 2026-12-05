package com.moddingfromamod.bag;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** #360: which built-in wishes go into his Wish Bag, once. */
class BagStarterSeedTest {

    private static final List<String> LIBRARY = List.of("starter_a", "starter_b", "starter_c", "starter_d");

    @Test
    void aFreshBagGetsEveryOneInTheLibrarysOrder() {
        var plan = BagStarterSeed.plan(LIBRARY, Set.of(), Set.of(), Set.of(), id -> true);
        assertEquals(LIBRARY, plan.add());
        assertEquals(List.of(), plan.record());
    }

    @Test
    void oneAlreadyGivenIsNeverGivenAgainBinnedOrNot() {
        var plan = BagStarterSeed.plan(LIBRARY, Set.of("starter_b", "starter_c"), Set.of("starter_c"), Set.of(),
                id -> true);
        assertEquals(List.of("starter_a", "starter_d"), plan.add());
        assertEquals(List.of(), plan.record());
        var again = BagStarterSeed.plan(LIBRARY, Set.copyOf(LIBRARY), Set.of(), Set.of(), id -> true);
        assertTrue(again.isEmpty(), "a bag given every one: nothing to do, " + again);
    }

    @Test
    void oneHeAlreadyHoldsOrTookOffHisWatchIsRecordedNotDoubled() {
        var plan = BagStarterSeed.plan(LIBRARY, Set.of(), Set.of("starter_a"), Set.of("starter_c"), id -> true);
        assertEquals(List.of("starter_b", "starter_d"), plan.add());
        assertEquals(List.of("starter_a", "starter_c"), plan.record());
    }

    @Test
    void oneTheWorldWillNotMakeIsLeftOutAndAskedAgainNextTime() {
        List<String> asked = new ArrayList<>();
        var plan = BagStarterSeed.plan(LIBRARY, Set.of("starter_a"), Set.of("starter_b"), Set.of(), id -> {
            asked.add(id);
            return !id.equals("starter_c");
        });
        assertEquals(List.of("starter_d"), plan.add());
        assertEquals(List.of("starter_b"), plan.record(), "a hidden or locked one is not recorded");
        assertEquals(List.of("starter_c", "starter_d"), asked, "the world is asked only of one that would go in");
    }

    @Test
    void aRepeatedOrBlankIdIsTakenOnce() {
        var plan = BagStarterSeed.plan(List.of("starter_a", "", "starter_a"), Set.of(), Set.of(), Set.of(), id -> true);
        assertEquals(List.of("starter_a"), plan.add());
    }
}
