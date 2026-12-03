package com.moddingfromamod.datapack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.moddingfromamod.datapack.ItemActionAudit.Signal;

/** The audit behind {@code ItemActionAuditGameTest} (#240), against the real table and a table with a row dropped. */
class ItemActionAuditTest {

    private static Map<String, Set<Signal>> sample() {
        Map<String, Set<Signal>> m = new LinkedHashMap<>();
        m.put("minecraft:goat_horn", Set.of(Signal.OWN_USE));
        m.put("minecraft:bow", Set.of(Signal.OWN_USE));
        m.put("minecraft:cookie", Set.of(Signal.CONSUMABLE));
        m.put("minecraft:shield", Set.of(Signal.BLOCKS_ATTACKS));
        m.put("minecraft:diamond_helmet", Set.of(Signal.SWAPPABLE_EQUIP));
        m.put("minecraft:iron_spear", Set.of(Signal.KINETIC_WEAPON));
        m.put("minecraft:stick", Set.of());
        m.put("minecraft:wooden_hoe", Set.of());   // tilling is a click on a block: not a signal
        return m;
    }

    @Test
    void theRealTableKnowsEveryItemInTheSample() {
        assertEquals(List.of(), ItemActionAudit.missing(sample(), ItemTriggers::actionOf));
    }

    @Test
    void aDroppedRowIsNamed() {
        Function<String, String> withoutHorn =
                id -> "minecraft:goat_horn".equals(id) ? ItemTriggers.NONE : ItemTriggers.actionOf(id);
        List<String> missing = ItemActionAudit.missing(sample(), withoutHorn);
        assertEquals(List.of("minecraft:goat_horn: its class has its own use"), missing);
        String report = ItemActionAudit.report(missing);
        assertTrue(report.contains("minecraft:goat_horn") && report.contains("trigger-compat.json"), report);
    }

    @Test
    void anItemWithNoSignalIsNeverNamed() {
        assertEquals(List.of(), ItemActionAudit.missing(Map.of("minecraft:stick", Set.of()), id -> ItemTriggers.NONE));
    }

    @Test
    void everySignalOfAnItemIsGiven() {
        List<String> m = ItemActionAudit.missing(
                Map.of("minecraft:x", Set.of(Signal.CONSUMABLE, Signal.OWN_USE)), id -> ItemTriggers.NONE);
        assertEquals(List.of("minecraft:x: its class has its own use, it is consumed"), m);
    }
}
