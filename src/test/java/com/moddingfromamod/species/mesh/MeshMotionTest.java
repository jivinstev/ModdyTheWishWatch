package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The motion check in the server's own process ({@code species/mesh/rig/RigEval.run}; it was a second JVM with a
 * swapped-in {@code CreatureSculpt}): the unnamed fox's sent sculpt, as the job's motion step had it. The game keeps it,
 * it moves right, and its frames are the ones the job's run recorded ({@code creature_fox.zip}'s {@code rig.json}),
 * which the limb axes and clips are read from.
 */
class MeshMotionTest {

    @Test
    void theFoxMovesAsTheJobsRunSaid(@TempDir Path tmp) throws Exception {
        Path d = MeshCreatureTest.unzip(Files.createDirectories(tmp.resolve("in")));
        Path rig = tmp.resolve("rig");
        Files.createDirectories(rig);
        Path manifest = rig.resolve("manifest.json");
        Files.writeString(manifest, MeshJob.motionManifest("fox_hq1", d.resolve("sent4.json")).toString());
        Map<String, Object> summary = com.moddingfromamod.species.mesh.rig.RigEval.run(manifest, rig);
        Map<String, Object> v = MeshJob.verdict(summary);
        assertEquals("1/1", v.get("game_keeps_it"), "the game keeps it: " + v);
        assertEquals("1/1", v.get("moves_right"), "it moves right: " + v);
        Path frames = rig.resolve("out").resolve("ingame__mesh__fox_hq1.json");
        assertTrue(Files.isRegularFile(frames));
        JsonObject got = JsonParser.parseString(Files.readString(frames)).getAsJsonObject();
        JsonObject want = JsonParser.parseString(Files.readString(d.resolve("rig.json"))).getAsJsonObject();
        MeshPacksTest.sameJsonNear(want.get("frames"), got.get("frames"), "frames", 1e-4);
    }
}
