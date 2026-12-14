package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.AbstractMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** Which changes are the wished-for kind of thing doing something, judged as a person would see it. */
class CauseEffectTest {

    static CauseEffect.Cell c(String id, int light, String... kv) {
        Map<String, String> m = new java.util.TreeMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(kv[i], kv[i + 1]);
        }
        return new CauseEffect.Cell("minecraft:" + id, m, light);
    }

    @Test
    void aLampCountsByItsLightWhateverTheBlock() {
        Set<String> k = CauseEffect.kinds(List.of("lamp"));
        assertEquals("lamp", CauseEffect.counts(k, c("redstone_lamp", 0, "lit", "false"), c("redstone_lamp", 15, "lit", "true")));
        // a datapack that swaps the lamp for glowstone as he climbs: the light came on, that is the lamp working
        assertEquals("lamp", CauseEffect.counts(k, c("redstone_lamp", 0, "lit", "false"), c("glowstone", 15)));
        // a lamp that changed nothing a person sees (a block update re-saved it) is not a change
        assertNull(CauseEffect.counts(k, c("redstone_lamp", 0, "lit", "false"), c("redstone_lamp", 0, "lit", "false")));
    }

    @Test
    void aDoorCountsOnceByItsLowerHalfAndPistonsMoveDoors() {
        Set<String> k = CauseEffect.kinds(List.of("door"));
        assertEquals("door", CauseEffect.counts(k, c("oak_door", 0, "half", "lower", "open", "false"),
                c("oak_door", 0, "half", "lower", "open", "true")));
        assertNull(CauseEffect.counts(k, c("oak_door", 0, "half", "upper", "open", "false"),
                c("oak_door", 0, "half", "upper", "open", "true")));
        assertEquals("piston", CauseEffect.counts(k, c("sticky_piston", 0, "extended", "false"),
                c("sticky_piston", 0, "extended", "true")));
    }

    @Test
    void shuttersThatAppearOrGoCount() {
        // a sunset rule that puts trapdoors where the glass was, and takes them away at sunrise
        Set<String> k = CauseEffect.kinds(List.of("trapdoor"));
        assertEquals("trapdoor", CauseEffect.counts(k, c("glass_pane", 0), c("spruce_trapdoor", 0, "open", "true")));
        assertEquals("trapdoor", CauseEffect.counts(k, c("spruce_trapdoor", 0, "open", "true"), c("glass_pane", 0)));
        assertNull(CauseEffect.counts(k, c("glass_pane", 0), c("stone", 0)));
    }

    @Test
    void enoughOfEachWantedOutputAlternativesPooled() {
        var wanted = List.<Map.Entry<String, Integer>>of(new AbstractMap.SimpleEntry<>("trapdoor", 2),
                new AbstractMap.SimpleEntry<>("dispenser|dropper", 1));
        assertNull(CauseEffect.enough(wanted, Map.of("trapdoor", 13, "dropper", 1)));
        assertEquals("trapdoor 1 of 2, dispenser|dropper 0 of 1", CauseEffect.enough(wanted, Map.of("trapdoor", 1)));
    }

    @Test
    void nothingChangingIsNeverEnough() {
        assertEquals("nothing changed", CauseEffect.enough(List.of(), Map.of()));
        assertNull(CauseEffect.enough(List.of(), Map.of("lamp", 1)));
    }
}
