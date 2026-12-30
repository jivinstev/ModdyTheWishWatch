package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * {@link MeshPipeline}, the generation job in Java: the steps in the prototype's order, its files, its
 * {@code times.json} and progress lines, its failures said as the prototype said them, and an ended job ending. No model
 * is called: the Muse session is a fake that "makes" a generic creature's mesh (the robed figure of
 * {@code parts_creatures.zip}) and the describe call answers that creature's recorded {@code describe.json}.
 */
class MeshPipelineTest {

    @TempDir
    Path tmp;

    /** A fake mesh session: writes the GLB, a reference image and a few events, and records how it was asked. */
    final class FakeSession implements MeshPipeline.Session {
        final List<List<String>> calls = new ArrayList<>();
        final List<Map<String, String>> envs = new ArrayList<>();
        final List<String> prompts = new ArrayList<>();
        boolean makeGlb = true;
        boolean block;

        @Override
        public boolean run(List<String> argv, Path dir, Map<String, String> env, Path out, Path err, long timeoutMs,
                           MeshPipeline.Cancel cancel) throws IOException, InterruptedException {
            calls.add(argv);
            envs.add(env);
            prompts.add(Files.readString(dir.resolve("prompt.txt")));
            if (block) {
                while (true) {
                    Thread.sleep(50);                 // interrupted by the cancel
                }
            }
            long now = System.currentTimeMillis() * 1000;
            Files.writeString(out, String.join("\n",
                    "{\"payload_type\":\"tool.call\",\"recorded_at\":" + (now + 2_000_000)
                            + ",\"payload\":{\"call_id\":\"c1\",\"tool_name\":\"image_generation\"}}",
                    "{\"payload_type\":\"tool.result\",\"recorded_at\":" + (now + 14_000_000)
                            + ",\"payload\":{\"call_id\":\"c1\",\"correlation_facts\":{\"outcome\":\"ok\"}}}",
                    "{\"payload_type\":\"tool.call\",\"recorded_at\":" + (now + 15_000_000)
                            + ",\"payload\":{\"call_id\":\"c2\",\"correlation_facts\":{\"tool_name\":\"asset_generation\"}}}",
                    "{\"payload_type\":\"tool.result\",\"recorded_at\":" + (now + 40_000_000)
                            + ",\"payload\":{\"call_id\":\"c2\"}}",
                    "{\"payload_type\":\"run.usage\",\"payload\":{\"allowance\":{\"window\":{\"used_percent\":12}}}}",
                    ""));
            Files.writeString(err, "the session's own last words");
            if (makeGlb) {
                Path m = dir.resolve("generated_models").resolve("job1");
                Files.createDirectories(m);
                Files.copy(creature().resolve("mesh_main.glb"), m.resolve("mesh.glb"));
                Path i = dir.resolve("generated_images");
                Files.createDirectories(i);
                Files.write(i.resolve("ref_0.png"), new byte[] {7});
            }
            return true;
        }
    }

    private Path creature;

    private Path creature() throws IOException {
        if (creature == null) {
            creature = MeshPartsTest.unzip(tmp.resolve("fixture"), "robed");
        }
        return creature;
    }

    private MeshPartsTest.Recorder describer() throws IOException {
        return new MeshPartsTest.Recorder(JsonParser.parseString(Files.readString(creature().resolve("describe.json")))
                .getAsJsonObject());
    }

    /** A picture race with no clean picture (as for a plain "wolf" the lookup calls a character). */
    static final MeshPipeline.Picture NO_PICTURE = new MeshPipeline.Picture() {
        @Override
        public JsonObject find(String name, Path job, MeshPipeline.Cancel cancel) {
            return new JsonObject();
        }

        @Override
        public String failure(JsonObject rec, String name) {
            return "picture: no clean picture of '" + name + "' (lanes: {})";
        }
    };

    private MeshPipeline.Options opt(Integer quotaStop) {
        return new MeshPipeline.Options("muse-ember-1.0", tmp.resolve("sessions"), quotaStop, 60_000, false);
    }

    private static final MeshPipeline.Quota NO_QUOTA = () -> {
        throw new AssertionError("a server makes no quota call");
    };

