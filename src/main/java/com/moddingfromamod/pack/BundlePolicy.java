package com.moddingfromamod.pack;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * <b>Which wished things a client is offered at join, and in which bundles</b>: the ONE pack policy every platform's
 * join packs follow (docs/MESH_CREATURES.md, "Join packs"). Pure, no Minecraft.
 *
 * <p>A client pays for every pack it is offered at each join (a download for a pack it has not cached, a load for one it
 * has), so things are offered in a few BUNDLES, and the bundles are kept STABLE, because a client caches a pack by its
 * content and a bundle whose content moved is a new download:
 * <ul>
 *   <li><b>Closed</b> bundles hold {@link Rules#bundleSize()} things in the order they were first bundled and never
 *       change: a client that has one keeps it.</li>
 *   <li>One <b>recent</b> bundle holds the things since; a new thing changes only it, so a returning player downloads at
 *       most one small bundle again. When it fills it is closed AS IT IS: the same content, the same name.</li>
 *   <li>A closed bundle more than half of whose things are no longer offered is opened up again, only when nobody is on
 *       ({@code compact}): its things still offered go back to the recent bundle, and each client downloads them once
 *       more. While anybody plays, a closed bundle is never touched.</li>
 *   <li>A bundle is named by its content ({@link Bundle#key()}), so the same things are always the same pack.</li>
 * </ul>
 *
 * <p><b>What is offered</b> ({@link #offered}): only the things in use in this world: used within
 * {@link Rules#windowDays()} days (a thing standing in a loaded part of the world is used today), plus a set that is
 * always offered. A thing that loads at RUNTIME on a platform ({@link Need#RUNTIME}) is never bundled for it.
 *
 * <p>Each platform brings its own {@link Rules} and its own answer to "must this thing be in the pack, or does it load at
 * runtime?": on Java a detailed creature drawn as map pixels (J4) needs no pack, while the J3 form needs its models in
 * the pack; a platform with no runtime path (a client that draws only what its pack defines) bundles everything it is
 * offered. Building the pack files from a plan stays the platform's own.
 */
public final class BundlePolicy {

    private BundlePolicy() {
    }

    /**
     * A platform's numbers: how many things a closed bundle holds, and for how many days a thing stays offered after it
     * was last used.
     */
    public record Rules(int bundleSize, int windowDays) {
        public Rules {
            if (bundleSize < 1) {
                throw new IllegalArgumentException("a bundle holds at least one thing: " + bundleSize);
            }
            if (windowDays < 0) {
                throw new IllegalArgumentException("a window of days is not negative: " + windowDays);
            }
        }
    }

    /** Where a platform gets a thing from: its join pack, or loaded at runtime with no pack. */
    public enum Need {
        PACK, RUNTIME
    }

    /** One bundle: closed or the recent one, and its things' ids in order. */
    public record Bundle(boolean closed, List<String> ids) {

        public Bundle {
            ids = List.copyOf(ids);
        }

        /** The bundle's name: 16 hex digits of its content's SHA-1, so the same things are always the same pack. */
        public String key() {
            return sha1(String.join(",", ids)).substring(0, 16);
        }
    }

    /**
     * The next plan from the last one: {@code offered} is every thing to offer now, in a stable order (new ones are
     * bundled in that order); {@code compact} when nobody is on, so a mostly unoffered closed bundle may be opened up.
     * Every offered thing is in exactly one bundle of the answer.
     */
    public static List<Bundle> plan(List<Bundle> last, List<String> offered, boolean compact, Rules rules) {
        Set<String> alive = new LinkedHashSet<>(offered);
        List<Bundle> out = new ArrayList<>();
        List<String> recent = new ArrayList<>();
        Set<String> placed = new HashSet<>();
        for (Bundle b : last) {
            if (!b.closed()) {
                for (String id : b.ids()) {
                    if (alive.contains(id) && placed.add(id)) {
                        recent.add(id);
                    }
                }
                continue;
            }
            long dead = b.ids().stream().filter(id -> !alive.contains(id)).count();
            if (compact && dead * 2 > b.ids().size()) {
                for (String id : b.ids()) {
                    if (alive.contains(id) && placed.add(id)) {
                        recent.add(id);
                    }
                }
                continue;
            }
            if (b.ids().stream().anyMatch(placed::contains)) {
                // a thing already in an earlier bundle (a hand-edited plan): this one cannot stay as it is
                for (String id : b.ids()) {
                    if (alive.contains(id) && placed.add(id)) {
                        recent.add(id);
                    }
                }
                continue;
            }
            out.add(b);
            placed.addAll(b.ids());
        }
        for (String id : alive) {
            if (placed.add(id)) {
                recent.add(id);
            }
        }
        int size = rules.bundleSize();
        while (recent.size() >= size) {
            out.add(new Bundle(true, recent.subList(0, size)));
            recent = new ArrayList<>(recent.subList(size, recent.size()));
        }
        if (!recent.isEmpty()) {
            out.add(new Bundle(false, recent));
        }
        return out;
    }

    /**
     * <b>Only the things this world uses</b>: of {@code all} (every thing a pack could be made for, in a stable order),
     * those whose key was used within the window, or is in {@code always}, and which this platform takes from its pack.
     * A key is a thing's own id, or another id the platform records use under ({@code idOfKey}: e.g. a creature's species,
     * so a re-made creature keeps the offer its species earned).
     *
     * @param used    each key's last day of use (epoch days)
     * @param today   today, in epoch days
     * @param idOfKey a recorded key's thing id, when the key is not the id itself
     * @param all     every thing a pack exists for, in order
     * @param always  keys (or ids) offered whatever the record says
     * @param need    this platform's answer for each id: {@link Need#RUNTIME} is never bundled
     */
    public static List<String> offered(Map<String, Long> used, long today, Map<String, String> idOfKey,
                                       List<String> all, Set<String> always, Function<String, Need> need,
                                       Rules rules) {
        Set<String> want = new HashSet<>();
        for (Map.Entry<String, Long> e : used.entrySet()) {
            if (today - e.getValue() > rules.windowDays()) {
                continue;
            }
            want.add(idOfKey.getOrDefault(e.getKey(), e.getKey()));
        }
        for (String k : always) {
            want.add(idOfKey.getOrDefault(k, k));
        }
        List<String> out = new ArrayList<>();
        for (String id : all) {
            if (want.contains(id) && need.apply(id) == Need.PACK) {
                out.add(id);
            }
        }
        return out;
    }

    /**
     * Record that {@code key} was used {@code today}. Answers whether this use matters to the next plan: true when the
     * key had not been used within the window (it was not offered, and is now), false for a key already offered or
     * already recorded today (nothing to write).
     */
    public static Use use(Map<String, Long> used, String key, long today, Rules rules) {
        Long was = used.put(key, today);
        if (was != null && was == today) {
            return Use.SAME_DAY;
        }
        return was == null || today - was > rules.windowDays() ? Use.NEWLY_OFFERED : Use.STILL_OFFERED;
    }

    /** What one use changed. */
    public enum Use {
        /** Already recorded today: nothing to write. */
        SAME_DAY,
        /** Recorded with a new day, and it was offered already: write the record, the plan is unchanged. */
        STILL_OFFERED,
        /** Recorded, and it was not offered before: write the record and plan again for the next joins. */
        NEWLY_OFFERED
    }

    /** The use record's text: {@code <key> <epoch day>} a line, after a comment line. */
    public static String writeUsed(Map<String, Long> used) {
        StringBuilder sb = new StringBuilder("# what this world used, by day: key epoch-day\n");
        new TreeMap<>(used).forEach((k, d) -> sb.append(k).append(' ').append(d).append('\n'));
        return sb.toString();
    }

    /** The use record read back; a line that is not {@code <key> <number>} is not ours and is dropped. */
    public static Map<String, Long> readUsed(String text) {
        Map<String, Long> out = new HashMap<>();
        for (String line : text.split("\n")) {
            String[] f = line.trim().split("\\s+");
            if (f.length == 2 && !f[0].startsWith("#")) {
                try {
                    out.put(f[0], Long.parseLong(f[1]));
                } catch (NumberFormatException e) {
                    // not ours: dropped
                }
            }
        }
        return out;
    }

    /** The plan's text: one line a bundle, {@code closed|recent <name> <id> <id> …}, the name from {@code nameOf}. */
    public static String write(List<Bundle> plan, Function<Bundle, String> nameOf) {
        StringBuilder sb = new StringBuilder("# join bundles v1: state name id…\n");
        for (Bundle b : plan) {
            sb.append(b.closed() ? "closed " : "recent ").append(nameOf.apply(b));
            for (String id : b.ids()) {
                sb.append(' ').append(id);
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    /**
     * The plan read back. A line whose name is not its content's ({@code nameOf}) is not ours and is dropped, so the
     * bundle is planned again.
     */
    public static List<Bundle> read(String text, Function<Bundle, String> nameOf) {
        List<Bundle> out = new ArrayList<>();
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) {
                continue;
            }
            String[] f = t.split("\\s+");
            if (f.length < 3 || !(f[0].equals("closed") || f[0].equals("recent"))) {
                continue;
            }
            Bundle b = new Bundle(f[0].equals("closed"), List.of(f).subList(2, f.length));
            if (nameOf.apply(b).equals(f[1])) {
                out.add(b);
            }
        }
        return out;
    }

    /** Lower-case hex SHA-1 of {@code s} (UTF-8). */
    public static String sha1(String s) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-1").digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) {
                sb.append(String.format(Locale.ROOT, "%02x", x));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
