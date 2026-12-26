package com.moddingfromamod.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Gate A: the one join-pack policy (docs/MESH_CREATURES.md, "Join packs"). Closed bundles a client keeps cached never
 * change while anybody plays; a new thing touches only the recent bundle; a full recent bundle closes as it is; a mostly
 * unoffered closed bundle is opened up only when nobody is on; only what the world used within the window is offered,
 * and a thing a platform loads at runtime is never bundled.
 */
class BundlePolicyTest {

    static final BundlePolicy.Rules RULES = new BundlePolicy.Rules(32, 30);

    static List<String> ids(int from, int to) {
        List<String> out = new ArrayList<>();
        for (int i = from; i < to; i++) {
            out.add(String.format("c%016x", i));
        }
        return out;
    }

    static List<String> keys(List<BundlePolicy.Bundle> plan) {
        return plan.stream().map(BundlePolicy.Bundle::key).toList();
    }

    @Test
    void sixtyThingsAreOneClosedBundleAndOneRecent() {
        var plan = BundlePolicy.plan(List.of(), ids(0, 60), false, RULES);
        assertEquals(2, plan.size());
        assertTrue(plan.get(0).closed());
        assertEquals(RULES.bundleSize(), plan.get(0).ids().size());
        assertFalse(plan.get(1).closed());
        assertEquals(60 - RULES.bundleSize(), plan.get(1).ids().size());
    }

    @Test
    void aNewThingChangesOnlyTheRecentBundle() {
        var before = BundlePolicy.plan(List.of(), ids(0, 60), false, RULES);
        List<String> live = new ArrayList<>(ids(0, 60));
        live.add(String.format("c%016x", 999));
        var after = BundlePolicy.plan(before, live, false, RULES);
        assertEquals(before.get(0).key(), after.get(0).key(), "the closed bundle a client holds is the same pack");
        assertTrue(after.get(1).ids().contains(String.format("c%016x", 999)));
        assertNotEquals(before.get(1).key(), after.get(1).key());
    }

    @Test
    void aFullRecentBundleClosesAsItIsSoClientsAlreadyHoldIt() {
        var before = BundlePolicy.plan(List.of(), ids(0, RULES.bundleSize() - 1), false, RULES);
        assertFalse(before.get(0).closed());
        List<String> live = ids(0, RULES.bundleSize());
        var full = BundlePolicy.plan(before, live, false, RULES);
        assertEquals(1, full.size());
        assertTrue(full.get(0).closed());
        assertEquals(new BundlePolicy.Bundle(false, live).key(), full.get(0).key(),
                "named by its content: the recent bundle a client downloaded is this closed one");
    }

    @Test
    void aClosedBundleIsOpenedUpOnlyWhenNobodyIsOnAndItIsMostlyUnoffered() {
        var before = BundlePolicy.plan(List.of(), ids(0, 40), false, RULES);
        String closed = before.get(0).key();
        List<String> live = new ArrayList<>(ids(0, 40));
        live.removeAll(ids(0, 20));          // 20 of the closed bundle's 32 no longer offered
        live.addAll(ids(100, 120));
        var playing = BundlePolicy.plan(before, live, false, RULES);
        assertEquals(closed, playing.get(0).key(), "not while anybody plays");
        var quiet = BundlePolicy.plan(before, live, true, RULES);
        assertFalse(keys(quiet).contains(closed), "more than half unoffered and nobody on: opened up");
        assertEquals(live.size(), quiet.stream().mapToInt(b -> b.ids().size()).sum(), "every offered thing once");
        List<String> few = new ArrayList<>(ids(0, 40));
        few.removeAll(ids(0, 10));           // only 10 of 32 gone: kept even when nobody is on
        assertEquals(closed, BundlePolicy.plan(before, few, true, RULES).get(0).key());
    }

    @Test
    void thePlanReadsBackAsWritten() {
        var plan = BundlePolicy.plan(List.of(), ids(0, 70), false, RULES);
        String text = BundlePolicy.write(plan, b -> "p_" + b.key());
        assertEquals(plan, BundlePolicy.read(text, b -> "p_" + b.key()));
        assertEquals(List.of(), BundlePolicy.read(text.replace("p_", "q_"), b -> "p_" + b.key()),
                "a line whose name is not its content's is not ours");
    }

    @Test
    void onlyWhatTheWorldUsedWithinTheWindowIsOffered() {
        List<String> all = ids(0, 10);
        Map<String, String> idOf = Map.of("dragon", String.format("c%016x", 3));
        Map<String, Long> used = new HashMap<>();
        used.put("dragon", 1000L);                                   // a key that names another id: its current one
        used.put(String.format("c%016x", 5), 990L);                  // an id, 10 days ago
        used.put(String.format("c%016x", 7), 900L);                  // not for 100 days: no longer offered
        used.put("gone", 1000L);                                     // nothing exists for it: nothing
        assertEquals(List.of(String.format("c%016x", 3), String.format("c%016x", 5)),
                BundlePolicy.offered(used, 1000L, idOf, all, Set.of(), id -> BundlePolicy.Need.PACK, RULES));
        assertEquals(List.of(String.format("c%016x", 1), String.format("c%016x", 3), String.format("c%016x", 5)),
                BundlePolicy.offered(used, 1000L, idOf, all, Set.of(String.format("c%016x", 1)),
                        id -> BundlePolicy.Need.PACK, RULES), "an always-offered thing, whatever the record says");
        assertEquals(List.of(String.format("c%016x", 5)),
                BundlePolicy.offered(used, 1000L, idOf, all, Set.of(),
                        id -> id.endsWith("3") ? BundlePolicy.Need.RUNTIME : BundlePolicy.Need.PACK, RULES),
                "a thing this platform loads at runtime is never bundled");
        assertEquals(used, BundlePolicy.readUsed(BundlePolicy.writeUsed(used)));
    }

    @Test
    void aUseSaysWhatItChanged() {
        Map<String, Long> used = new HashMap<>();
        assertEquals(BundlePolicy.Use.NEWLY_OFFERED, BundlePolicy.use(used, "a", 100, RULES));
        assertEquals(BundlePolicy.Use.SAME_DAY, BundlePolicy.use(used, "a", 100, RULES), "nothing to write");
        assertEquals(BundlePolicy.Use.STILL_OFFERED, BundlePolicy.use(used, "a", 120, RULES));
        assertEquals(BundlePolicy.Use.NEWLY_OFFERED, BundlePolicy.use(used, "a", 200, RULES),
                "past the window it had left the packs: plan again");
        assertEquals(200L, used.get("a"));
    }

    @Test
    void rulesAreChecked() {
        assertThrows(IllegalArgumentException.class, () -> new BundlePolicy.Rules(0, 30));
        assertThrows(IllegalArgumentException.class, () -> new BundlePolicy.Rules(16, -1));
    }
}