    @Test
    void anUnnamedCreatureIsMadeStepByStepAsThePrototypeMadeIt() throws IOException {
        FakeSession session = new FakeSession();
        MeshPartsTest.Recorder desc = describer();
        Path prog = tmp.resolve("p.progress.jsonl");
        List<String> log = new ArrayList<>();
        JsonObject t = MeshPipeline.job("a fluffy blue owl", null, tmp.resolve("jobs"), "owl_1", prog,
                new MeshPipeline.Tools(session, desc, NO_PICTURE, NO_QUOTA), opt(null), new MeshPipeline.Cancel(),
                log::add);
        assertTrue(t.get("ok").getAsBoolean(), t.toString());
        assertEquals(List.of("mesh_session", "one_character", "fit", "parts", "game_steps", "rig"),
                List.copyOf(t.getAsJsonObject("steps").keySet()), "the locked order, and no picture for a wish's words");
        assertTrue(t.get("window_pct_before").isJsonNull() && t.get("window_pct_after").isJsonNull(),
                "no quota on a server");
        Path out = tmp.resolve("jobs/owl_1");
        Path d = out.resolve("work/HQ-owl_1");
        for (String f : List.of("mesh.glb", "reference.png", "mesh_main.glb", "clean.json", "main.sculpt.json",
                "main.json", "describe.json", "seg.json", "seg.sculpt.json", "seg2.json", "seg2.sculpt.json",
                "final4.json", "rest4.json", "sculpt4.json", "rig_sent4.json", "sent4.json")) {
            assertTrue(Files.isRegularFile(d.resolve(f)), "work/HQ-owl_1/" + f);
        }
        assertEquals(Files.readString(d.resolve("sent4.json")), Files.readString(out.resolve("owl_1_sculpt.json")));
        assertEquals(Files.readString(d.resolve("final4.json")), Files.readString(d.resolve("rest4.json")));
        JsonObject times = JsonParser.parseString(Files.readString(out.resolve("times.json"))).getAsJsonObject();
        assertEquals(t, times);
        JsonObject det = times.getAsJsonObject("detail");
        assertEquals(12.0, det.get("image_generation_s").getAsDouble(), "from the session's own events");
        assertEquals(14.0, det.get("image_generation_done_at").getAsDouble(), 1.01);
        assertEquals(25.0, det.get("asset_generation_s").getAsDouble());
        assertEquals(12, det.get("mesh_session_window_pct").getAsInt());
        assertEquals(3, det.getAsJsonArray("pieces").size());
        for (String k : List.of("parts_describe_s", "parts_geometry_s", "plan", "parts", "describe", "rig_log",
                "dropped_sticks", "boxes")) {
            assertTrue(det.has(k), k);
        }
        assertEquals(JsonParser.parseString(Files.readString(out.resolve("owl_1_sculpt.json"))).getAsJsonObject()
                .getAsJsonArray("parts").size(), det.get("boxes").getAsInt());
        assertEquals("a fluffy blue owl", desc.who, "Ember describes it from the wish's words");
        assertEquals(d.resolve("reference.png"), desc.img, "... and the session's reference picture");

        // the session: mesh24's words prompt and settings, the 3D plugin on, its workspace outside the repository
        assertEquals(1, session.calls.size());
        List<String> argv = session.calls.get(0);
        assertEquals(List.of("exec", "--json", "--trust-workspace", "--workspace",
                tmp.resolve("sessions/owl_1").toAbsolutePath().toString(), "--model", "muse-ember-1.0",
                "--reasoning-effort", "low", "--disable-reminders", "--prompt-file", "prompt.txt"),
                argv.subList(1, argv.size()));
        assertEquals("1", session.envs.get(0).get("MUSE_EXPERIMENTAL_META_3D_GENERATION_PLUGIN"));
        assertTrue(session.prompts.get(0).startsWith("Create a textured 3D model of a creature for my game: a fluffy "
                + "blue owl. Smooth,"), session.prompts.get(0));

        // the bar: one line per step as it starts, the prototype's words and places
        List<String> lines = Files.readAllLines(prog);
        assertEquals(6, lines.size());
        MeshJob.Step first = MeshJob.parse(lines.get(0)).orElseThrow();
        assertEquals(new MeshJob.Step("mesh_session", "Sculpting your fluffy blue owl in 3D...", 0.12), first);
        MeshJob.Step parts = MeshJob.parse(lines.get(3)).orElseThrow();
        assertEquals(new MeshJob.Step("parts", "Finding your fluffy blue owl's head, arms and legs...", 0.64), parts);
        assertTrue(JsonParser.parseString(lines.get(0)).getAsJsonObject().get("at").getAsDouble() > 1.7e9);
        assertTrue(log.get(log.size() - 1).startsWith("{\"id\": \"owl_1\", \"ok\": true"), log.toString());
    }

