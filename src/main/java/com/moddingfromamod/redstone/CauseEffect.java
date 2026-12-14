package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * <b>Did a cell change the way the wish asked?</b> The pure half of {@link WorksGrader}: the grader gives a stimulus (a
 * switch pressed, the sun going down, a handle pulled, a player walking by), reads the cells before and after, and
 * asks this which of the changes are the wished-for kind of thing doing something, and whether there were enough.
 *
 * <p>Judged by what a person would see, not by which block did it: a lamp counts when the cell starts or stops giving
 * light, whatever the block (a redstone lamp lit, or a lamp swapped for glowstone by a datapack); a door, gate or
 * trapdoor when it opens or shuts or appears; a dispenser or note block when it fires. A door counts once, by its
 * lower half.
 */
public final class CauseEffect {

    private CauseEffect() {
    }

    /** What a cell holds, as far as this judgement goes: the block id, its properties, and the light it gives. */
    public record Cell(String id, Map<String, String> props, int light) {
        public Cell {
            props = props == null ? Map.of() : Map.copyOf(props);
        }

        String prop(String k) {
            return props.get(k);
        }
    }

    /** The case's output kinds, each alternative its own ("dispenser|dropper" is two); a door is moved by pistons too. */
    public static Set<String> kinds(List<String> wanted) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : wanted) {
            out.addAll(List.of(w.split("\\|")));
        }
        if (out.contains("door")) {
            out.add("piston");
        }
        return out;
    }

    /** The kind of output a block id is (the grader's word), or null. */
    public static String kindOf(String id) {
        return id == null ? null : RubricGrader.outputKind(id);
    }

    /**
     * The kind this change counts as, or null when it is not a wished-for change: the same cell, before and after the
     * stimulus.
     */
    public static String counts(Set<String> kinds, Cell was, Cell now) {
        if (was.equals(now)) {
            return null;
        }
        if (kinds.contains("lamp") && (was.light() > 0) != (now.light() > 0)) {
            return "lamp";
        }
        for (Cell c : List.of(now, was)) {
            String k = kindOf(c.id());
            if (k == null || !kinds.contains(k)) {
                continue;
            }
            if (k.equals("door") && "upper".equals(c.prop("half"))) {
                return null;                     // the door's other half: counted once, by its lower one
            }
            if (k.equals("lamp")) {
                continue;                        // a lamp is judged by its light, above
            }
            return k;
        }
        return null;
    }

    /**
     * Enough of each wanted output changed? {@code wanted} is the case's outputs (kind, min); {@code changed} how many
     * cells of each kind changed. Null when enough did, else what is short.
     */
    public static String enough(List<Map.Entry<String, Integer>> wanted, Map<String, Integer> changed) {
        List<String> short_ = new ArrayList<>();
        if (wanted.isEmpty() && changed.values().stream().mapToInt(Integer::intValue).sum() == 0) {
            return "nothing changed";
        }
        for (Map.Entry<String, Integer> w : wanted) {
            int got = 0;
            for (String k : kinds(List.of(w.getKey()))) {
                got += changed.getOrDefault(k, 0);
            }
            if (got < Math.max(1, w.getValue())) {
                short_.add(w.getKey() + " " + got + " of " + Math.max(1, w.getValue()));
            }
        }
        return short_.isEmpty() ? null : String.join(", ", short_);
    }
}
