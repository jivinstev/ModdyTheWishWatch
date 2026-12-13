package com.moddingfromamod.modfacts;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * What a mod says about itself in the DATA it ships: its names, its own words about its things, its advancement story,
 * where its mobs spawn, its structures and dimensions, its loot and its in-jar guide book. Minecraft-free: it reads a
 * {@link JarView} (paths and bytes), never a class file, so the same reader runs at a player's server start with no
 * decompiler and no model. The live half (command tree, attributes) is {@code LiveFacts}.
 *
 * <p>Measured on eight real mods (an earlier spike): these facts alone let a planner grant 39 of 41 designed wishes
 * that a planner with only the mod ids granted 2 of.
 */
public record JarFacts(
        String modId, String displayName, String description, String version,
        Set<String> namespaces,
        Map<String, String> mobs, Map<String, String> items, Map<String, String> blocks,
        Map<String, String> commandText, Map<String, String> settingsText, Map<String, String> itemText,
        Map<String, Advancement> advancements, List<List<String>> chains,
        List<Spawn> spawns, List<String> structures, List<String> dimensions,
        Map<String, List<String>> drops, Map<String, String> guide) {

    /** One advancement: its parent, what triggers it, and the words the mod wrote for it. */
    public record Advancement(String parent, List<String> triggers, String title, String description) {
        /** Granted only by the mod's own code ({@code minecraft:impossible}): no command can reach it honestly. */
        public boolean codeGranted() {
            return triggers.size() == 1 && triggers.get(0).equals("minecraft:impossible");
        }
    }

    /** A natural spawn from a biome modifier. */
    public record Spawn(String mob, String biomes, int weight) {
    }

    /** Namespaces whose data never describes a mod of its own. */
    static final Set<String> SHARED = Set.of("minecraft", "c", "neoforge", "forge", "fabric", "curios", "jei",
            "patchouli");
    private static final Pattern MODS_BLOCK = Pattern.compile("(?m)^\\s*\\[\\[mods\\]\\]");

    /** Read one mod's jar. {@code modId} is the id the loader gave it (its own namespace is always included). */
    public static JarFacts read(JarView jar, String modId) {
        List<String> paths = new ArrayList<>(jar.paths());
        paths.sort(String::compareTo);
        Map<String, String> toml = modsToml(jar, modId);
        Set<String> spaces = new TreeSet<>();
        spaces.add(modId);
        for (String p : paths) {
            String ns = namespaceOf(p);
            if (ns != null && !SHARED.contains(ns)) {
                spaces.add(ns);
            }
        }
        Map<String, String> lang = new TreeMap<>();
        for (String ns : spaces) {
            JsonElement e = json(jar, "assets/" + ns + "/lang/en_us.json");
            if (e != null && e.isJsonObject()) {
                for (var en : e.getAsJsonObject().entrySet()) {
                    if (en.getValue().isJsonPrimitive()) {
                        lang.put(en.getKey(), en.getValue().getAsString());
                    }
                }
            }
        }
        Map<String, String> mobs = new TreeMap<>();
        Map<String, String> items = new TreeMap<>();
        Map<String, String> blocks = new TreeMap<>();
        Map<String, String> commandText = new TreeMap<>();
        Map<String, String> settingsText = new TreeMap<>();
        Map<String, String> itemText = new TreeMap<>();
        for (var en : lang.entrySet()) {
            String k = en.getKey();
            String[] part = k.split("\\.");
            if (part.length == 3 && spaces.contains(part[1])) {
                String id = part[1] + ":" + part[2];
                switch (part[0]) {
                    case "entity" -> mobs.put(id, en.getValue());
                    case "item" -> items.put(id, en.getValue());
                    case "block" -> blocks.put(id, en.getValue());
                    default -> {
                    }
                }
                if (part[0].equals("entity") || part[0].equals("item") || part[0].equals("block")) {
                    continue;
                }
            }
            if (k.startsWith("commands.") || k.startsWith("command.")) {
                commandText.put(k, en.getValue());
            } else if (k.contains("config") && (k.endsWith(".description") || k.endsWith(".tooltip"))) {
                settingsText.put(k, en.getValue());
            } else if (k.contains(".tooltip") || k.contains(".lore") || k.startsWith("tooltip.") || k.startsWith("lore.")
                    || (k.startsWith("description.") || k.startsWith("info."))) {
                itemText.put(k, en.getValue());
            }
        }

        Map<String, Advancement> adv = new TreeMap<>();
        Map<String, List<String>> drops = new TreeMap<>();
        List<Spawn> spawns = new ArrayList<>();
        Set<String> structures = new TreeSet<>();
        Set<String> dimensions = new TreeSet<>();
        Map<String, String> guide = new TreeMap<>();
        Pattern advPath = Pattern.compile("data/([^/]+)/advancements?/(.+)\\.json");
        Pattern lootPath = Pattern.compile("data/([^/]+)/loot_tables?/entit(?:y|ies)/(.+)\\.json");
        Pattern structPath = Pattern.compile("data/([^/]+)/worldgen/structure/(.+)\\.json");
        Pattern dimPath = Pattern.compile("data/([^/]+)/dimension/(.+)\\.json");
        Pattern guidePath = Pattern.compile("(?:assets|data)/[^/]+/patchouli_books/([^/]+)/en_us/entries/(.+)\\.json");
        for (String p : paths) {
            Matcher m;
            if ((m = advPath.matcher(p)).matches() && !SHARED.contains(m.group(1)) && !p.contains("/recipes/")) {
                JsonElement e = json(jar, p);
                if (e != null && e.isJsonObject()) {
                    JsonObject o = e.getAsJsonObject();
                    JsonObject disp = o.has("display") && o.get("display").isJsonObject() ? o.getAsJsonObject("display")
                            : new JsonObject();
                    Set<String> trig = new TreeSet<>();
                    if (o.has("criteria") && o.get("criteria").isJsonObject()) {
                        for (var c : o.getAsJsonObject("criteria").entrySet()) {
                            if (c.getValue().isJsonObject() && c.getValue().getAsJsonObject().has("trigger")) {
                                trig.add(c.getValue().getAsJsonObject().get("trigger").getAsString());
                            }
                        }
                    }
                    adv.put(m.group(1) + ":" + m.group(2), new Advancement(str(o, "parent"), List.copyOf(trig),
                            text(disp.get("title"), lang), text(disp.get("description"), lang)));
                }
            } else if ((m = lootPath.matcher(p)).matches()) {
                JsonElement e = json(jar, p);
                Set<String> names = new TreeSet<>();
                collectNames(e, names);
                if (!names.isEmpty()) {
                    drops.put(m.group(1) + ":" + m.group(2), List.copyOf(names));
                }
            } else if ((m = structPath.matcher(p)).matches()) {
                structures.add(m.group(1) + ":" + m.group(2));
            } else if ((m = dimPath.matcher(p)).matches()) {
                dimensions.add(m.group(1) + ":" + m.group(2));
            } else if (p.contains("biome_modifier") && p.endsWith(".json")) {
                spawns.addAll(spawnsOf(json(jar, p)));
            } else if ((m = guidePath.matcher(p)).matches()) {
                JsonElement e = json(jar, p);
                if (e != null && e.isJsonObject()) {
                    guide.put(m.group(1) + "/" + m.group(2), guideText(e.getAsJsonObject(), lang));
                }
            }
        }
        return new JarFacts(modId, toml.getOrDefault("displayName", modId), toml.getOrDefault("description", ""),
                toml.getOrDefault("version", ""), Set.copyOf(spaces), mobs, items, blocks, commandText, settingsText,
                itemText, adv, chains(adv), List.copyOf(spawns), List.copyOf(structures), List.copyOf(dimensions), drops,
                guide);
    }

    /** The longest parent chains, root first, at most five of two or more steps (the mod's story lines). */
    static List<List<String>> chains(Map<String, Advancement> adv) {
        Set<String> parents = new TreeSet<>();
        for (Advancement a : adv.values()) {
            if (a.parent() != null) {
                parents.add(a.parent());
            }
        }
        List<List<String>> out = new ArrayList<>();
        for (String leaf : adv.keySet()) {
            if (parents.contains(leaf)) {
                continue;
            }
            List<String> c = new ArrayList<>();
            Set<String> seen = new TreeSet<>();
            for (String cur = leaf; cur != null && adv.containsKey(cur) && seen.add(cur); cur = adv.get(cur).parent()) {
                c.add(0, cur);
            }
            if (c.size() >= 2) {
                out.add(List.copyOf(c));
            }
        }
        out.sort(Comparator.<List<String>>comparingInt(c -> -c.size()).thenComparing(c -> String.join(",", c)));
        return out.size() > 5 ? List.copyOf(out.subList(0, 5)) : List.copyOf(out);
    }

    private static String namespaceOf(String path) {
        if (!path.startsWith("assets/") && !path.startsWith("data/")) {
            return null;
        }
        String[] s = path.split("/");
        return s.length > 2 ? s[1] : null;
    }

    static Map<String, String> modsToml(JarView jar, String modId) {
        byte[] b = jar.read("META-INF/neoforge.mods.toml");
        if (b == null) {
            b = jar.read("META-INF/mods.toml");
        }
        Map<String, String> out = new HashMap<>();
        if (b == null) {
            return out;
        }
        String t = new String(b, StandardCharsets.UTF_8);
        String[] blocks = MODS_BLOCK.split(t);
        for (int i = 1; i < blocks.length; i++) {
            String block = blocks[i];
            String id = tomlField(block, "modId");
            if (id == null || id.equals(modId) || blocks.length == 2) {
                for (String k : List.of("modId", "displayName", "description", "version")) {
                    String v = tomlField(block, k);
                    if (v != null) {
                        out.put(k, v);
                    }
                }
                break;
            }
        }
        return out;
    }

    static String tomlField(String block, String key) {
        Matcher m = Pattern.compile("(?ms)^\\s*" + key
                + "\\s*=\\s*(?:\"\"\"(.*?)\"\"\"|'''(.*?)'''|\"((?:[^\"\\\\]|\\\\.)*)\"|'([^']*)')").matcher(block);
        if (!m.find()) {
            return null;
        }
        for (int g = 1; g <= 4; g++) {
            if (m.group(g) != null) {
                return m.group(g).replaceAll("\\s+", " ").trim();
            }
        }
        return null;
    }

    /** Lenient JSON: a hand-written mod file may carry {@code //} comment lines, which 1.21.1's parser tolerated. */
    static JsonElement json(JarView jar, String path) {
        byte[] b = jar.read(path);
        if (b == null) {
            return null;
        }
        String s = new String(b, StandardCharsets.UTF_8);
        if (!s.isEmpty() && s.charAt(0) == '\uFEFF') {
            s = s.substring(1);
        }
        try {
            return JsonParser.parseString(s);
        } catch (RuntimeException e) {
            StringBuilder sb = new StringBuilder();
            for (String line : s.split("\n")) {
                if (!line.strip().startsWith("//")) {
                    sb.append(line).append('\n');
                }
            }
            try {
                return JsonParser.parseString(sb.toString());
            } catch (RuntimeException e2) {
                return null;
            }
        }
    }

    private static String str(JsonObject o, String k) {
        return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : null;
    }

    /** A text component as the mod's English words: a translate key resolved, a literal kept, a list joined. */
    static String text(JsonElement e, Map<String, String> lang) {
        if (e == null || e.isJsonNull()) {
            return null;
        }
        if (e.isJsonPrimitive()) {
            return e.getAsString();
        }
        if (e.isJsonArray()) {
            StringBuilder sb = new StringBuilder();
            for (JsonElement x : e.getAsJsonArray()) {
                String t = text(x, lang);
                if (t != null) {
                    sb.append(t);
                }
            }
            return sb.toString();
        }
        JsonObject o = e.getAsJsonObject();
        if (o.has("translate")) {
            String k = o.get("translate").getAsString();
            return lang.getOrDefault(k, o.has("fallback") ? o.get("fallback").getAsString() : k);
        }
        return str(o, "text");
    }

    private static void collectNames(JsonElement e, Set<String> out) {
        if (e == null) {
            return;
        }
        if (e.isJsonArray()) {
            e.getAsJsonArray().forEach(x -> collectNames(x, out));
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            if (o.has("type") && o.has("name") && o.get("name").isJsonPrimitive()
                    && o.get("type").getAsString().endsWith("item")) {
                out.add(o.get("name").getAsString());
            }
            for (var en : o.entrySet()) {
                collectNames(en.getValue(), out);
            }
        }
    }

    private static List<Spawn> spawnsOf(JsonElement e) {
        List<Spawn> out = new ArrayList<>();
        if (e == null || !e.isJsonObject()) {
            return out;
        }
        JsonObject o = e.getAsJsonObject();
        if (!String.valueOf(str(o, "type")).contains("spawn")) {
            return out;
        }
        JsonElement sp = o.get("spawners");
        List<JsonElement> list = new ArrayList<>();
        if (sp != null && sp.isJsonArray()) {
            sp.getAsJsonArray().forEach(list::add);
        } else if (sp != null && sp.isJsonObject()) {
            list.add(sp);
        }
        String biomes = o.has("biomes") ? o.get("biomes").toString().replace("\"", "") : "";
        for (JsonElement s : list) {
            if (s.isJsonObject() && s.getAsJsonObject().has("type")) {
                JsonObject so = s.getAsJsonObject();
                out.add(new Spawn(so.get("type").getAsString(), biomes,
                        so.has("weight") && so.get("weight").isJsonPrimitive() ? so.get("weight").getAsInt() : 0));
            }
        }
        return out;
    }

    private static String guideText(JsonObject entry, Map<String, String> lang) {
        List<String> parts = new ArrayList<>();
        String name = text(entry.get("name"), lang);
        if (name != null) {
            parts.add(name);
        }
        if (entry.has("pages") && entry.get("pages").isJsonArray()) {
            for (JsonElement pg : entry.getAsJsonArray("pages")) {
                if (pg.isJsonObject()) {
                    for (String k : List.of("title", "text")) {
                        String t = text(pg.getAsJsonObject().get(k), lang);
                        if (t != null && !t.isBlank()) {
                            parts.add(t.replaceAll("\\$\\([^)]*\\)", ""));
                        }
                    }
                }
            }
        }
        return String.join(" | ", parts);
    }

    /** Lower-case helper shared with the renderer. */
    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    /** An empty map in insertion order, for callers assembling sections. */
    static <K, V> Map<K, V> ordered() {
        return new LinkedHashMap<>();
    }
}
