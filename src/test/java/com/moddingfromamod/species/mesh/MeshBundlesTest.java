package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Gate A: the join bundles' rule (docs/MESH_CREATURES.md, "Join": stable bundles). A new mesh changes ONLY the open
 * bundle; a full bundle's content (and so its hash, what a returning player's client has cached) never changes. Checked
 * on the rule and on the real store's built pack folders.
 */
class MeshBundlesTest {

    @Test
    void theStoreKeepsAbsolutePaths() {
        // the server hands the world folder relatively ("world/…") and the job runs in its own folder: a relative store
        // path made the first real wish write its outputs inside themselves, and skeleton.py then found nothing
        MeshStore s = new MeshStore(Path.of("world", MeshStore.DIR));
        assertTrue(s.root().isAbsolute(), "store root " + s.root());
    }

    @Test
    void meshesGoIntoBundlesInTheOrderTheyWereMade() {
        List<MeshBundles.Bundle> b = MeshBundles.of(List.of("a", "b", "c", "d", "e"), 2);
        assertEquals(3, b.size());
        assertEquals(List.of("a", "b"), b.get(0).meshes());
        assertTrue(b.get(0).full() && b.get(1).full());
        assertEquals(List.of("e"), b.get(2).meshes());
        assertTrue(!b.get(2).full());
        assertEquals(List.of(), MeshBundles.of(List.of(), 16));
    }

    @Test
    void aNewMeshChangesOnlyTheOpenBundle() {
        List<String> ids = new ArrayList<>();
        List<MeshBundles.Bundle> before = MeshBundles.of(ids, 3);
        for (int i = 0; i < 20; i++) {
            ids.add("m" + i);
            List<MeshBundles.Bundle> after = MeshBundles.of(ids, 3);
            for (int k = 0; k < before.size(); k++) {
                if (before.get(k).full()) {
                    assertEquals(before.get(k), after.get(k), "a full bundle changed when m" + i + " was added");
                }
            }
            int changed = 0;
            for (int k = 0; k < after.size(); k++) {
                if (k >= before.size() || !before.get(k).equals(after.get(k))) {
                    changed++;
                }
            }
            assertEquals(1, changed, "exactly one bundle (the open one, or a new one) takes m" + i);
            before = after;
        }
    }

    @Test
    void theStoreRewritesOnlyTheOpenBundlesPack(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        add(store, tmp, "aa_000001", "aa");
        add(store, tmp, "bb_000002", "bb");
        List<MeshStore.BuiltBundle> one = store.buildBundles(2);
        assertEquals(1, one.size());
        long full = Files.getLastModifiedTime(one.get(0).dir().resolve("pack.mcmeta")).toMillis();
        add(store, tmp, "cc_000003", "cc");
        List<MeshStore.BuiltBundle> two = store.buildBundles(2);
        assertEquals(2, two.size());
        assertEquals(one.get(0).digest(), two.get(0).digest(), "the full bundle's content is unchanged");
        assertEquals(full, Files.getLastModifiedTime(two.get(0).dir().resolve("pack.mcmeta")).toMillis(),
                "the full bundle's folder was not rewritten");
        add(store, tmp, "dd_000004", "dd");
        List<MeshStore.BuiltBundle> three = store.buildBundles(2);
        assertEquals(two.get(0).digest(), three.get(0).digest());
        assertNotEquals(two.get(1).digest(), three.get(1).digest(), "the open bundle took the new mesh");
        assertTrue(Files.exists(three.get(1).dir().resolve("assets/j3/items/dd_000004_body.json")));
        assertTrue(Files.exists(three.get(0).dir().resolve("assets/j3/textures/item/aa_000001.png")));
        assertEquals("dd_000004", store.forSpecies("dd").orElseThrow().mesh());
        assertEquals(List.of("body", "head"), store.forSpecies("aa").orElseThrow().bones());
    }

    @Test
    void meshIdsAreResourceIds() {
        String id = MeshStore.newMeshId("Toad, King of the Riverbank!", 0xabcdef12L);
        assertTrue(id.matches("[a-z0-9_]{1,32}"), id);
        assertTrue(id.endsWith("_cdef12"), id);
        assertTrue(MeshStore.newMeshId("", 1).startsWith("creature_"));
    }

    @Test
    void progressLinesRead() {
        var s = MeshJob.parse("{\"step\":\"mesh_session\",\"words\":\"Sculpting your wolf in 3D...\",\"fraction\":0.12}")
                .orElseThrow();
        assertEquals("Sculpting your wolf in 3D...", s.words());
        assertEquals(0.12 * MeshJob.JOB_SHARE, MeshJob.barFraction(s, 0), 1e-9);
        assertEquals(0.5, MeshJob.barFraction(s, 0.5), 1e-9, "the bar never goes back");
        assertTrue(MeshJob.parse("{\"step\":\"x\",\"words\":\"hi\",\"fract").isEmpty(), "a half line is not one");
        assertTrue(Double.isNaN(MeshJob.parse("{\"step\":\"x\",\"words\":\"\",\"fraction\":null}").orElseThrow()
                .fraction()));
    }

    /** A fake job output for {@code mesh}: what the job (MeshPipeline) and the skeleton step leave in {@code OUT/<mesh>/}. */
    private static void add(MeshStore store, Path tmp, String mesh, String species) throws IOException {
        Path out = tmp.resolve("jobs").resolve(mesh);
        Path j3 = out.resolve("j3pack/assets/j3");
        Files.createDirectories(j3.resolve("items"));
        Files.createDirectories(j3.resolve("textures/item"));
        Files.writeString(j3.resolve("items/" + mesh + "_body.json"), "{\"model\":\"" + mesh + "\"}");
        Files.write(j3.resolve("textures/item/" + mesh + ".png"), new byte[]{1, 2, 3, (byte) mesh.hashCode()});
        Files.writeString(out.resolve(mesh + "_sculpt.json"), "{\"parts\":[]}");
        Files.writeString(out.resolve(mesh + "_skeleton.json"),
                "{\"parts\":[{\"name\":\"body\",\"part\":\"body\"},{\"name\":\"head\",\"part\":\"head\"}]}");
        Files.writeString(out.resolve(mesh + ".json"), "{\"parts\":[\"body\",\"head\"]}");
        Files.writeString(out.resolve(mesh + "_j4.json"), "{}");
        store.add(mesh, species, out, new JsonObject());
    }
}