    @Test
    void aSessionWithNoModelFailsAsThePrototypeSaidIt() throws IOException {
        FakeSession session = new FakeSession();
        session.makeGlb = false;
        JsonObject t = MeshPipeline.job("a wolf", null, tmp.resolve("jobs"), "wolf_1", null,
                new MeshPipeline.Tools(session, describer(), NO_PICTURE, NO_QUOTA), opt(null),
                new MeshPipeline.Cancel(), s -> { });
        assertFalse(t.get("ok").getAsBoolean());
        assertEquals("mesh: no GLB: the session's own last words", t.get("error").getAsString());
        assertEquals(List.of("mesh_session"), List.copyOf(t.getAsJsonObject("steps").keySet()));
        JsonObject onDisk = JsonParser.parseString(Files.readString(tmp.resolve("jobs/wolf_1/times.json")))
                .getAsJsonObject();
        assertTrue(MeshJob.stepTimes(onDisk.toString()).startsWith("mesh_session "), "how far it got, on disk");
    }

    @Test
    void aNamedCharacterWithNoCleanPictureIsMadeFromTheWishsWords() throws IOException {
        FakeSession session = new FakeSession();
        JsonObject t = MeshPipeline.job("a detailed wolf", "Wolf", tmp.resolve("jobs"), "wolf_2", null,
                new MeshPipeline.Tools(session, describer(), NO_PICTURE, NO_QUOTA), opt(null),
                new MeshPipeline.Cancel(), s -> { });
        assertTrue(t.get("ok").getAsBoolean(), t.toString());
        assertEquals("picture: no clean picture of 'Wolf' (lanes: {})",
                t.getAsJsonObject("detail").get("picture_fallback").getAsString());
        assertTrue(t.getAsJsonObject("steps").has("picture"));
        assertTrue(session.prompts.get(0).contains("for my game: a detailed wolf."), "the words prompt");
        assertFalse(Files.exists(tmp.resolve("jobs/wolf_2/work/HQ-wolf_2/picture.png")));
    }

    @Test
    void aNamedCharacterIsDrawnFromItsPicture() throws IOException {
        FakeSession session = new FakeSession();
        Path ref = tmp.resolve("ref.png");
        Files.write(ref, new byte[] {9});
        MeshPipeline.Picture found = new MeshPipeline.Picture() {
            @Override
            public JsonObject find(String name, Path job, MeshPipeline.Cancel cancel) {
                JsonObject r = new JsonObject();
                r.addProperty("ref", ref.toString());
                r.addProperty("won", "wiki");
                r.addProperty("picture_s", 11.5);
                return r;
            }

            @Override
            public String failure(JsonObject rec, String name) {
                return null;
            }
        };
        MeshPartsTest.Recorder desc = describer();
        JsonObject t = MeshPipeline.job("make me Reynard", "Reynard", tmp.resolve("jobs"), "reynard_1", null,
                new MeshPipeline.Tools(session, desc, found, NO_QUOTA), opt(null), new MeshPipeline.Cancel(), s -> { });
        assertTrue(t.get("ok").getAsBoolean(), t.toString());
        assertEquals("wiki", t.getAsJsonObject("detail").get("picture_lane").getAsString());
        assertEquals(MeshPipeline.NAMED, session.prompts.get(0));
        assertTrue(Files.exists(tmp.resolve("sessions/reynard_1/ref.png")), "the picture goes to the session");
        assertTrue(Files.exists(tmp.resolve("jobs/reynard_1/work/HQ-reynard_1/picture.png")));
        assertEquals("Reynard", desc.who, "Ember describes the character by its name");
    }

