package com.moddingfromamod.net;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import com.moddingfromamod.testing.SourceRoots;
import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <b>Every particle type the mod sends is one a Bedrock player gets as one packet per burst.</b>
 *
 * <p>Java sends "30 flames here" as one packet; a Bedrock player connected through a translating proxy gets each
 * particle as its own packet unless the server's Bedrock layer has a burst emitter for the type. A phone near a few
 * creatures fell behind on exactly that. {@code src/test/resources/bedrock-particle-routes.txt} lists the types that
 * layer carries as bursts (generated there, not by hand), and this fails, by type and file:line, any type the mod can
 * send that is not on it: when the pull request that adds it is opened, not later.
 *
 * <p>What it collects: {@code ParticleTypes.X}; particle options built with {@code new} that name no
 * {@code ParticleTypes} ({@code DustParticleOptions} and the rest, {@link #OPTION_TYPES}); a {@code particle <type>}
 * command in server code and in every bundled datapack, effect, template and lesson; and the types an effects
 * catalogue's {@code PARTICLE} parameter offers. Not collected: client-only code (a client's own particles are never
 * sent), GameTests and {@code corpus/}.
 */
class BedrockParticleRoutesTest {

    static final Path ROUTES = Path.of("src/test/resources/bedrock-particle-routes.txt");

    static final String FIX = "give it a burst emitter in the Bedrock extension's gen-particle-bursts.py, then "
            + "refresh " + ROUTES + " from it (the server's Bedrock gate writes the new list); until then a Bedrock "
            + "player gets one packet per particle";

    /** Options built with {@code new} that are one fixed type and name no {@code ParticleTypes}. */
    static final Map<String, String> OPTION_TYPES = Map.of(
            "DustParticleOptions", "dust",
            "DustColorTransitionOptions", "dust_color_transition",
            "SculkChargeParticleOptions", "sculk_charge",
            "ShriekParticleOption", "shriek",
            "VibrationParticleOption", "vibration",
            "TrailParticleOption", "trail");

    static final Pattern PARTICLE_TYPES = Pattern.compile("ParticleTypes\\.([A-Z0-9_]+)");
    static final Pattern OPTIONS = Pattern.compile("\\bnew\\s+(?:[a-z]\\w*\\.)*("
            + String.join("|", new TreeSet<>(OPTION_TYPES.keySet())) + ")\\b");
    static final Pattern COMMAND = Pattern.compile("\\bparticle\\s+(minecraft:)?([a-z0-9_]+)");
    static final Pattern NAMESPACED = Pattern.compile("minecraft:([a-z0-9_]+)");
    static final Pattern PARTICLE_PARAM = Pattern.compile("\"PARTICLE\"\\s*:\\s*\\{");
    static final Set<String> TEXT = Set.of(".cbs", ".cbscript", ".mcfunction", ".md", ".json", ".txt");

    @Test
    void everyParticleTypeTheModSendsHasABedrockBurst() throws IOException {
        Set<String> routes = routes();
        Map<String, List<String>> uses = new TreeMap<>();
        for (Path root : SourceRoots.MAIN_JAVA) {
            scanJava(root, known(), uses);
        }
        scanResources(Path.of("src/main/resources"), known(), uses);
        assertTrue(uses.size() >= 15 && uses.containsKey("end_rod") && uses.containsKey("flame"),
                "the scan found only " + uses.keySet() + ": is it still reading the tree?");
        List<String> missing = missing(uses, routes);
        if (!missing.isEmpty()) {
            fail(missing.size() + " particle type(s) the mod sends would reach a Bedrock player one packet per "
                    + "particle:\n  " + String.join("\n  ", missing));
        }
    }

    @Test
    void theListIsSortedAndKnown() throws IOException {
        List<String> rows = rows();
        assertEquals(new ArrayList<>(new TreeSet<>(rows)), rows, ROUTES + " is sorted, one type a line, no repeats");
        Set<String> known = known();
        for (String t : rows) {
            assertTrue(known.contains(t), t + " in " + ROUTES + " is not a Minecraft particle type");
        }
    }

    @Test
    void aNewTypeWithNoBurstFailsByNameFileAndLine(@TempDir Path tmp) throws IOException {
        Path java = tmp.resolve("java/com/example/NewReveal.java");
        Files.createDirectories(java.getParent());
        Files.writeString(java, String.join("\n",
                "class NewReveal {",
                "    void go() {",
                "        level.sendParticles(ParticleTypes.SCULK_SOUL, x, y, z, 30, 0.5, 0.5, 0.5, 0.02);",
                "        level.sendParticles(ParticleTypes.END_ROD, x, y, z, 30, 0.5, 0.5, 0.5, 0.02);",
                "        level.sendParticles(new net.minecraft.core.particles.DustColorTransitionOptions(1, 2, 1f), x, y, z,",
                "                30, 0.5, 0.5, 0.5, 0);",
                "    }",
                "}"));
        Path client = tmp.resolve("java/com/example/client/Sparkle.java");
        Files.createDirectories(client.getParent());
        Files.writeString(client, "class Sparkle { Object p = ParticleTypes.SCULK_CHARGE_POP; }");
        Path cat = tmp.resolve("resources/effects/catalogue.json");
        Files.createDirectories(cat.getParent());
        Files.writeString(cat, String.join("\n",
                "{\"PARTICLE\": {",
                "  \"doc\": \"minecraft:flame | minecraft:shriek\"",
                "}}"));
        Map<String, List<String>> uses = new TreeMap<>();
        scanJava(tmp.resolve("java"), known(), uses);
        scanResources(tmp.resolve("resources"), known(), uses);
        assertEquals(Set.of("dust_color_transition", "end_rod", "flame", "sculk_soul", "shriek"), uses.keySet());
        String all = String.join("\n", missing(uses, routes()));
        assertTrue(all.contains("sculk_soul") && all.contains("NewReveal.java:3"), all);
        assertTrue(all.contains("dust_color_transition") && all.contains("NewReveal.java:5"), all);
        assertTrue(all.contains("shriek") && all.contains("catalogue.json:2"), all);
        assertTrue(!all.contains("end_rod") && !all.contains("flame"), all);
        assertTrue(all.contains("gen-particle-bursts.py"), "the failure names the fix: " + all);
    }

    // ── the scan ────────────────────────────────────────────────────────────────

    static List<String> missing(Map<String, List<String>> uses, Set<String> routes) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : uses.entrySet()) {
            if (routes.contains(e.getKey())) {
                continue;
            }
            List<String> at = e.getValue();
            out.add(e.getKey() + " is not in " + ROUTES + ", used at " + String.join(", ", at.subList(0, Math.min(3, at.size())))
                    + (at.size() > 3 ? " (+" + (at.size() - 3) + " more)" : "") + ". Fix: " + FIX);
        }
        return out;
    }

    static void scanJava(Path root, Set<String> known, Map<String, List<String>> uses) throws IOException {
        for (Path p : files(root)) {
            String s = p.toString().replace('\\', '/');
            if (!s.endsWith(".java") || s.contains("/client/") || s.endsWith("GameTest.java")) {
                continue;
            }
            String[] lines = Files.readString(p).split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                String where = s + ":" + (i + 1);
                Matcher m = PARTICLE_TYPES.matcher(lines[i]);
                while (m.find()) {
                    add(uses, m.group(1).toLowerCase(Locale.ROOT), where);
                }
                Matcher o = OPTIONS.matcher(lines[i]);
                while (o.find()) {
                    add(uses, OPTION_TYPES.get(o.group(1)), where);
                }
                commands(lines[i], known, uses, where);
            }
        }
    }

    static void scanResources(Path root, Set<String> known, Map<String, List<String>> uses) throws IOException {
        for (Path p : files(root)) {
            String s = p.toString().replace('\\', '/');
            String name = p.getFileName().toString();
            int dot = name.lastIndexOf('.');
            if (dot < 0 || !TEXT.contains(name.substring(dot)) || s.contains("/corpus/") || s.contains("/assets/")) {
                continue;
            }
            String[] lines = Files.readString(p).split("\n", -1);
            int depth = 0;
            for (int i = 0; i < lines.length; i++) {
                String where = s + ":" + (i + 1);
                commands(lines[i], known, uses, where);
                boolean param = depth > 0 || PARTICLE_PARAM.matcher(lines[i]).find();
                if (param) {
                    depth += count(lines[i], '{') - count(lines[i], '}');
                }
                if (param || lines[i].contains("\"PARTICLE\"")) {
                    Matcher m = NAMESPACED.matcher(lines[i]);
                    while (m.find()) {
                        if (known.contains(m.group(1))) {
                            add(uses, m.group(1), where);
                        }
                    }
                }
            }
        }
    }

    private static void commands(String line, Set<String> known, Map<String, List<String>> uses, String where) {
        Matcher c = COMMAND.matcher(line);
        while (c.find()) {
            if (known.contains(c.group(2))) {
                add(uses, c.group(2), where);
            }
        }
    }

    private static void add(Map<String, List<String>> uses, String type, String where) {
        List<String> at = uses.computeIfAbsent(type, k -> new ArrayList<>());
        if (!at.contains(where)) {
            at.add(where);
        }
    }

    private static int count(String s, char c) {
        return (int) s.chars().filter(x -> x == c).count();
    }

    private static List<Path> files(Path root) throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> w = Files.walk(root)) {
            return w.filter(Files::isRegularFile).sorted().toList();
        }
    }

    /** Minecraft's particle types, from ParticleTypes' fields (read without initialising the class). */
    static Set<String> known() {
        try {
            Class<?> c = Class.forName("net.minecraft.core.particles.ParticleTypes", false,
                    BedrockParticleRoutesTest.class.getClassLoader());
            Set<String> out = new TreeSet<>();
            for (Field f : c.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers()) && Modifier.isPublic(f.getModifiers())) {
                    out.add(f.getName().toLowerCase(Locale.ROOT));
                }
            }
            assertTrue(out.size() > 80, "ParticleTypes has only " + out.size() + " fields");
            return out;
        } catch (ClassNotFoundException e) {
            throw new AssertionError("Minecraft is not on the test classpath", e);
        }
    }

    static List<String> rows() throws IOException {
        return Files.readAllLines(ROUTES).stream().map(String::trim).filter(l -> !l.isEmpty() && !l.startsWith("#"))
                .toList();
    }

    static Set<String> routes() throws IOException {
        return new TreeSet<>(rows());
    }
}
