package com.moddingfromamod.testing;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * <b>What NeoForge compares when a player joins a world, and the committed answer for Moddy.</b> The pure half of
 * {@code net/JoinCompatGameTest}: the committed list, the line format, and the comparison with its messages. No
 * Minecraft here, so Gate A tests every rule ({@code JoinCompatTest}).
 *
 * <h2>Why this is a gate</h2>
 *
 * <p>Moddy is a vanilla-compat mod, and friends who join a world each keep their own copy of it: the host's copy is
 * not copied to them. So a friend whose Moddy is a different release than the host's must still get in. What can stop
 * him is anything NeoForge negotiates while a client configures, between two games that both run Moddy (read from
 * NeoForge 21.8's {@code SyncRegistries}, {@code ClientPayloadHandler}, {@code NetworkComponentNegotiator},
 * {@code CheckFeatureFlags}, {@code CheckExtensibleEnums}, {@code RegistryDataMapNegotiation} and
 * {@code DataPackRegistriesHooks}). One line kind per thing it compares:
 *
 * <ul>
 *   <li>{@code registry <registry> <id>}: an entry of ours in a registry NeoForge syncs to the client by number
 *       (items, blocks, block entities, entity types, sounds, menus, data components, ...). A client missing an entry
 *       the server has is disconnected ("server with unknown keys"). Added: a friend on an older Moddy cannot join a
 *       host on this one. Removed: a friend on this one cannot join a host on an older one.</li>
 *   <li>{@code blockstate <block> <property>=<values>}: not a refusal, and worse. Block-state numbers are counted from
 *       every block's states in registry order, so a property added to or changed on one of our blocks shifts the
 *       number of every block state after it, and the friend's game draws the host's world as the wrong blocks.</li>
 *   <li>{@code entitydata <entity> +<n> <serializer>}: our own synced data on one of our entities, numbered after
 *       vanilla's. Data with a number or a type the friend's copy does not define fails when it arrives, and he is
 *       disconnected.</li>
 *   <li>{@code channel <protocol> <id> version=<v> flow=<flow> <optional|REQUIRED>}: a network channel. A REQUIRED
 *       channel refuses every client that lacks it, a stock client included. An optional one the other side lacks is
 *       dropped, so adding or removing one is safe; but a channel BOTH sides have must match in version and direction
 *       exactly, or the whole join is refused. {@code {version}} stands for this jar's version in the one channel
 *       whose id carries it ({@code net/ModdyPresence}).</li>
 *   <li>{@code featureflag <id>}, {@code modstoml enumExtensions=<file>} (or {@code featureFlags=}),
 *       {@code datamap <registry> <id> <mandatory|optional>}, {@code datapackregistry <registry>}: a custom feature
 *       flag, an extended enum, a
 *       mandatory data map and a synced datapack registry of our own each refuse a client that differs, and a stock
 *       client outright. Moddy has none, and the committed list says so by having no such line.</li>
 * </ul>
 *
 * <h2>What a stock client needs</h2>
 *
 * <p>A client with no mods is never sent the registry snapshot (NeoForge syncs registries only to a NeoForge client),
 * so registry entries and block states are not what lets it in; what keeps working for it is that Moddy never sends
 * it one of its own registered things (the vanilla carriers). What refuses a stock client at join is the last group
 * above and a REQUIRED channel: every one of those is a line this list does not have.
 *
 * <h2>Changing the list</h2>
 *
 * <p>{@link #COMMITTED} changes only by a deliberate edit in a pull request, and an edit that adds, removes or changes
 * anything but an optional channel needs the owner's decision first: after it, players on older copies of Moddy
 * cannot join a world hosted on this one, or the reverse.
 */
public final class JoinCompat {

    /** The namespace whose entries, channels and flags are ours. */
    public static final String NAMESPACE = "moddingfromamod";

    /** The placeholder for this jar's version inside a channel id ({@code net/ModdyPresence}). */
    public static final String VERSION_PLACEHOLDER = "{version}";

    /**
     * <b>The committed list: everything a joining NeoForge client compares with Moddy's server.</b> One line each,
     * sorted. The registry, block-state and entity-data lines are the same in every 1.21.8 release from 1.0.3 on (read
     * from each release's source); the presence channel arrived later, which is safe because it is optional. Read the
     * class javadoc before editing it: an edit to any line but an optional channel's needs the owner's decision,
     * because older copies of Moddy then cannot join.
     */
    public static final String COMMITTED = """
            blockstate moddingfromamod:paint_panel facing=north|south|west|east
            channel play moddingfromamod:present/{version} version=1 flow=clientbound optional
            entitydata moddingfromamod:wish_mob +0 string
            registry minecraft:block moddingfromamod:paint_panel
            registry minecraft:block_entity_type moddingfromamod:paint_panel
            registry minecraft:entity_type moddingfromamod:wish_mob
            registry minecraft:item moddingfromamod:example_gem
            registry minecraft:item moddingfromamod:paint_panel
            registry minecraft:item moddingfromamod:wish_egg
            registry minecraft:item moddingfromamod:wish_item
            registry minecraft:item moddingfromamod:wish_watch
            """;

    /** The line kinds, in the order a report lists them. */
    public static final List<String> KINDS = List.of("registry", "blockstate", "entitydata", "channel", "featureflag",
            "modstoml", "datamap", "datapackregistry");

    private JoinCompat() {
    }

    /** One finding: the line, what happened to it, and whether it stops a player on another Moddy from joining. */
    public record Finding(String line, Change change, boolean breaksJoin, String why) {
        public String render() {
            return "  " + change.word + " " + line + "\n      " + why;
        }
    }

    /** What happened to a line between the committed list and this build. */
    public enum Change {
        ADDED("+ ADDED  "), REMOVED("- REMOVED"), CHANGED("~ CHANGED");

        final String word;

        Change(String word) {
            this.word = word;
        }
    }

    /** The lines of a list: trimmed, blank lines and {@code #} comments dropped, sorted, duplicates kept once. */
    public static List<String> lines(String text) {
        java.util.TreeSet<String> out = new java.util.TreeSet<>();
        for (String raw : text.split("\n", -1)) {
            String l = raw.strip().replaceAll("\\s+", " ");
            if (!l.isEmpty() && !l.startsWith("#")) {
                out.add(l);
            }
        }
        return List.copyOf(out);
    }

    /** The kind of a line (its first word), or null if it is not one of {@link #KINDS}. */
    public static String kind(String line) {
        int sp = line.indexOf(' ');
        String k = sp < 0 ? line : line.substring(0, sp);
        return KINDS.contains(k) ? k : null;
    }

    /** A line no reader would accept: not one of the kinds, or the wrong number of words for its kind. */
    public static List<String> malformed(List<String> lines) {
        List<String> bad = new ArrayList<>();
        for (String l : lines) {
            String k = kind(l);
            int words = l.split(" ").length;
            boolean ok = k != null && switch (k) {
                case "registry", "blockstate" -> words == 3;
                case "entitydata", "datamap" -> words == 4;
                case "channel" -> words == 6 && l.contains(" version=") && l.contains(" flow=")
                        && (l.endsWith(" optional") || l.endsWith(" REQUIRED"));
                default -> words == 2;
            };
            if (!ok) {
                bad.add(l);
            }
        }
        return bad;
    }

    /**
     * Everything that differs between the committed list and what this build registers, ADDED and REMOVED by line
     * and CHANGED for a channel whose id is on both sides with another version, direction or optionality.
     */
    public static List<Finding> compare(List<String> committed, List<String> observed) {
        Map<String, String> wasChannels = channelsById(committed);
        Map<String, String> nowChannels = channelsById(observed);
        List<Finding> out = new ArrayList<>();
        for (String l : observed) {
            if (committed.contains(l)) {
                continue;
            }
            String id = channelKey(l);
            if (id != null && wasChannels.containsKey(id)) {
                out.add(new Finding(wasChannels.get(id) + "  ->  " + l, Change.CHANGED, true, whyChanged(l)));
            } else {
                out.add(new Finding(l, Change.ADDED, breaks(l, Change.ADDED), why(l, Change.ADDED)));
            }
        }
        for (String l : committed) {
            if (observed.contains(l)) {
                continue;
            }
            String id = channelKey(l);
            if (id == null || !nowChannels.containsKey(id)) {
                out.add(new Finding(l, Change.REMOVED, breaks(l, Change.REMOVED), why(l, Change.REMOVED)));
            }
        }
        out.sort(java.util.Comparator.comparing((Finding f) -> KINDS.indexOf(kind(f.line())))
                .thenComparing(Finding::line));
        return out;
    }

    /** The failure message for a non-empty comparison: what changed, why each breaks a join, and who decides. */
    public static String report(List<Finding> findings) {
        boolean anyBreaks = findings.stream().anyMatch(Finding::breaksJoin);
        StringBuilder sb = new StringBuilder();
        sb.append(anyBreaks
                ? "JOIN COMPATIBILITY: this build changes what NeoForge compares when a player joins, so players on "
                        + "other copies of Moddy can no longer join each other's worlds:\n"
                : "JOIN COMPATIBILITY: this build changes the list of what a joining player is compared on; nothing "
                        + "below stops a join, but the list must say it:\n");
        for (Finding f : findings) {
            sb.append(f.render()).append('\n');
        }
        if (anyBreaks) {
            sb.append("Moddy is a vanilla-compat mod and friends each keep their own copy: a host and a friend on "
                    + "different Moddy releases must still meet. Undo the change, or, if it is truly needed, edit "
                    + "JoinCompat.COMMITTED (src/main/java/com/moddingfromamod/testing/JoinCompat.java) with the "
                    + "owner's decision first: after it, older copies of Moddy cannot join a world hosted on this one "
                    + "(or the reverse).");
        } else {
            sb.append("Record it in JoinCompat.COMMITTED (src/main/java/com/moddingfromamod/testing/JoinCompat.java) in "
                    + "this pull request: once released, a channel's version and direction can never change.");
        }
        return sb.toString();
    }

    private static boolean breaks(String line, Change change) {
        if ("channel".equals(kind(line))) {
            // an optional channel the other side lacks is dropped; a required one refuses everyone without it
            return line.endsWith(" REQUIRED") && change == Change.ADDED;
        }
        if ("datamap".equals(kind(line))) {
            return line.endsWith(" mandatory");
        }
        return true;
    }

    private static String why(String line, Change change) {
        String k = kind(line);
        String side = change == Change.ADDED
                ? "a host on this build has it and a friend on an older Moddy does not"
                : "a host on an older Moddy has it and a friend on this build does not";
        return switch (k == null ? "" : k) {
            case "registry" -> side + ": NeoForge syncs this registry by number at join and disconnects a client "
                    + "missing an entry the server has (\"server with unknown keys\").";
            case "blockstate" -> "block-state numbers are counted from every block's states in registry order, so a "
                    + "changed property shifts the number of every block state after it: the friend joins and sees "
                    + "the host's world as the wrong blocks.";
            case "entitydata" -> side + ": synced entity data with a number or type the friend's copy does not "
                    + "define fails when it arrives, and he is disconnected.";
            case "channel" -> line.endsWith(" REQUIRED")
                    ? "a REQUIRED channel refuses every client that lacks it at join, a stock client and a friend on "
                            + "an older Moddy included. Register it with registrar.optional() (net/ModNetwork)."
                    : "an optional channel the other side lacks is dropped at join, so this alone breaks nothing.";
            case "datamap" -> line.endsWith(" mandatory")
                    ? "a mandatory data map refuses every client that does not have it, stock clients included."
                    : "an optional data map is sent only to a client that knows it.";
            case "featureflag" -> "a custom feature flag refuses any client whose set of flags differs, and every "
                    + "stock client.";
            case "modstoml" -> "extended enums and custom feature flags (declared in neoforge.mods.toml) refuse a "
                    + "client whose set differs, and every stock client.";
            case "datapackregistry" -> "a client must have each of the server's synced custom datapack registries; "
                    + "a stock client never does.";
            default -> "not a line kind this gate knows.";
        };
    }

    private static String whyChanged(String line) {
        if (line.endsWith(" REQUIRED")) {
            return why(line, Change.ADDED);
        }
        return "a channel BOTH sides register must match in version and direction exactly, or NeoForge refuses the "
                + "whole join, optional or not. Keep the old version and direction, or give the new shape a new "
                + "channel id.";
    }

    /** {@code <protocol> <id>} for a channel line, else null. */
    private static String channelKey(String line) {
        if (!"channel".equals(kind(line))) {
            return null;
        }
        String[] w = line.split(" ");
        return w.length >= 3 ? w[1] + " " + w[2] : null;
    }

    private static Map<String, String> channelsById(List<String> lines) {
        Map<String, String> out = new LinkedHashMap<>();
        for (String l : lines) {
            String id = channelKey(l);
            if (id != null) {
                out.put(id, l);
            }
        }
        return out;
    }

    /** Lines grouped by kind, for a census print a person can read. */
    public static String census(List<String> lines) {
        Map<String, List<String>> byKind = new TreeMap<>(java.util.Comparator.comparingInt(k -> {
            int i = KINDS.indexOf(k);
            return i < 0 ? KINDS.size() : i;
        }));
        for (String l : lines) {
            String k = kind(l);
            byKind.computeIfAbsent(k == null ? "?" : k, x -> new ArrayList<>()).add(l);
        }
        StringBuilder sb = new StringBuilder();
        byKind.values().forEach(ls -> ls.forEach(l -> sb.append(l).append('\n')));
        return sb.toString();
    }
}
