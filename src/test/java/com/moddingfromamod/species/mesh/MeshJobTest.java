package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** How a server runs the generation job: on only when asked, never a key, no residue (docs/MESH_CREATURES.md). */
class MeshJobTest {

    @TempDir
    Path tmp;

    private Path touch(String rel) throws IOException {
        Path p = tmp.resolve(rel);
        Files.createDirectories(p.getParent());
        Files.writeString(p, "x");
        return p;
    }

    @Test
    void detailedCreaturesAreOnOnlyWhenTheServerSaysSo() {
        System.clearProperty("moddingfromamod.hqmesh");
        assertTrue(!MeshJob.enabled(), "unset, with the Magician off: every creature is fast");
        System.setProperty("moddingfromamod.hqmesh", "on");
        try {
            assertTrue(MeshJob.enabled());
        } finally {
            System.clearProperty("moddingfromamod.hqmesh");
        }
    }

    /** auto: on only with the Magician on and a Muse model on its subscription; on and off are the operator's. */
    @Test
    void autoFollowsTheMagiciansMusePicks() {
        var museSub = new com.moddingfromamod.config.MagicianPicks("muse-wonder-1.0", "subscription", "muse-ember-1.0",
                "subscription");
        var emberOnly = new com.moddingfromamod.config.MagicianPicks("opus-5.5", "subscription", "muse-ember-1.0",
                "subscription");
        var museKeys = new com.moddingfromamod.config.MagicianPicks("muse-wonder-1.0", "api", "muse-ember-1.0", "api");
        var claude = new com.moddingfromamod.config.MagicianPicks("opus-5.5", "subscription", "haiku-5.5",
                "subscription");
        assertTrue(MeshJob.decide("", true, museSub), "Muse Code subscription, Magician on");
        assertTrue(MeshJob.decide("auto", true, emberOnly), "the helper on Muse Code is enough");
        assertTrue(!MeshJob.decide("", false, museSub), "the Magician off: nothing starts");
        assertTrue(!MeshJob.decide("", true, museKeys), "never on a key");
        assertTrue(!MeshJob.decide("", true, claude), "no Muse model picked");
        assertTrue(!MeshJob.decide("off", true, museSub), "an operator's off");
        assertTrue(MeshJob.decide("on", false, claude), "an operator's on");
    }

    @Test
    void theJobIsToldWhoTheCreatureIs() {
        assertEquals("Bramblewing (turn him into a detailed one)",
                MeshJob.subject("turn him into a detailed one", "Bramblewing"), "a change says \"him\": add the name");
        assertEquals("a detailed bramblewing", MeshJob.subject("a detailed bramblewing", "Bramblewing"));
        assertEquals("Bramblewing", MeshJob.subject(" ", "Bramblewing"));
        assertEquals("a detailed wolf", MeshJob.subject("a detailed wolf", ""));
    }

    @Test
    void theJobNeverSeesAnApiKey() {
        Map<String, String> env = new HashMap<>(Map.of("MUSE_API_KEY", "k", "META_API_KEY", "k", "PATH", "/bin"));
        MeshPipeline.noKeys(env);
        assertEquals(Map.of("PATH", "/bin"), env);
    }

    @Test
    void theLogSaysWhereAJobsTimeWent() {
        // the shape the job writes (times.json, MeshPipeline as hqmesh.py did): steps in the order they ran, and its own notes in detail
        String times = """
                {"id": "fox_1", "wish": "a really detailed fox", "steps": {"picture": 30.2, "mesh_session": 42.0,
                 "triangles": 19.1}, "detail": {"picture_lane": "wiki", "picture_ready_s": 11.5,
                 "image_generation_s": 12.0, "describe": {"legs": 4}, "triangles": 4200, "asset_generation_s": null},
                 "ok": true, "total_s": 92.4}""";
        String line = MeshJob.stepTimes(times);
        assertEquals("picture 30.2 s, mesh_session 42.0 s, triangles 19.1 s, total 92.4 s "
                + "(within: picture_ready_s 11.5 s, image_generation_s 12.0 s)", line);
        assertTrue(!line.contains("fox"), "never the wish's words: " + line);
        assertEquals("picture 3.0 s", MeshJob.stepTimes("{\"steps\": {\"picture\": 3.0}, \"error\": \"x\"}"),
                "a job that failed still says how far it got");
        assertEquals("", MeshJob.stepTimes("half a fi"));
        assertEquals("", MeshJob.stepTimes("{}"));
    }

