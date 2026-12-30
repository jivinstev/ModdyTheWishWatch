package com.moddingfromamod.reference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

import com.moddingfromamod.safety.SafetyVerdict;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Gate A: everything kept about a named character is linked as it is written, and forgetting the character deletes
 * exactly that (docs/MESH_CREATURES.md, "Reuse and forget"). Each thing is written by its REAL writer (the facts by
 * {@link ReferenceResearcher}'s cache, the description by {@link WishBriefs}, the picture by
 * {@link CharacterLinks#keepPicture}, the mesh link by {@link CharacterLinks#recordMesh}); no model is called.
 */
class CharacterLinksTest {

    @TempDir
    Path cache;
    @TempDir
    Path world;

    @BeforeEach
    void setUp() {
        ReferenceResearcher.cacheDir(cache);
    }

    @AfterEach
    void reset() {
        WishBriefs.sourcesForTest(null);
        WishBriefs.clearForTest();
        CharacterResolver.clear();
        ReferenceResearcher.quiesceForTest();
    }

    /** Make Puffo as a wish would: facts, a checked description, a classification, a picture, a mesh. */
    private void makePuffo(Path store) throws IOException {
        ReferenceResearcher.writeCacheForTest(ReferenceResearcher.key("Puffo"), WishBriefTest.PUFFO);
        var r = WishBriefTest.make(WishBrief.Mode.DESCRIPTIVE, WishBriefTest.stub(SubjectKind.CHARACTER,
                WishBriefTest.CLEAN_LOOK, SafetyVerdict.fine(SafetyVerdict.Provenance.HAIKU)));
        assertEquals("OK", r.outcome(), r.why());
        CharacterResolver.putForTest("make me a really detailed Puffo",
                Optional.of(new CharacterResolver.Resolved("Puffo", SubjectKind.CHARACTER)));
        Path pic = world.resolve("found.png");
        Files.write(pic, new byte[] {1, 2, 3});
        CharacterLinks.keepPicture("Puffo", pic);
        CharacterLinks.recordMesh("Puffo", store, "puffo_abc123", "puffo");
    }

    private List<String> cacheFiles() throws IOException {
        try (Stream<Path> s = Files.walk(cache)) {
            return s.filter(Files::isRegularFile).map(p -> cache.relativize(p).toString().replace('\\', '/'))
                    .sorted().toList();
        }
    }

    @Test
    void everythingKeptAboutACharacterIsLinkedAsItIsWritten() throws IOException {
        Path store = world.resolve("moddy-meshes");
        makePuffo(store);
        CharacterLinks.Link link = CharacterLinks.read("puffo").orElseThrow();
        assertEquals("Puffo", link.shown());
        assertEquals(List.of("puffo.json", "briefs/descriptive-puffo.txt", "pictures/puffo.png"), link.files(),
                "the facts, the checked description and the picture, by the paths their writers wrote");
        assertEquals("puffo_abc123", CharacterLinks.meshFor("Puffo", store).orElseThrow().mesh(),
                "a later wish in this world may reuse the mesh");
        assertTrue(CharacterLinks.meshFor("Puffo", world.resolve("other-world")).isEmpty(),
                "...and only in this world: another world's store does not hold it");
        assertTrue(CharacterLinks.pictureFor("Puffo").isPresent());
        assertEquals(Optional.of("Puffo"), CharacterResolver.classifiedAs("make me a really detailed Puffo"));
    }

    @Test
    void forgettingACharacterLeavesNothingOfItInTheCaches() throws IOException {
        Path store = world.resolve("moddy-meshes");
        makePuffo(store);
        // a stranger: another character's kept things must survive Puffo's forget
        ReferenceResearcher.writeCacheForTest(ReferenceResearcher.key("Spikor"), WishBriefTest.PUFFO);
        CharacterLinks.recordMesh("Spikor", store, "spikor_000001", "spikor");
        CharacterResolver.putForTest("make me Spikor",
                Optional.of(new CharacterResolver.Resolved("Spikor", SubjectKind.CHARACTER)));

        CharacterLinks.Forgotten f = CharacterLinks.forget("puffo").orElseThrow();
        assertEquals("Puffo", f.shown());
        assertEquals(3, f.files(), "facts, description and picture deleted");
        assertEquals(1, f.classifications());
        assertEquals(1, f.meshLinks());

        assertEquals(List.of("links/spikor.json", "spikor.json"), cacheFiles(),
                "nothing of Puffo is left in the cache, and Spikor's things are untouched");
        assertTrue(CharacterLinks.read("puffo").isEmpty());
        assertTrue(CharacterLinks.meshFor("Puffo", store).isEmpty(), "the next wish makes a new mesh");
        assertTrue(CharacterLinks.pictureFor("Puffo").isEmpty(), "...and searches for its picture again");
        assertTrue(ReferenceResearcher.cachedOnly("Puffo") == null, "...and looks its facts up again");
        assertTrue(WishBriefs.readCache(WishBrief.Mode.DESCRIPTIVE, "Puffo").isEmpty(), "...and describes it again");
        assertTrue(CharacterResolver.classifiedAs("make me a really detailed Puffo").isEmpty(),
                "...and classifies the name again");
        assertEquals(Optional.of("Spikor"), CharacterResolver.classifiedAs("make me Spikor"));
        assertEquals("spikor_000001", CharacterLinks.meshFor("Spikor", store).orElseThrow().mesh());
        assertTrue(CharacterLinks.forget("Puffo").isEmpty(), "a second forget finds nothing");
    }

    @Test
    void aForgetNeverDeletesOutsideTheCacheNorAMesh() throws IOException {
        Path outside = world.resolve("precious.txt");
        Files.writeString(outside, "keep");
        CharacterLinks.Link hostile = new CharacterLinks.Link("X", "x",
                List.of("../" + world.getFileName() + "/precious.txt", outside.toString(), "x.json"),
                List.of(new CharacterLinks.Mesh(world.toString(), "x_1", "x")));
        List<Path> del = CharacterLinks.toDelete(hostile, cache);
        assertEquals(List.of(cache.resolve("x.json").toAbsolutePath().normalize(),
                cache.resolve("links/x.json").toAbsolutePath().normalize()), del,
                "only files inside the cache: no path that leaves it, and never a mesh's files");
        assertTrue(Files.exists(outside));
    }

    @Test
    void aLinkThisVersionCannotReadIsRefusedNotHalfRead() {
        assertTrue(CharacterLinks.Link.fromJson("{\"v\":2,\"character\":\"A\"}").isEmpty());
        assertTrue(CharacterLinks.Link.fromJson("not json").isEmpty());
        CharacterLinks.Link l = new CharacterLinks.Link("Puffo", "puffo", List.of("puffo.json"),
                List.of(new CharacterLinks.Mesh("/w", "puffo_1", "puffo")));
        assertEquals(Optional.of(l), CharacterLinks.Link.fromJson(l.toJson()));
    }

    @Test
    void oneReusableMeshPerWorldTheNewest() throws IOException {
        Path store = world.resolve("moddy-meshes");
        CharacterLinks.recordMesh("Puffo", store, "puffo_000001", "puffo");
        CharacterLinks.recordMesh("Puffo", store, "puffo_000002", "puffo_2");
        CharacterLinks.recordMesh("Puffo", world.resolve("b"), "puffo_000003", "puffo");
        assertEquals("puffo_000002", CharacterLinks.meshFor("Puffo", store).orElseThrow().mesh());
        assertEquals(2, CharacterLinks.read("puffo").orElseThrow().meshes().size());
        assertFalse(CharacterLinks.all().isEmpty());
    }
}
