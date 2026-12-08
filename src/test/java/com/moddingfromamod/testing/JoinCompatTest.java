package com.moddingfromamod.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The pure half of the join-compatibility gate ({@link JoinCompat}; the game half is {@code net/JoinCompatGameTest}):
 * the committed list is well formed and says what a stock client needs, and the comparison fails both directions
 * with a message that says why.
 */
class JoinCompatTest {

    private static final List<String> COMMITTED = JoinCompat.lines(JoinCompat.COMMITTED);

    @Test
    @DisplayName("the committed list is sorted, well formed, and has nothing that refuses a stock client")
    void theCommittedListIsWellFormed() {
        assertEquals(List.of(), JoinCompat.malformed(COMMITTED), "a line no reader accepts");
        List<String> asWritten = JoinCompat.COMMITTED.lines().map(String::strip).filter(l -> !l.isEmpty()).toList();
        assertEquals(COMMITTED, asWritten, "keep JoinCompat.COMMITTED sorted, one line each, so an edit reads as a diff");
        for (String l : COMMITTED) {
            String k = JoinCompat.kind(l);
            assertFalse(l.endsWith(" REQUIRED"), "a required channel refuses every stock client: " + l);
            assertFalse(List.of("featureflag", "modstoml", "datapackregistry").contains(k),
                    "this refuses every stock client: " + l);
            assertFalse(l.endsWith(" mandatory"), "a mandatory data map refuses every stock client: " + l);
        }
    }

    @Test
    @DisplayName("the same list compares clean")
    void sameIsClean() {
        assertEquals(List.of(), JoinCompat.compare(COMMITTED, COMMITTED));
    }

    @Test
    @DisplayName("an entry added and an entry removed both fail, each saying which side cannot join and who decides")
    void bothDirectionsFail() {
        List<String> added = new ArrayList<>(COMMITTED);
        added.add("registry minecraft:item moddingfromamod:new_thing");
        List<JoinCompat.Finding> f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", added)));
        assertEquals(1, f.size());
        assertEquals(JoinCompat.Change.ADDED, f.get(0).change());
        assertTrue(f.get(0).breaksJoin());
        String report = JoinCompat.report(f);
        assertTrue(report.contains("moddingfromamod:new_thing"), report);
        assertTrue(report.contains("a friend on an older Moddy does not"), report);
        assertTrue(report.contains("owner's decision"), report);

        List<String> removed = new ArrayList<>(COMMITTED);
        removed.remove("registry minecraft:item moddingfromamod:example_gem");
        f = JoinCompat.compare(COMMITTED, removed);
        assertEquals(1, f.size());
        assertEquals(JoinCompat.Change.REMOVED, f.get(0).change());
        assertTrue(f.get(0).breaksJoin());
        assertTrue(JoinCompat.report(f).contains("a friend on this build does not"), JoinCompat.report(f));
    }

    @Test
    @DisplayName("a changed block property and our own entity data both break a join")
    void blockStatesAndEntityData() {
        List<String> now = new ArrayList<>(COMMITTED);
        now.remove("blockstate moddingfromamod:paint_panel facing=north|south|west|east");
        now.add("blockstate moddingfromamod:paint_panel facing=north|south|west|east");
        now.add("blockstate moddingfromamod:paint_panel lit=true|false");
        now.add("entitydata moddingfromamod:wish_mob +1 int");
        List<JoinCompat.Finding> f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", now)));
        assertEquals(2, f.size(), f.toString());
        assertTrue(f.stream().allMatch(JoinCompat.Finding::breaksJoin));
        assertTrue(JoinCompat.report(f).contains("wrong blocks"), JoinCompat.report(f));
    }

    @Test
    @DisplayName("a channel made required, or one whose version changes, breaks a join; a new optional one does not")
    void channels() {
        String presence = "channel play moddingfromamod:present/{version} version=1 flow=clientbound optional";
        assertTrue(COMMITTED.contains(presence), "the committed list names the presence channel as written here");

        List<String> required = new ArrayList<>(COMMITTED);
        required.set(required.indexOf(presence), presence.replace(" optional", " REQUIRED"));
        List<JoinCompat.Finding> f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", required)));
        assertEquals(1, f.size(), f.toString());
        assertEquals(JoinCompat.Change.CHANGED, f.get(0).change());
        assertTrue(f.get(0).breaksJoin());
        assertTrue(JoinCompat.report(f).contains("registrar.optional()"), JoinCompat.report(f));

        List<String> bumped = new ArrayList<>(COMMITTED);
        bumped.set(bumped.indexOf(presence), presence.replace("version=1", "version=2"));
        f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", bumped)));
        assertEquals(JoinCompat.Change.CHANGED, f.get(0).change());
        assertTrue(f.get(0).breaksJoin());
        assertTrue(JoinCompat.report(f).contains("version and direction"), JoinCompat.report(f));

        List<String> newRequired = new ArrayList<>(COMMITTED);
        newRequired.add("channel play moddingfromamod:new version=1 flow=clientbound REQUIRED");
        f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", newRequired)));
        assertTrue(f.get(0).breaksJoin(), "a new REQUIRED channel refuses everyone without it");

        List<String> newOptional = new ArrayList<>(COMMITTED);
        newOptional.add("channel play moddingfromamod:new version=1 flow=clientbound optional");
        f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", newOptional)));
        assertEquals(1, f.size());
        assertFalse(f.get(0).breaksJoin(), "an optional channel the other side lacks is dropped");
        assertTrue(JoinCompat.report(f).contains("Record it"), "it still fails, asking for the line: "
                + JoinCompat.report(f));
    }

    @Test
    @DisplayName("feature flags, enum extensions, mandatory data maps and synced datapack registries break a join")
    void stockClientRefusers() {
        for (String l : List.of("featureflag moddingfromamod:wish_flag",
                "modstoml enumExtensions=META-INF/enumextensions.json",
                "datamap minecraft:item moddingfromamod:power mandatory",
                "datapackregistry moddingfromamod:spells")) {
            List<String> now = new ArrayList<>(COMMITTED);
            now.add(l);
            List<JoinCompat.Finding> f = JoinCompat.compare(COMMITTED, JoinCompat.lines(String.join("\n", now)));
            assertEquals(1, f.size(), l);
            assertTrue(f.get(0).breaksJoin(), l);
            assertTrue(JoinCompat.report(f).contains("stock client"), JoinCompat.report(f));
        }
    }

    /**
     * Synced data a mixin adds to a VANILLA entity breaks a join exactly as our own entity's does, and the game half
     * reads only our entity types (it cannot tell a mixin's accessor from vanilla's). So no mixin defines synced data.
     */
    @Test
    @DisplayName("no mixin adds synced entity data to a vanilla entity")
    void noMixinDefinesSyncedData() throws IOException {
        List<String> hits = new ArrayList<>();
        try (Stream<Path> files = SourceRoots.walk(Path.of("src/main/java/com/moddingfromamod"))) {
            for (Path p : files.filter(p -> p.toString().endsWith(".java"))
                    .filter(p -> p.toString().replace('\\', '/').contains("/mixin/")).sorted().toList()) {
                String text = Files.readString(p, StandardCharsets.UTF_8);
                if (text.contains("defineId(") || text.contains("defineSynchedData")) {
                    hits.add(p.toString());
                }
            }
        }
        assertEquals(List.of(), hits, "a mixin that adds synced entity data to a vanilla entity numbers it differently "
                + "on another Moddy release, and a friend on it is disconnected when that entity's data arrives. Keep "
                + "synced data on Moddy's own entity types, where JoinCompatGameTest reads it.");
    }
}