    /**
     * #3227's "done when", on the job: a named character's picture is searched for once and kept, so the second wish
     * skips the search; after the character is forgotten, nothing of it is left and the next wish runs every step again.
     */
    @Test
    void aCharactersPictureIsKeptUntilItIsForgottenThenEveryStepRunsAgain() throws IOException {
        Path before = com.moddingfromamod.reference.ReferenceResearcher.cacheRoot();
        Path cache = tmp.resolve("reference-cache");
        com.moddingfromamod.reference.ReferenceResearcher.cacheDir(cache);
        try {
            AtomicInteger searched = new AtomicInteger();
            Path found = tmp.resolve("found.png");
            Files.write(found, new byte[] {9, 9});
            MeshPipeline.Picture search = new MeshPipeline.Picture() {
                @Override
                public JsonObject find(String name, Path job, MeshPipeline.Cancel cancel) {
                    searched.incrementAndGet();
                    JsonObject r = new JsonObject();
                    r.addProperty("ref", found.toString());
                    r.addProperty("won", "wiki");
                    return r;
                }

                @Override
                public String failure(JsonObject rec, String name) {
                    return null;
                }
            };
            MeshKeptPicture kept = new MeshKeptPicture(search);
            FakeSession session = new FakeSession();
            JsonObject first = MeshPipeline.job("make me Reynard", "Reynard", tmp.resolve("jobs"), "reynard_1", null,
                    new MeshPipeline.Tools(session, describer(), kept, NO_QUOTA), opt(null), new MeshPipeline.Cancel(),
                    s -> { });
            assertTrue(first.get("ok").getAsBoolean(), first.toString());
            assertEquals(1, searched.get());
            assertTrue(com.moddingfromamod.reference.CharacterLinks.pictureFor("Reynard").isPresent(),
                    "the clean picture is kept and linked");

            JsonObject second = MeshPipeline.job("a really detailed Reynard", "Reynard", tmp.resolve("jobs"),
                    "reynard_2", null, new MeshPipeline.Tools(session, describer(), kept, NO_QUOTA), opt(null),
                    new MeshPipeline.Cancel(), s -> { });
            assertTrue(second.get("ok").getAsBoolean(), second.toString());
            assertEquals(1, searched.get(), "the second wish searched for nothing");
            assertEquals(MeshKeptPicture.KEPT, second.getAsJsonObject("detail").get("picture_lane").getAsString());
            assertTrue(Files.exists(tmp.resolve("sessions/reynard_2/ref.png")), "the kept picture goes to the session");

            com.moddingfromamod.reference.CharacterLinks.recordMesh("Reynard", tmp.resolve("store"), "reynard_1",
                    "reynard");
            assertTrue(com.moddingfromamod.reference.CharacterLinks.forget("Reynard").isPresent());
            try (var files = Files.walk(cache)) {
                assertEquals(List.of(), files.filter(Files::isRegularFile).toList(), "nothing of Reynard is left");
            }
            assertTrue(com.moddingfromamod.reference.CharacterLinks.meshFor("Reynard", tmp.resolve("store")).isEmpty(),
                    "no mesh to reuse: the next wish makes one");

            JsonObject third = MeshPipeline.job("make me Reynard", "Reynard", tmp.resolve("jobs"), "reynard_3", null,
                    new MeshPipeline.Tools(session, describer(), kept, NO_QUOTA), opt(null), new MeshPipeline.Cancel(),
                    s -> { });
            assertTrue(third.get("ok").getAsBoolean(), third.toString());
            assertEquals(2, searched.get(), "forgotten: the picture is searched for again");
            assertEquals("wiki", third.getAsJsonObject("detail").get("picture_lane").getAsString());
            assertEquals(first.getAsJsonObject("steps").keySet(), third.getAsJsonObject("steps").keySet(),
                    "every step ran again");
            assertEquals(3, session.calls.size(), "and the mesh was made anew each time");
        } finally {
            com.moddingfromamod.reference.ReferenceResearcher.cacheDir(before);
        }
    }

    @Test
    void aDevRunStopsAtTheQuota() throws IOException {
        FakeSession session = new FakeSession();
        AtomicInteger asked = new AtomicInteger();
        MeshPipeline.Quota q = () -> {
            asked.incrementAndGet();
            return 80;
        };
        JsonObject t = MeshPipeline.job("a wolf", null, tmp.resolve("jobs"), "wolf_3", null,
                new MeshPipeline.Tools(session, describer(), NO_PICTURE, q), opt(75), new MeshPipeline.Cancel(),
                s -> { });
        assertFalse(t.get("ok").getAsBoolean());
        assertEquals("5-hour window 80% >= 75%: not started", t.get("error").getAsString());
        assertEquals(0, session.calls.size(), "no Muse session past the stop");
        assertEquals(80, t.get("window_pct_before").getAsInt());
        assertEquals(3, asked.get(), "before, at the guard, after");
    }

