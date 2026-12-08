package com.moddingfromamod.modfacts;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.moddingfromamod.wishbuilder.Apprentice;

/**
 * Puts right an id the agent misspelt in a command ({@code cataclysm:burningarena} for {@code cataclysm:burning_arena})
 * before it runs, with the same spelling distance the Apprentice and the content index use. Pure: the caller hands it
 * the game's known ids. One clear match is replaced and said; two equally close are left alone and returned as choices,
 * so the agent picks rather than the fixer guessing.
 */
public final class IdRespell {

    /** What a command became: the command to run, what was changed, and what was too close to call. */
    public record Result(String command, List<String> changed, Map<String, List<String>> ambiguous) {
        public boolean clean() {
            return changed.isEmpty() && ambiguous.isEmpty();
        }
    }

    // letters of either case: an id is always lower case, so a capital in one is a misspelling like any other
    private static final Pattern ID = Pattern.compile("(?<![#\\w.:/-])([A-Za-z0-9_.-]+):([A-Za-z0-9_./-]+)");
    /** Words after which an id names a function, a tag or another file a datapack carries: never respelt. */
    private static final Set<String> NOT_REGISTRY = Set.of("function", "advancement", "recipe", "loot", "schedule",
            "datapack", "reload", "data", "trigger", "storage");

    private IdRespell() {
    }

    /**
     * @param known every id the game knows (items, blocks, entities, structures, dimensions, biomes…)
     * @param byNamespace the same ids grouped by namespace, the candidates for a misspelt one
     */
    public static Result fix(String command, Set<String> known, Map<String, List<String>> byNamespace) {
        StringBuilder out = new StringBuilder();
        List<String> changed = new ArrayList<>();
        Map<String, List<String>> ambiguous = new java.util.LinkedHashMap<>();
        Matcher m = ID.matcher(command);
        int last = 0;
        while (m.find()) {
            String id = m.group(1) + ":" + m.group(2);
            String ns = m.group(1).toLowerCase(java.util.Locale.ROOT);
            String path = m.group(2).toLowerCase(java.util.Locale.ROOT);
            String before = command.substring(0, m.start()).trim();
            String prevWord = before.isEmpty() ? "" : before.substring(before.lastIndexOf(' ') + 1).toLowerCase();
            List<String> pool = byNamespace.get(ns);
            if (known.contains(id) || pool == null || NOT_REGISTRY.contains(prevWord)) {
                continue;
            }
            List<String> best = known.contains(ns + ":" + path) ? List.of(ns + ":" + path) : closest(path, pool);
            if (best.size() == 1) {
                out.append(command, last, m.start()).append(best.get(0));
                last = m.end();
                changed.add(id + " → " + best.get(0));
            } else if (best.size() > 1) {
                ambiguous.put(id, best);
            }
        }
        out.append(command.substring(last));
        return new Result(out.toString(), List.copyOf(changed), Map.copyOf(ambiguous));
    }

    /** The ids in the namespace nearest the typed path; empty when nothing is close enough to be a misspelling. */
    static List<String> closest(String path, List<String> pool) {
        String squeezed = path.replace("_", "");
        int limit = squeezed.length() >= 8 ? 2 : 1;
        int bestD = Integer.MAX_VALUE;
        Set<String> best = new TreeSet<>();
        for (String id : pool) {
            String p = id.substring(id.indexOf(':') + 1);
            String ps = p.replace("_", "");
            int d = ps.equals(squeezed) ? 0
                    : Math.abs(ps.length() - squeezed.length()) > limit ? Integer.MAX_VALUE
                    : Apprentice.distance(squeezed, ps, limit);
            if (d > limit) {
                continue;
            }
            if (d < bestD) {
                bestD = d;
                best.clear();
            }
            if (d == bestD) {
                best.add(id);
            }
        }
        return List.copyOf(best);
    }
}