    @Test
    void productionMakesNoQuotaChecks() {
        //: quota checks are for dev tuning sessions; each one is a Muse call in a child's wait
        System.clearProperty("moddingfromamod.hqmesh.quotaStop");
        assertEquals(null, MeshJob.quotaStop(), "a server never asks for quota checks");
        System.setProperty("moddingfromamod.hqmesh.quotaStop", "60");
        try {
            assertEquals(60, MeshJob.quotaStop(), "a dev run may ask for them");
        } finally {
            System.clearProperty("moddingfromamod.hqmesh.quotaStop");
        }
    }

    @Test
    void aFinishedJobLeavesNothingBehind() throws IOException {
        Path jobs = tmp.resolve("jobs");
        Path sessions = tmp.resolve("sessions");
        touch("jobs/wolf_1/work/HQ-wolf_1/mesh.glb");
        touch("jobs/wolf_1/times.json");
        touch("jobs/wolf_1.log");
        touch("jobs/wolf_1.progress.jsonl");
        touch("sessions/wolf_1/generated_models/a/mesh.glb");
        touch("jobs/fox_2.log");                                  // another job's: untouched
        MeshJob.cleanUp(jobs, sessions, "wolf_1", true);
        try (var s = Files.list(jobs)) {
            assertEquals(List.of(jobs.resolve("fox_2.log")), s.toList());
        }
        assertTrue(!Files.exists(sessions.resolve("wolf_1")), "the Muse workspace goes too");
    }

    @Test
    void aFailedJobKeepsOnlyItsLogAndTimes() throws IOException {
        Path jobs = tmp.resolve("jobs");
        Path sessions = tmp.resolve("sessions");
        touch("jobs/wolf_1/work/HQ-wolf_1/mesh.glb");
        Files.writeString(touch("jobs/wolf_1/times.json"), "{\"ok\":false,\"steps\":{\"fit\":2.1}}");
        touch("jobs/wolf_1.log");
        touch("sessions/wolf_1/x.png");
        MeshJob.cleanUp(jobs, sessions, "wolf_1", false);
        assertTrue(!Files.exists(jobs.resolve("wolf_1")) && !Files.exists(sessions.resolve("wolf_1")));
        assertTrue(Files.exists(jobs.resolve("wolf_1.log")));
        assertEquals("fit 2.1 s", MeshJob.stepTimes(Files.readString(jobs.resolve("wolf_1.times.json"))));
    }

    @Test
    void theStartSweepTakesEveryFolderAndOnlyOldLogs() throws IOException {
        Path jobs = tmp.resolve("jobs");
        Path sessions = tmp.resolve("sessions");
        touch("jobs/old_job/work/mesh.glb");                      // a killed job's output: goes, whatever its age
        Path fresh = touch("jobs/fresh.log");
        Path old = touch("jobs/old.log");
        touch("sessions/old_job/ref.png");
        long now = System.currentTimeMillis();
        Files.setLastModifiedTime(old, java.nio.file.attribute.FileTime.fromMillis(now - MeshJob.KEEP_FAILED.toMillis() - 1000));
        assertEquals(3, MeshJob.sweep(jobs, sessions, now));
        try (var s = Files.list(jobs)) {
            assertEquals(List.of(fresh), s.toList());
        }
    }

    /** The bar names the creature as the job's who_of does, so the server's own step reads like the job's. */
    @Test
    void theServerStepNamesTheCreatureAsTheJobDoes() {
        assertEquals("really detailed fox", MeshJob.who("make me a really detailed fox", null));
        assertEquals("dragon", MeshJob.who("Please make me a dragon", ""));
        assertEquals("Mister Toad of Toad Hall", MeshJob.who("a really detailed Toad", "Mister Toad of Toad Hall"));
        assertEquals("Bringing your wolf into Minecraft...", MeshJob.serverStepWords("give me the wolf", null));
    }
}