    @Test
    void anEndedJobStopsAndSaysSo() throws Exception {
        FakeSession session = new FakeSession();
        session.block = true;
        MeshPipeline.Cancel cancel = new MeshPipeline.Cancel();
        JsonObject[] got = new JsonObject[1];
        MeshPipeline.Tools tools = new MeshPipeline.Tools(session, describer(), NO_PICTURE, NO_QUOTA);
        Thread th = new Thread(() -> {
            try {
                got[0] = MeshPipeline.job("a wolf", null, tmp.resolve("jobs"), "wolf_4", null, tools, opt(null), cancel,
                        s -> { });
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });
        th.start();
        while (session.calls.isEmpty()) {
            Thread.sleep(10);
        }
        cancel.cancel();
        th.join(10_000);
        assertFalse(th.isAlive(), "the job ends at once");
        assertNotNull(got[0]);
        assertEquals("stopped: the wish ended", got[0].get("error").getAsString());
        assertTrue(Files.exists(tmp.resolve("jobs/wolf_4/times.json")), "its times still written");
    }

    @Test
    void aRealProcessIsKilledWhenTheJobEnds() throws Exception {
        MeshPipeline.Cancel cancel = new MeshPipeline.Cancel();
        Path out = tmp.resolve("o.txt");
        Thread th = new Thread(() -> {
            try {
                MeshPipeline.processSession().run(List.of("sleep", "30"), tmp, Map.of(), out, tmp.resolve("e.txt"),
                        60_000, cancel);
            } catch (IOException | InterruptedException e) {
                // ended
            }
        });
        long t0 = System.nanoTime();
        th.start();
        Thread.sleep(300);
        cancel.cancel();
        th.join(10_000);
        assertFalse(th.isAlive());
        assertTrue((System.nanoTime() - t0) / 1e9 < 10, "not the process's 30 s");
    }

    @Test
    void aTimedOutSessionSaysSo() throws IOException {
        MeshPipeline.Session slow = (argv, dir, env, out, err, timeoutMs, cancel) -> false;
        JsonObject t = MeshPipeline.job("a wolf", null, tmp.resolve("jobs"), "wolf_5", null,
                new MeshPipeline.Tools(slow, describer(), NO_PICTURE, NO_QUOTA), opt(null),
                new MeshPipeline.Cancel(), s -> { });
        assertEquals("mesh: the Muse Code session timed out", t.get("error").getAsString());
    }

    @Test
    void aWorkspaceInsideARepositoryIsRefused() throws IOException {
        Path repo = tmp.resolve("repo");
        Files.createDirectories(repo.resolve(".git"));
        assertFalse(MeshPipeline.outsideRepo(repo.resolve("sessions/x")));
        Files.createDirectories(tmp.resolve("elsewhere"));
        assertTrue(MeshPipeline.outsideRepo(tmp.resolve("elsewhere/sessions/x")) || Files.exists(Path.of("/.git")),
                "a temp folder is outside any repository");
        MeshPipeline.Options inRepo = new MeshPipeline.Options("m", repo.resolve("sessions"), null, 1000, false);
        JsonObject t = MeshPipeline.job("a wolf", null, tmp.resolve("jobs"), "wolf_6", null,
                new MeshPipeline.Tools(new FakeSession(), describer(), NO_PICTURE, NO_QUOTA), inRepo,
                new MeshPipeline.Cancel(), s -> { });
        assertTrue(t.get("error").getAsString().startsWith("mesh: workspace "), t.toString());
    }

    @Test
    void idsAreMadeAsThePrototypeMadeThem() {
        assertEquals("fluffy_blue_owl", MeshPipeline.makeId("make me a fluffy blue owl", null));
        assertEquals("badger", MeshPipeline.makeId("make me Badger", "Badger"));
        assertEquals("king_badger", MeshPipeline.makeId("x", "The King of Badger"));
        assertEquals("creature", MeshPipeline.makeId("!!!", null));
        assertEquals("really_really_really_long_creatu",
                MeshPipeline.makeId("a really really really long creature name for a test", null), "at most 32");
    }

    @Test
    void anUnnamedFailureSaysWhereItHappened() {
        String s = MeshPipeline.where(new IllegalStateException("boom"));
        assertTrue(s.startsWith("IllegalStateException: boom (at MeshPipelineTest.java:"), s);
    }

    @Test
    void theQuotaIsReadFromTheNewestUsageRecord() throws IOException {
        Path w = tmp.resolve("sessions/a");
        Files.createDirectories(w);
        Files.writeString(w.resolve("events.jsonl"), "{\"payload_type\":\"run.usage\",\"payload\":{\"allowance\":"
                + "{\"as_of_ms\":" + System.currentTimeMillis() + ",\"window\":{\"used_percent\":41.5},"
                + "\"weekly\":{\"used_percent\":9}}}}\n", StandardCharsets.UTF_8);
        MeshQuota q = new MeshQuota("/no/such/muse", tmp.resolve("sessions"));
        assertEquals(41, q.windowPct(), "a fresh record: no Muse call");
    }
}
