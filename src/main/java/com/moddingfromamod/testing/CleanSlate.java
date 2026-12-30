package com.moddingfromamod.testing;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import com.moddingfromamod.builder.BuildRegistry;
import com.moddingfromamod.datapack.DatapackReloader;
import com.moddingfromamod.datapack.DatapackStore;
import com.moddingfromamod.item.ItemSpecStore;
import com.moddingfromamod.item.WishItemCatalogue;
import com.moddingfromamod.event.EventDirector;
import com.moddingfromamod.event.EventPhase;
import com.moddingfromamod.event.StagedEvent;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.mob.EntityHandles;
import com.moddingfromamod.species.Species;
import com.moddingfromamod.species.SpeciesRegistry;
import com.moddingfromamod.wish.LearnedTemplates;
import com.moddingfromamod.wish.reveal.Reveals;
import com.moddingfromamod.world.StandalonePacks;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Every GameTest batch starts in the world the server started with.</b>
 *
 * <p>All of Gate B shares one world and one JVM, and nothing used to clear what a finished test left. Batches run in a
 * new order every run, so a leftover met a different victim each time: most of this suite's flakes were a test reading
 * another test's wish, datapack, creature or item, and every one of them passed when it was run again alone. The rule
 * "undo what you make" was written down and tests kept forgetting it, so the harness does it.
 *
 * <p>Batches are strictly sequential, so when a test starts and no other is running, nothing in the game belongs to a
 * live test. {@link #beforeTest} then puts the shared registries back to what they held before the first test: live
 * wishes are finished; datapacks, creatures and their designs, items, buildings and taught buttons made since are
 * forgotten; events and reveals still playing are ended; loose mobs are removed. What it had to remove is logged ({@link #TAG}) with the batch that left it.
 *
 * <p>It is a net, not a licence. Tests in ONE batch still share everything, so a test still looks only at what it made
 * and still undoes it. And a crowded world is a real player's world: a test about one must stage the crowd itself
 * (docs/TESTING.md, rule 2), because it no longer gets one by accident.
 *
 * <p>{@code -Ptestprops=cleanslate=off} turns it off, to reproduce a leftover flake.
 */
public final class CleanSlate {

    public static final String TAG = "[gt-leftover]";

    private static final Logger LOG = LoggerFactory.getLogger("gt-hygiene");

    /** What the world held before the first test. */
    private record Baseline(Set<String> packs, Set<String> species, Set<String> items, Set<String> designs,
                            Set<String> builds, List<String> taught, Set<java.util.UUID> mobs) {
    }

    private static Baseline baseline;

    private CleanSlate() {
    }

    static boolean on() {
        // a coverage-mapping run maps what a test ran, and the sweep would be mapped to the test after it
        return !"off".equals(System.getProperty("moddingfromamod.cleanslate"))
                && !com.moddingfromamod.testing.gt.CoverageMap.on();
    }

    /**
     * A test's body is about to start (server thread). {@code idle}: no other test is running, so whatever is there
     * was left by {@code previous}.
     */
    public static void beforeTest(MinecraftServer server, boolean idle, String previous) {
        if (!idle || !on()) {
            return;
        }
        try {
            if (baseline == null) {
                baseline = read(server);
                return;
            }
            Map<String, List<String>> left = sweep(server);
            if (!left.isEmpty()) {
                LOG.info("{} batch {} left {}; removed before the next batch", TAG, previous, left);
            }
        } catch (RuntimeException e) {
            LOG.warn("{} could not clean up after batch {}", TAG, previous, e);   // never fail a test over the net
        }
    }

    private static Baseline read(MinecraftServer server) {
        return new Baseline(new HashSet<>(DatapackStore.listIds()), speciesIds(), itemKeys(), designIds(),
                new HashSet<>(BuildRegistry.ids()), LearnedTemplates.savedJsonForTest(), mobIds(server));
    }

    /** Put everything back to the baseline; what was removed, by kind. Only while no test is running. */
    static Map<String, List<String>> sweep(MinecraftServer server) {
        Map<String, List<String>> left = new LinkedHashMap<>();
        for (WishRun r : Marshal.global().live()) {
            Marshal.global().finish(r.wishId());
            note(left, "live wishes", r.shortId() + " '" + r.text() + "'");
        }
        for (String id : DatapackStore.listIds()) {
            if (!baseline.packs().contains(id) && deletePack(server, id)) {
                note(left, "datapacks", id);
            }
        }
        for (String id : speciesIds()) {
            if (!baseline.species().contains(id)) {
                SpeciesRegistry.restoreForTest(null, id, null);
                note(left, "creature designs", id);
            }
        }
        List<WishItemCatalogue.Entry> keep = new ArrayList<>();
        for (WishItemCatalogue.Entry e : WishItemCatalogue.all()) {
            if (baseline.items().contains(e.key())) {
                keep.add(e);
            } else {
                note(left, "items", e.name());
            }
        }
        if (left.containsKey("items")) {
            WishItemCatalogue.replaceAll(keep);
        }
        for (String id : designIds()) {
            if (!baseline.designs().contains(id)) {
                ItemSpecStore.remove(id);
                note(left, "item designs", id);
            }
        }
        for (String id : BuildRegistry.ids()) {
            if (!baseline.builds().contains(id)) {
                BuildRegistry.forgetInMemoryForProbe(id);
                note(left, "buildings", id);
            }
        }
        List<String> taught = LearnedTemplates.savedJsonForTest();
        if (!taught.equals(baseline.taught())) {
            LearnedTemplates.restoreForTest(baseline.taught(), null);
            note(left, "taught buttons", taught.size() + " (were " + baseline.taught().size() + ")");
        }
        // "the wolf he has been talking about" (@wolf): one table for the whole process, never forgotten
        if (EntityHandles.global().size() > 0) {
            note(left, "talked-about mobs", EntityHandles.global().size() + "");
            EntityHandles.global().clearTable();
        }
        // before the mobs: an event still playing goes on bringing its own in (it rained chickens on the next batch)
        for (StagedEvent e : EventDirector.all(server)) {
            if (e.phase() == EventPhase.RUNNING) {
                note(left, "events", e.id());
                EventDirector.endForTest(server, e.id());
            }
        }
        // a wish's moment still to come or still playing: its pillar, its assembly and its landing ring would go on
        // beside the next batch's plot (after the wishes above, whose finish queues one)
        int reveals = Reveals.pending();
        if (reveals > 0) {
            note(left, "reveals", reveals + " still playing");
            Reveals.clear();
        }
        for (Mob m : mobs(server)) {
            if (!baseline.mobs().contains(m.getUUID())) {
                note(left, "mobs", m.getType().toShortString());
                m.discard();
            }
        }
        return left;
    }

    /**
     * Forget a pack a test compiled: its folder in the store and its zip in the world. No reload: what is loaded goes
     * with the next one, and a reload of our own would land in the middle of the next test.
     */
    private static boolean deletePack(MinecraftServer server, String id) {
        Path dir = DatapackStore.featureDir(id);
        if (!Files.isDirectory(dir)) {
            return false;      // the library's, not a test's
        }
        try (Stream<Path> files = Files.walk(dir)) {
            for (Path p : files.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
            Files.deleteIfExists(DatapackReloader.worldDatapackDir(server).resolve(id + ".zip"));
        } catch (IOException e) {
            LOG.warn("{} could not delete datapack {}: {}", TAG, id, e.toString());
            return false;
        }
        StandalonePacks.forget("datapack", id);
        return true;
    }

    /** The first few of a kind by name, then a count: one test can leave hundreds. */
    static void note(Map<String, List<String>> left, String kind, String what) {
        List<String> l = left.computeIfAbsent(kind, k -> new ArrayList<>());
        if (l.size() < 4) {
            l.add(what);
        } else if (l.size() == 4) {
            l.add("+1 more");
        } else {
            String last = l.get(4);
            l.set(4, "+" + (Integer.parseInt(last.substring(1, last.indexOf(' '))) + 1) + " more");
        }
    }

    private static Set<String> speciesIds() {
        Set<String> ids = new HashSet<>();
        for (Species s : SpeciesRegistry.all()) {
            ids.add(s.id());
        }
        return ids;
    }

    private static Set<String> itemKeys() {
        Set<String> keys = new HashSet<>();
        for (WishItemCatalogue.Entry e : WishItemCatalogue.all()) {
            keys.add(e.key());
        }
        return keys;
    }

    private static Set<String> designIds() {
        Set<String> ids = new HashSet<>();
        for (ItemSpecStore.Spec s : ItemSpecStore.all()) {
            ids.add(s.id());
        }
        return ids;
    }

    private static List<Mob> mobs(MinecraftServer server) {
        List<Mob> out = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof Mob m && m.isAlive()) {
                    out.add(m);
                }
            }
        }
        return out;
    }

    private static Set<java.util.UUID> mobIds(MinecraftServer server) {
        Set<java.util.UUID> ids = new HashSet<>();
        for (Mob m : mobs(server)) {
            ids.add(m.getUUID());
        }
        return ids;
    }
}
