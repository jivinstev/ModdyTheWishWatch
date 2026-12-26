package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import com.google.gson.JsonObject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Gate A: the join bundles on the real store's pack folders (docs/MESH_CREATURES.md, "Join packs"; the policy itself is
 * {@code pack/BundlePolicyTest}'s). A new mesh changes ONLY the recent bundle; a closed bundle's content (and so its hash,
 * what a returning player's client has cached) never changes while anybody plays; only meshes this world used are
 * carried, and the packs shrink only when nobody is on; a reused mesh is one mesh for two species.
 */
class MeshBundlesTest {

    @Test
    void theStoreKeepsAbsolutePaths() {
        // the server hands the world folder relatively ("world/…") and the job runs in its own folder: a relative store
        // path made the first real wish write its outputs inside themselves, and skeleton.py then found nothing
        MeshStore s = new MeshStore(Path.of("world", MeshStore.DIR));
        assertTrue(s.root().isAbsolute(), "store root " + s.root());
    }

    static final com.moddingfromamod.pack.BundlePolicy.Rules TWO = new com.moddingfromamod.pack.BundlePolicy.Rules(2, 30);

    @Test
    void theStoreRewritesOnlyTheRecentBundlesPack(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        long today = MeshStore.today();
        add(store, tmp, "aa_000001", "aa");
        add(store, tmp, "bb_000002", "bb");
        List<MeshStore.BuiltBundle> one = store.buildBundles(TWO, today, false).bundles();
        assertEquals(1, one.size());
        assertTrue(one.get(0).bundle().closed());
        long full = Files.getLastModifiedTime(one.get(0).dir().resolve("pack.mcmeta")).toMillis();
        add(store, tmp, "cc_000003", "cc");
        List<MeshStore.BuiltBundle> two = store.buildBundles(TWO, today, false).bundles();
        assertEquals(2, two.size());
        assertEquals(one.get(0).digest(), two.get(0).digest(), "the closed bundle's content is unchanged");
        assertEquals(full, Files.getLastModifiedTime(two.get(0).dir().resolve("pack.mcmeta")).toMillis(),
                "the closed bundle's folder was not rewritten");
        add(store, tmp, "dd_000004", "dd");
        add(store, tmp, "ee_000005", "ee");
        List<MeshStore.BuiltBundle> three = store.buildBundles(TWO, today, false).bundles();
        assertEquals(two.get(0).digest(), three.get(0).digest());
        assertEquals(two.get(1).bundle().ids(), List.of("cc_000003"));
        assertEquals(List.of("cc_000003", "dd_000004"), three.get(1).bundle().ids(),
                "the recent bundle took the new mesh and closed as it was");
        assertTrue(Files.exists(three.get(1).dir().resolve("assets/j3/items/dd_000004_body.json")));
        assertTrue(Files.exists(three.get(0).dir().resolve("assets/j3/textures/item/aa_000001.png")));
        assertEquals("dd_000004", store.forSpecies("dd").orElseThrow().mesh());
        assertEquals(List.of("body", "head"), store.forSpecies("aa").orElseThrow().bones());
    }

    @Test
    void theJoinPacksCarryOnlyWhatThisWorldUsesAndShrinkOnlyWhenNobodyIsOn(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        long made = MeshStore.today();
        for (int i = 0; i < 6; i++) {
            add(store, tmp, String.format("m%d_00000%d", i, i), "m" + i);
        }
        MeshStore.Bundles now = store.buildBundles(TWO, made, true);
        assertEquals(6, now.offered(), "every mesh just made is offered");
        assertEquals(3, now.bundles().size());
        // 40 days on: only m4 and m5 were worn by a creature since
        long later = made + 40;
        store.use("m4_000004", later - 1);
        store.use("m5_000005", later);
        MeshStore.Bundles playing = store.buildBundles(TWO, later, false);
        assertEquals(2, playing.offered());
        assertEquals(3, playing.bundles().size(), "while anybody plays the closed bundles a client holds stay");
        assertEquals(0, playing.removed());
        MeshStore.Bundles quiet = store.buildBundles(TWO, later, true);
        assertEquals(1, quiet.bundles().size(), "nobody on: the bundles of unused meshes are opened up");
        assertEquals(List.of("m4_000004", "m5_000005"), quiet.bundles().get(0).bundle().ids());
        assertEquals(now.bundles().get(2).digest(), quiet.bundles().get(0).digest(),
                "the bundle of the two still used is the very one clients already hold");
        assertEquals(2, quiet.removed(), "the old bundle folders are gone");
        try (var s = Files.list(store.root().resolve("packs"))) {
            assertEquals(2, s.count(), "one bundle folder and the plan");
        }
        assertTrue(Files.isDirectory(store.dir("m0_000000")), "an unused mesh leaves the packs, never the store");
        // a mesh worn again comes back, into the recent bundle
        assertEquals(com.moddingfromamod.pack.BundlePolicy.Use.NEWLY_OFFERED, store.use("m0_000000", later));
        MeshStore.Bundles back = store.buildBundles(TWO, later, false);
        assertEquals(3, back.offered());
        assertEquals(List.of("m0_000000"), back.bundles().get(1).bundle().ids());
    }

    @Test
    void aReusedMeshIsOneMeshForTwoSpecies(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        add(store, tmp, "pf_000001", "puffo");
        MeshStore.Entry e = store.addSpecies("pf_000001", "puffo_2");
        assertEquals(List.of("body", "head"), e.bones());
        assertEquals("pf_000001", store.forSpecies("puffo").orElseThrow().mesh(), "the first creature keeps it");
        assertEquals("pf_000001", store.forSpecies("puffo_2").orElseThrow().mesh(), "the second wears it too");
        assertEquals(List.of("pf_000001"), store.meshes());
        assertEquals(1, store.buildBundles(TWO, MeshStore.today(), true).offered(), "one mesh, bundled once");
        JsonObject answer = MeshMaker.reusedShape(store, "pf_000001");
        assertEquals(2, answer.getAsJsonArray("parts").size(), "the skeleton, as a fresh job answers it");
        assertTrue(answer.has(MeshMaker.FULL_SHAPE));
        assertThrows(IOException.class, () -> store.addSpecies("nope_000000", "x"));
    }

    /**
     * #3227's "done when", on the maker's reuse: without a forget, a second wish for the character reuses its mesh (no
     * job); after a forget, there is nothing to reuse, and the first creature still has its mesh.
     */
    @Test
    void aSecondWishReusesTheMeshUntilTheCharacterIsForgotten(@TempDir Path tmp) throws IOException {
        Path before = com.moddingfromamod.reference.ReferenceResearcher.cacheRoot();
        com.moddingfromamod.reference.ReferenceResearcher.cacheDir(tmp.resolve("reference-cache"));
        try {
            MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
            add(store, tmp, "pf_000001", "puffo");
            assertTrue(MeshMaker.reuseFrom(store, "Puffo", "puffo_2").isEmpty(), "never linked: nothing to reuse");
            com.moddingfromamod.reference.CharacterLinks.recordMesh("Puffo", store.root(), "pf_000001", "puffo");
            MeshMaker.Reused r = MeshMaker.reuseFrom(store, "Puffo", "puffo_2").orElseThrow();
            assertEquals("pf_000001", r.entry().mesh(), "the second wish reuses the mesh");
            assertEquals("puffo_2", r.entry().species());
            assertEquals(2, r.answer().getAsJsonArray("parts").size());
            assertTrue(MeshMaker.reuseFrom(new MeshStore(tmp.resolve("other-world")), "Puffo", "p").isEmpty(),
                    "another world's store does not hold it");
            assertTrue(com.moddingfromamod.reference.CharacterLinks.forget("Puffo").isPresent());
            assertTrue(MeshMaker.reuseFrom(store, "Puffo", "puffo_3").isEmpty(), "forgotten: a new mesh is made");
            assertEquals("pf_000001", store.forSpecies("puffo").orElseThrow().mesh(),
                    "the creatures already made keep their mesh");
            assertEquals("pf_000001", store.forSpecies("puffo_2").orElseThrow().mesh());
            assertTrue(store.has("pf_000001"), "and its files");
        } finally {
            com.moddingfromamod.reference.ReferenceResearcher.cacheDir(before);
        }
    }

    @Test
    void aStoreFromBeforeTheUseRecordStillOffersEveryMeshAtItsFirstStart(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        add(store, tmp, "aa_000001", "aa");
        add(store, tmp, "bb_000002", "bb");
        Files.delete(store.root().resolve("used.txt"));     // as a world made before the record
        MeshStore.Bundles b = store.buildBundles(TWO, MeshStore.today(), true);
        assertEquals(2, b.offered(), "the first joiner after the upgrade gets every mesh as before");
        assertTrue(Files.exists(store.root().resolve("used.txt")), "seeded once; the window runs from today");
        assertEquals(0, store.buildBundles(TWO, MeshStore.today() + 31, true).offered(),
                "and a month on, only what was used since is offered");
    }

    @Test
    void aMeshWithNoJ3PiecesLoadsAtRuntimeAndIsNeverBundled(@TempDir Path tmp) throws IOException {
        MeshStore store = new MeshStore(tmp.resolve("moddy-meshes"));
        add(store, tmp, "aa_000001", "aa");
        add(store, tmp, "bb_000002", "bb");
        MeshStore.deleteTree(store.dir("bb_000002").resolve("j3"));
        assertEquals(com.moddingfromamod.pack.BundlePolicy.Need.RUNTIME, MeshBundles.need(store.dir("bb_000002")));
        MeshStore.Bundles b = store.buildBundles(TWO, MeshStore.today(), true);
        assertEquals(1, b.offered());
        assertEquals(List.of("aa_000001"), b.bundles().get(0).bundle().ids());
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
