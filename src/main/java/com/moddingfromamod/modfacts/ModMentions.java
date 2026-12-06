package com.moddingfromamod.modfacts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.wishbuilder.Apprentice;

/**
 * Which installed mod's things a wish names in its own words, though it never names the mod: "make a redstone
 * monstrosity" when a mod adds one, "take me to the endersent lair" when a mod's structure is called that. Read off the
 * names the mods' jars and ids give (mobs, structures, dimensions, items), deterministically: no model.
 *
 * <p>Why it exists: measured in real grants, an agent given only the list of installed mods built its own redstone
 * sculpture and its own lair for those two wishes, because neither wish named a mod, so it never looked. A thing matches
 * when every word of its name is in the wish (a plural, or one typo in a long word, still counts) and at least one of
 * those words is four letters or more, and a name vanilla also has (a mod's "Lava") never matches. The agent is told these MAY be what the child meant, never that they are.
 */
public final class ModMentions {

    /** A mod thing the wish names. {@code kind} is mob, structure, dimension or item. */
    public record Mention(String id, String name, String kind, boolean boss, String modId, int words,
            List<String> dims) {
    }

    static final int MAX = 6;
    private static final Set<String> STOP = Set.of("a", "an", "the", "of", "my", "me", "to", "in", "on", "and", "for",
            "with", "at", "i", "it", "is", "be", "you", "your", "make", "made", "give", "get", "take", "go", "build",
            "spawn", "summon", "want", "wish", "can", "please", "some", "big", "giant");

    /** The mod things this wish names, most words matched first, at most {@link #MAX}. */
    public static List<Mention> find(String wish, Map<String, ModFacts> all, Set<String> knownIds) {
        List<String> words = words(wish);
        if (words.isEmpty()) {
            return List.of();
        }
        Map<String, Mention> found = new HashMap<>();
        for (ModFacts f : all.values()) {
            String mod = f.jar().modId();
            for (ModFacts.Mob m : f.mobs()) {
                if (m.living()) {
                    offer(found, words, knownIds, m.id(), f.nameOf(m.id()), "mob", m.boss(), mod, null);
                }
            }
            for (String s : f.jar().structures()) {
                offer(found, words, knownIds, s, pathName(s), "structure", false, mod, f.where().get(s));
            }
            for (String d : f.jar().dimensions()) {
                offer(found, words, knownIds, d, pathName(d), "dimension", false, mod, null);
            }
            for (Map.Entry<String, String> it : f.jar().items().entrySet()) {
                if (!it.getKey().endsWith("_spawn_egg")) {
                    offer(found, words, knownIds, it.getKey(), it.getValue(), "item", false, mod, null);
                }
            }
        }
        List<Mention> out = new ArrayList<>(found.values());
        out.sort(Comparator.comparingInt(Mention::words).reversed()
                .thenComparing(m -> !m.boss())
                .thenComparing(m -> KINDS.indexOf(m.kind()))
                .thenComparing(Mention::id));
        return out.size() > MAX ? List.copyOf(out.subList(0, MAX)) : List.copyOf(out);
    }

    /** Does this name (a character the wish names) name a creature an installed mod adds? */
    public static boolean namesAMob(String name, Map<String, ModFacts> all, Set<String> knownIds) {
        return name != null && find(name, all, knownIds).stream().anyMatch(m -> m.kind().equals("mob"));
    }

    private static final List<String> KINDS = List.of("mob", "structure", "dimension", "item");

    /** The lines the agent reads with the wish, or "" when the wish names nothing a mod adds. */
    public static String brief(String wish, Map<String, ModFacts> all, Set<String> knownIds) {
        List<Mention> ms = find(wish, all, knownIds);
        if (ms.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder("THIS WISH MAY NAME AN INSTALLED MOD'S THING (matched on its words). If one is "
                + "what the child meant, use the real one rather than building your own (mod_facts has its commands):\n");
        for (Mention m : ms) {
            sb.append("  ").append(m.id()).append(" \"").append(m.name()).append("\" ").append(m.kind());
            if (m.boss()) {
                sb.append(", BOSS");
            }
            switch (m.kind()) {
                case "mob" -> sb.append(" — summon ").append(m.id());
                case "structure" -> sb.append(structureAction(m.id(), m.dims()));
                case "dimension" -> sb.append(" — execute in ").append(m.id()).append(" run tp …");
                default -> sb.append(" — give_items ").append(m.id());
            }
            sb.append(" (").append(m.modId()).append(")\n");
        }
        return sb.toString();
    }

    private static void offer(Map<String, Mention> found, List<String> wish, Set<String> knownIds, String id,
            String name, String kind, boolean boss, String mod, List<String> dims) {
        if (found.containsKey(id) || name == null) {
            return;
        }
        List<String> nameWords = words(name);
        if (nameWords.isEmpty() || nameWords.stream().noneMatch(w -> w.length() >= 4)) {
            return;
        }
        // a mod's "Lava" or "Lantern" is not what a child means by lava or a lantern: vanilla has that name
        if (knownIds.contains("minecraft:" + String.join("_", words(name.replace('-', ' '))))
                || knownIds.contains("minecraft:" + name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_"))) {
            return;
        }
        for (String w : nameWords) {
            if (wish.stream().noneMatch(x -> same(x, w))) {
                return;
            }
        }
        found.put(id, new Mention(id, name, kind, boss, mod, nameWords.size(), dims));
    }

    /**
     * What to do for a structure, by where world generation places it: in the Overworld (or unknown), locate it and
     * take him there; only elsewhere, locate it (the search goes to that dimension) and tp with {@code execute in}; in
     * no dimension, {@code place structure} makes one.
     */
    static String structureAction(String id, List<String> dims) {
        if (dims == null || dims.contains("minecraft:overworld")) {
            return " — locate structure " + id + ", then take him there";
        }
        if (dims.isEmpty()) {
            return " — world generation never places it: place structure " + id + " makes one where he stands";
        }
        String dim = dims.get(0);
        return " — generates only in " + String.join(", ", dims.stream().map(ModFacts::dimensionName).toList())
                + ": send locate structure " + id + " bare, never inside execute (it searches " + ModFacts.dimensionName(dim)
                + " by itself), then execute in " + dim + " run tp him there";
    }

    static boolean same(String typed, String name) {
        if (typed.equals(name) || typed.equals(name + "s") || typed.equals(name + "es") || name.equals(typed + "s")) {
            return true;
        }
        return typed.length() >= 6 && name.length() >= 6 && Apprentice.distance(typed, name, 1) <= 1;
    }

    static String pathName(String id) {
        String p = id.substring(id.indexOf(':') + 1);
        return p.substring(p.lastIndexOf('/') + 1).replace('_', ' ');
    }

    static List<String> words(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String w : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (!w.isEmpty() && !STOP.contains(w)) {
                out.add(w);
            }
        }
        return new ArrayList<>(out);
    }

    private ModMentions() {
    }
}
