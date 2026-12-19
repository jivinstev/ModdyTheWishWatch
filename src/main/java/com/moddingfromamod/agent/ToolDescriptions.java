package com.moddingfromamod.agent;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * <b>Short tool descriptions: which words {@code tools/list} serves, and where the rest go</b>.
 * Minecraft-free on purpose.
 *
 * <p>The wish model re-reads the whole tool list on every step of a wish, and most of it is the
 * manuals of tools a given wish never calls (an item wish does not need the event tool's twelve
 * thousand characters). With {@code tooldesc=short} (or {@code shorter}) a MAKING tool ({@link #SUMMARIES})
 * is served as a summary of what it is for and when to choose it, plus its arguments' names and
 * types, and its full text arrives as its MANUAL when the wish needs it. The default, {@code full},
 * serves {@link McpTool#description()} and {@link McpTool#inputSchema()} byte for byte.
 *
 * <h2>Nothing is removed: it is moved, verbatim</h2>
 *
 * <p>A manual ({@link #manual}) is the tool's whole {@link McpTool#description()} and every
 * argument description of its {@link McpTool#inputSchema()}, character for character. No rule is
 * reworded, so no rule can be lost by a rewording; {@code ShortToolDescriptionsTest} checks that
 * every sentence of the full text is in the served summary or the manual.
 *
 * <h2>And it is read before the tool can act</h2>
 *
 * <p>Every shortened tool is one {@code plan_wish} must come before ({@code PlanFirst.NEEDS_PLAN};
 * the test holds the two together). Its manual reaches the agent at the first of:
 * <ol>
 *   <li>{@code plan_wish}'s reply, which carries the manuals of the tools its {@code kind} uses
 *       ({@link #KIND_TOOLS}) and of any it names in {@code tools}, within {@link #REPLY_BUDGET};</li>
 *   <li>otherwise the tool's own first call in the wish, which is REFUSED once with the manual
 *       ({@link #manualFirst}): nothing runs, and the agent calls again having read it.</li>
 * </ol>
 * So no shortened tool changes the world in a wish before its full text has been read in that wish.
 */
public final class ToolDescriptions {

    /** The system property ({@code -Dmoddingfromamod.tooldesc}); testprops key {@code tooldesc}. */
    public static final String KEY = "tooldesc";

    /**
     * Which words tools/list serves. FULL: today's. SHORT: summaries, argument docs cut to their
     * first sentence. SHORTER: summaries, argument docs left out (names, types, enums and
     * {@code required} kept). The manual is the same full text under both.
     */
    public enum Variant { FULL, SHORT, SHORTER }

    /** Under SHORT, an argument doc keeps its first sentence, cut at this many characters. */
    public static final int SHORT_ARG_CHARS = 120;

    /**
     * At most this many characters of manuals ride on one {@code plan_wish} reply, beside the kind's
     * lessons; a manual that does not fit comes with the tool's own first call instead. The worker's
     * CLI is told to accept a reply this big ({@link #MAX_REPLY_TOKENS}).
     */
    public static final int REPLY_BUDGET = 64_000;

    /**
     * What a worker's CLI is told a tool reply may hold ({@code MAX_MCP_OUTPUT_TOKENS},
     * {@code PromptCache}) under SHORT and SHORTER: a plan reply is its kind's lessons (up to ~40,000
     * characters) plus up to {@link #REPLY_BUDGET} of manuals, well under this.
     */
    public static final int MAX_REPLY_TOKENS = 60_000;

    /**
     * The summary each MAKING tool is served under SHORT and SHORTER: what it is for and when to
     * choose it over its neighbours. Rules about HOW to call it are in its manual, which always
     * comes first. A tool not here is served in full under every variant.
     */
    public static final Map<String, String> SUMMARIES = summaries();

    /** The tools whose manuals {@code plan_wish}'s reply carries for each {@code kind}. */
    public static final Map<String, List<String>> KIND_TOOLS = Map.of(
            "item", List.of("make_item"),
            "creature", List.of("sculpt_creature", "modify_mob", "apply_effect"),
            "building", List.of("build_structure"),
            "picture", List.of("paint_surface"),
            "event", List.of("stage_event"));

    /** Appended to every summary, so the agent knows the manual exists and how it comes. */
    public static final String SUMMARY_SUFFIX = "\n[Summary. Its full manual — every rule, every option, every "
            + "argument — comes with plan_wish's reply when you name this tool in plan_wish's `tools`; "
            + "otherwise your first call to it returns the manual instead of running.]";

    /** The once-per-wish refusal that carries a manual. {tool} is the tool's name. */
    public static final String MANUAL_FIRST = "MANUAL FIRST: {tool} did not run and nothing changed. Its "
            + "full manual is below — the rules, options and arguments its summary leaves out. It is "
            + "given once per wish. Read it, then call {tool} again (correct your arguments by it).";

    private static final Map<String, Set<String>> DELIVERED = new ConcurrentHashMap<>();

    private ToolDescriptions() {
    }

    public static Variant variant() {
        String v = com.moddingfromamod.runtime.RuntimeConfig.value("tooldesc", "TOOLDESC", KEY);
        if (v == null) {
            return Variant.FULL;
        }
        return switch (v.strip().toLowerCase(Locale.ROOT)) {
            case "short" -> Variant.SHORT;
            case "shorter" -> Variant.SHORTER;
            default -> Variant.FULL;
        };
    }

    /** For a record's lineage stamp. */
    public static String label() {
        return variant().name().toLowerCase(Locale.ROOT);
    }

    public static boolean isShortened(String tool) {
        return SUMMARIES.containsKey(tool);
    }

    /** The description tools/list serves. */
    public static String served(McpTool tool, Variant v) {
        if (v == Variant.FULL || !isShortened(tool.name())) {
            return tool.description();
        }
        return SUMMARIES.get(tool.name()) + SUMMARY_SUFFIX;
    }

    /** The input schema tools/list serves: the same shape, its argument docs cut or left out. */
    public static JsonObject servedSchema(McpTool tool, Variant v) {
        JsonObject full = tool.inputSchema();
        if (v == Variant.FULL || !isShortened(tool.name()) || full == null) {
            return full;
        }
        JsonObject copy = full.deepCopy();
        trim(copy, true, v);
        return copy;
    }

    private static void trim(JsonObject node, boolean root, Variant v) {
        if (!root && node.has("description") && node.get("description").isJsonPrimitive()) {
            if (v == Variant.SHORTER) {
                node.remove("description");
            } else {
                node.addProperty("description", firstSentence(node.get("description").getAsString(), SHORT_ARG_CHARS));
            }
        }
        for (var e : node.entrySet()) {
            JsonElement el = e.getValue();
            if ("properties".equals(e.getKey()) && el.isJsonObject()) {
                for (var p : el.getAsJsonObject().entrySet()) {
                    if (p.getValue().isJsonObject()) {
                        trim(p.getValue().getAsJsonObject(), false, v);
                    }
                }
            } else if (el.isJsonObject() && !"properties".equals(e.getKey())) {
                trim(el.getAsJsonObject(), false, v);
            } else if (el.isJsonArray()) {
                for (JsonElement a : el.getAsJsonArray()) {
                    if (a.isJsonObject()) {
                        trim(a.getAsJsonObject(), false, v);
                    }
                }
            }
        }
    }

    /**
     * The tool's full manual: its whole description and every argument description, verbatim,
     * each argument under the path it has in the schema ({@code parts[].colour}).
     */
    public static String manual(McpTool tool) {
        StringBuilder sb = new StringBuilder()
                .append("══════ THE FULL MANUAL FOR ").append(tool.name())
                .append(" (once per wish — it is not repeated) ══════\n")
                .append(tool.description());
        Map<String, String> args = argumentDocs(tool.inputSchema());
        if (!args.isEmpty()) {
            sb.append("\n\nITS ARGUMENTS IN FULL:");
            for (var e : args.entrySet()) {
                sb.append("\n  • ").append(e.getKey()).append(": ").append(e.getValue());
            }
        }
        return sb.append("\n══════ END OF THE MANUAL FOR ").append(tool.name()).append(" ══════").toString();
    }

    /** Every {@code description} in a schema below its root, by path, in schema order. */
    public static Map<String, String> argumentDocs(JsonObject schema) {
        Map<String, String> out = new LinkedHashMap<>();
        if (schema != null) {
            collect(schema, "", true, out);
        }
        return out;
    }

    private static void collect(JsonObject node, String path, boolean root, Map<String, String> out) {
        if (!root && node.has("description") && node.get("description").isJsonPrimitive()) {
            out.put(path.isEmpty() ? "(value)" : path, node.get("description").getAsString());
        }
        for (var e : node.entrySet()) {
            JsonElement el = e.getValue();
            if ("properties".equals(e.getKey()) && el.isJsonObject()) {
                for (var p : el.getAsJsonObject().entrySet()) {
                    if (p.getValue().isJsonObject()) {
                        collect(p.getValue().getAsJsonObject(), path.isEmpty() ? p.getKey() : path + "." + p.getKey(),
                                false, out);
                    }
                }
            } else if ("items".equals(e.getKey()) && el.isJsonObject()) {
                collect(el.getAsJsonObject(), path + "[]", false, out);
            } else if (el.isJsonObject() && !"properties".equals(e.getKey())) {
                collect(el.getAsJsonObject(), path + "{" + e.getKey() + "}", false, out);
            } else if (el.isJsonArray()) {
                int i = 0;
                for (JsonElement a : el.getAsJsonArray()) {
                    if (a.isJsonObject()) {
                        collect(a.getAsJsonObject(), path + "|" + e.getKey() + i, false, out);
                    }
                    i++;
                }
            }
        }
    }

    // ── once per wish ───────────────────────────────────────────────────────────────────────────

    /**
     * The manuals {@code plan_wish}'s reply carries: the kind's tools, then those named in
     * {@code tools}, each once per wish, within {@link #REPLY_BUDGET}. "" under FULL, with no wish,
     * or when there is nothing new to hand over. Marks what it hands over as delivered.
     */
    public static String forPlan(String wishId, String kind, List<String> named, ToolRegistry tools) {
        if (variant() == Variant.FULL || wishId == null || wishId.isEmpty() || tools == null) {
            return "";
        }
        Set<String> want = new LinkedHashSet<>();
        if (kind != null) {
            want.addAll(KIND_TOOLS.getOrDefault(kind.strip().toLowerCase(Locale.ROOT), List.of()));
        }
        if (named != null) {
            for (String n : named) {
                want.add(n == null ? "" : n.strip().replaceFirst("^mcp__wishwatch__", ""));
            }
        }
        Set<String> given = DELIVERED.computeIfAbsent(wishId, k -> ConcurrentHashMap.newKeySet());
        StringBuilder sb = new StringBuilder();
        List<String> later = new ArrayList<>();
        int used = 0;
        for (String name : want) {
            McpTool tool = tools.byName(name);
            if (tool == null || !isShortened(name) || given.contains(name)) {
                continue;
            }
            String m = manual(tool);
            if (used + m.length() > REPLY_BUDGET) {
                later.add(name);
                continue;
            }
            given.add(name);
            used += m.length();
            sb.append("\n\n").append(m);
        }
        if (!later.isEmpty()) {
            sb.append("\n\n(Not enough room in this reply for the manual of ").append(String.join(", ", later))
                    .append(": its first call will hand it to you.)");
        }
        return sb.toString();
    }

    /**
     * The once-per-wish refusal for a shortened tool whose manual this wish has not had, or null.
     * Marks the manual delivered: the second call runs.
     */
    public static String manualFirst(String wishId, McpTool tool) {
        if (variant() == Variant.FULL || wishId == null || wishId.isEmpty() || tool == null
                || !isShortened(tool.name())) {
            return null;
        }
        Set<String> given = DELIVERED.computeIfAbsent(wishId, k -> ConcurrentHashMap.newKeySet());
        if (!given.add(tool.name())) {
            return null;
        }
        return MANUAL_FIRST.replace("{tool}", tool.name()) + "\n\n" + manual(tool);
    }

    /** Forget a finished wish's deliveries (and, in tests, everything). */
    public static void forget(String wishId) {
        if (wishId == null) {
            DELIVERED.clear();
        } else {
            DELIVERED.remove(wishId);
        }
    }

    /** The first sentence of {@code s}, cut at {@code max} characters on a word. */
    public static String firstSentence(String s, int max) {
        if (s == null) {
            return "";
        }
        String t = s.strip();
        int end = -1;
        for (int i = 0; i < t.length() - 1; i++) {
            char c = t.charAt(i);
            if ((c == '.' || c == '!' || c == '?') && Character.isWhitespace(t.charAt(i + 1))) {
                end = i + 1;
                break;
            }
        }
        if (end > 0) {
            t = t.substring(0, end);
        }
        if (t.length() > max) {
            int cut = t.lastIndexOf(' ', max - 1);
            t = t.substring(0, cut > max / 2 ? cut : max - 1).stripTrailing() + "…";
        }
        return t;
    }

    // ── the summaries ───────────────────────────────────────────────────────────────────────────

    private static Map<String, String> summaries() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("make_item", "Give the child a READY-MADE THING to hold, throw, put down, wear, eat or drink, or "
                + "simply have — a real icon, colour and name, live when it returns. Prefer it over "
                + "author_datapack whenever it fits, and never hand a wished thing over as a bare `give`. A "
                + "REAL game item made special (enchanted, stronger, unbreakable) is this tool with "
                + "base_item. A machine he puts things IN and gets something OUT of is this tool (shape "
                + "`machine`). A thing a creature wears or holds is this tool with `recipient`. To change a "
                + "thing he has: inspect_item, then this with start_from. (An ability for a CREATURE is "
                + "apply_effect.)");
        m.put("apply_effect", "Give a CREATURE a READY-MADE ability: a bite that poisons, fire or a beam every few "
                + "seconds, an aura, a push, a pull, a launch, a colour cycle, and many more — its manual "
                + "lists every one with its parameters and WHEN it fires. Prefer it over author_datapack "
                + "whenever one fits. Not for a pet (follow, friendly, rideable, finds, fights are "
                + "modify_mob's) and not for a thing HE holds (make_item).");
        m.put("sculpt_creature", "Build a creature from coloured BOXES — its own shape and colours, no restart. Use "
                + "it whenever the child names a specific character or look (a mascot, a cartoon "
                + "character, 'a purple baby dragon'), including 'make me <character>' when he then calls "
                + "that character he/she/them. Not define_creature for those. Re-sculpting the same id "
                + "updates every one in the world. Call list_creatures first.");
        m.put("define_creature", "LAST RESORT: invent a creature from a vanilla body shape and skin, only when "
                + "find_content shows nothing installed is what he asked for, or he needs a specific BODY "
                + "colour. Never for a named character or a cheerful look (its tint only darkens: use "
                + "sculpt_creature). If a real mob exists, summon it and use modify_mob instead.");
        m.put("modify_mob", "Change a mob ALREADY in the world, any mob, bosses from other mods too: bigger, a "
                + "glow colour, a name, tougher — and MAKE IT A PET (follow, friendly, rideable, finds, "
                + "fights). 'A <mob> pet that follows me' is summon + one modify_mob. Answer 'make it "
                + "bigger/pink' on a real mob with this, never a lookalike. A recoloured BODY is "
                + "define_creature.");
        m.put("stage_event", "A WORLD EVENT that happens over time and is put back: a wave, a flood, a meteor "
                + "and its crater, it raining creatures or blocks, an earthquake, a crack or sinkhole, a "
                + "landslide, a countdown, a tornado or whirlpool, a crowd of many of one mob. ONE CALL, "
                + "never commands (a hole dug with fill cannot be put back). The design is kept under "
                + "its `name`: the same name stages it again.");
        m.put("paint_surface", "Paint a real picture on a flat surface — a building's wall, a shop front, the "
                + "side of a machine: a face, a logo, a rainbow, a sign. Never a picture out of coloured "
                + "blocks, and not for a creature's colours (paint_creature). A picture of a NAMED "
                + "character: look_up_character first. A real PERSON: their Minecraft skin (from_skin).");
        m.put("build_structure", "Build a real BUILDING out of shapes (box, cylinder, sphere, pyramid) — far "
                + "better than fill commands. To change one that exists: inspect_build, then this with "
                + "the same id and start_from. Not for a picture, a face or a logo (paint_surface), and "
                + "not for a machine that makes something he can hold (make_item, shape machine).");
        m.put("author_datapack", "LAST RESORT: write a brand-new feature in CBScript, compiled to a datapack "
                + "and loaded live. Only when no other tool can express the wish (make_item, apply_effect, "
                + "set_rule, change_drops, modify_mob, modify_player, stage_event, build_structure). Call "
                + "list_datapacks first (reuse an id to update) and cbscript_help for the syntax; "
                + "verify_datapack after.");
        m.put("set_rule", "A new RULE for his world, forever: WHEN something happens (a mob spawns, dies or "
                + "lands; he jumps, sneaks or sprints; something comes near; sunrise, rain, an explosion, a "
                + "fish caught, a thrown thing hits), or `every` N seconds, DO something. ONE CALL — never "
                + "a datapack or a tick loop for these.");
        m.put("modify_player", "Change the CHILD HIMSELF: giant, tiny, fast, strong, bouncy, breathe "
                + "underwater, never die, no fall damage and the like, forever unless timed. Call "
                + "inspect_player first if he already has powers. NOT for 'make me <character>' or "
                + "'make me a dragon': a wish that names a person or character is someone to BUILD "
                + "(sculpt_creature).");
        m.put("change_drops", "Make something DROP an extra item, forever: a mob when it dies, a block when he "
                + "breaks it, leaves, structure chests, fishing. ONE CALL; it adds to what already drops "
                + "(never a datapack or loot table, which replaces it). A special catch for HIS rod is "
                + "make_item's `catches`.");
        m.put("paint_creature", "Repaint whole PARTS of a sculpted creature one flat colour ('make his wings "
                + "purple') without sculpting it again. Whole boxes only: no bands, stripes or shading.");
        return java.util.Collections.unmodifiableMap(m);
    }
}
