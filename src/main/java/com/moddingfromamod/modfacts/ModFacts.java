package com.moddingfromamod.modfacts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Everything Moddy knows about one installed mod: what its jar says ({@link JarFacts}) joined with what the running
 * game says (its mobs' real strength, its commands with their permission and the mod that registered them). Pure: the
 * Minecraft side only fills {@link Mob} and {@link Command}. {@link #render} is the text the Magician reads.
 */
public record ModFacts(JarFacts jar, List<Mob> mobs, List<Command> commands, Map<String, List<String>> where) {

    /** Facts with no world-generation answers yet ({@link #where} empty: every structure reads as unknown). */
    public ModFacts(JarFacts jar, List<Mob> mobs, List<Command> commands) {
        this(jar, mobs, commands, Map.of());
    }

    /**
     * Where a structure of this mod generates, in words the agent acts on: "generates in the End" (one dimension or
     * several), "is not placed by world generation" (no dimension's generator lists it: the mod's own code, or another
     * structure, places it), or null when the live game was not asked (a test, or a structure the registry lacks).
     */
    public String whereWords(String structureId) {
        List<String> dims = where.get(structureId);
        if (dims == null) {
            return null;
        }
        if (dims.isEmpty()) {
            return "is not placed by world generation (the mod's own code or another structure places it)";
        }
        return "generates in " + String.join(", ", dims.stream().map(ModFacts::dimensionName).toList());
    }

    /** "the Overworld", "the Nether", "the End", or a modded dimension's id. */
    public static String dimensionName(String dim) {
        return switch (dim) {
            case "minecraft:overworld" -> "the Overworld";
            case "minecraft:the_nether" -> "the Nether";
            case "minecraft:the_end" -> "the End";
            default -> dim;
        };
    }

    /** A mob as the live game has it. {@code egg} may be null. */
    public record Mob(String id, String category, double health, double attack, String egg, boolean living) {
        /** Vanilla's own bosses start at 200 health (the dragon); an iron golem or a ravager is 100. */
        public static final double BOSS_HEALTH = 150.0;

        public boolean boss() {
            return living && health >= BOSS_HEALTH;
        }
    }

    /** One executable command path, e.g. {@code /witherstormmod phase set <witherstorm:entity> <phase:double(0.0)>}. */
    public record Command(String path, int level, ModCommandTiers.Tier tier) {
    }

    /** A mob's English name from the jar, or its id path. */
    public String nameOf(String id) {
        String n = jar.mobs().get(id);
        return n != null ? n : id.substring(id.indexOf(':') + 1).replace('_', ' ');
    }

    public List<Mob> bosses() {
        return mobs.stream().filter(Mob::boss).toList();
    }

    /** One line for the per-wish overview: what the mod is and how big it is. */
    public String oneLine() {
        String desc = jar.description().length() > 120 ? jar.description().substring(0, 117) + "..." : jar.description();
        long living = mobs.stream().filter(Mob::living).count();
        return jar.modId() + " (" + jar.displayName() + ")" + (desc.isBlank() ? "" : ": " + desc) + " — " + living
                + " mobs (" + bosses().size() + " bosses), " + jar.items().size() + " items"
                + (commands.isEmpty() ? "" : ", " + commands.size() + " commands")
                + (jar.structures().isEmpty() ? "" : ", " + jar.structures().size() + " structures")
                + (jar.dimensions().isEmpty() ? "" : ", " + jar.dimensions().size() + " dimensions");
    }

    private static final Pattern DECORATIVE = Pattern.compile("_(stairs|slab|wall|fence|fence_gate|button|pressure_plate|"
            + "door|trapdoor|pane|bricks?|tiles?|pillar|planks|log|wood|leaves|sapling|sign|hanging_sign|carpet|ore|"
            + "cobblestone|stone|sand|sandstone|glass|lamp|block)$|^(chiseled|cracked|polished|mossy|smooth|cut|stripped)_");

    /**
     * The facts as text for the agent, most useful first, cut to about {@code maxChars}: the mod, its mobs strongest
     * first, its commands with their tier, what its commands say when they run, its story, its places, its items and
     * blocks, its own words about its items and settings, then its guide book. Every line is data the mod shipped or the
     * game reported; nothing is guessed.
     */
    public String render(int maxChars) {
        List<String> l = new ArrayList<>();
        l.add("MOD " + jar.modId() + " — " + jar.displayName() + (jar.description().isBlank() ? "" : ": " + jar.description()));
        List<Mob> living = new ArrayList<>(mobs.stream().filter(Mob::living).toList());
        living.sort(Comparator.comparingDouble((Mob m) -> -m.health()).thenComparing(Mob::id));
        l.add("MOBS (" + living.size() + "; BOSS = max health >= " + (int) Mob.BOSS_HEALTH + "):");
        for (Mob m : living) {
            l.add("  " + m.id() + " \"" + nameOf(m.id()) + "\" " + m.category() + " hp=" + num(m.health()) + " atk="
                    + num(m.attack()) + (m.boss() ? " BOSS" : "") + (m.egg() != null ? " egg" : ""));
        }
        if (!commands.isEmpty()) {
            l.add("COMMANDS (run with run_command; [allow] a wish may run it, [deny] it may not):");
            for (Command c : commands) {
                l.add("  [" + c.tier().name().toLowerCase(Locale.ROOT) + "] " + c.path());
            }
        }
        section(l, "WHAT ITS COMMANDS SAY:", jar.commandText());
        for (List<String> chain : jar.chains().subList(0, Math.min(3, jar.chains().size()))) {
            l.add("STORY (advancements in order; * = only the mod's own code grants it):");
            for (String a : chain) {
                JarFacts.Advancement x = jar.advancements().get(a);
                l.add("  " + a + (x.codeGranted() ? " *" : "") + ": " + x.title() + ": " + x.description());
            }
        }
        if (!jar.spawns().isEmpty()) {
            l.add("NATURAL SPAWNS:");
            jar.spawns().forEach(s -> l.add("  " + s.mob() + " in " + s.biomes() + " weight=" + s.weight()));
        }
        if (!jar.structures().isEmpty()) {
            if (where.isEmpty()) {
                l.add("STRUCTURES: " + String.join(", ", jar.structures()));
            } else {
                l.add("STRUCTURES (locate structure <id> finds one; where world generation places each):");
                for (String st : jar.structures()) {
                    String w = whereWords(st);
                    l.add("  " + st + (w == null ? "" : " — " + w));
                }
            }
        }
        if (!jar.dimensions().isEmpty()) {
            l.add("DIMENSIONS: " + String.join(", ", jar.dimensions()));
        }
        l.add("ITEMS (" + jar.items().size() + "): " + join(jar.items()));
        Map<String, String> kept = new java.util.TreeMap<>();
        jar.blocks().forEach((k, v) -> {
            if (!DECORATIVE.matcher(k.substring(k.indexOf(':') + 1)).find()) {
                kept.put(k, v);
            }
        });
        l.add("BLOCKS (" + jar.blocks().size() + ", " + kept.size() + " not decorative): " + join(kept));
        if (!jar.drops().isEmpty()) {
            List<String> d = new ArrayList<>();
            jar.drops().forEach((k, v) -> d.add(k + " -> " + String.join(", ", v)));
            l.add("DROPS: " + String.join("; ", d));
        }
        section(l, "ITEM TEXT (tooltips, lore):", jar.itemText());
        section(l, "SETTINGS TEXT:", jar.settingsText());
        section(l, "GUIDE BOOK:", jar.guide());
        StringBuilder sb = new StringBuilder();
        for (String line : l) {
            if (sb.length() + line.length() + 1 > maxChars) {
                sb.append("... (more: ask with a narrower section)\n");
                break;
            }
            sb.append(line).append('\n');
        }
        return sb.toString();
    }

    private static void section(List<String> l, String title, Map<String, String> m) {
        if (m.isEmpty()) {
            return;
        }
        l.add(title);
        m.forEach((k, v) -> l.add("  " + k + " = " + (v.length() > 400 ? v.substring(0, 397) + "..." : v).replace('\n', ' ')));
    }

    private static String join(Map<String, String> m) {
        List<String> out = new ArrayList<>();
        m.forEach((k, v) -> out.add(k + "=" + v));
        return String.join("; ", out);
    }

    private static String num(double d) {
        return d == Math.rint(d) && Math.abs(d) < 1e9 ? String.valueOf((long) d) : String.format(Locale.ROOT, "%.3g", d);
    }
}
