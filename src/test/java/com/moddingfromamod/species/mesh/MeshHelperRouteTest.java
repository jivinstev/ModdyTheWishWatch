package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.config.HelperRoute.Step;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The detailed-creature maker's two helper calls follow their route ({@code config/HelperRoute}): the describe call
 * ({@code meshDescribe}) on each kind of step, and the picture race ({@code meshPicture}) on Muse steps only. No model
 * is called: every process is a fake that writes a recorded answer and records its command line, environment and
 * stdin. Today's route (no Magician picks in charge) is {@code HelperRouteTest}'s.
 */
class MeshHelperRouteTest {

    static final String KEY = "fake" + "-muse-" + "key";   // not a real key's shape
    static final String FOX = "{\"legs\": 4, \"arms\": 0, \"wings\": 0, \"tail\": true, "
            + "\"legs_hidden_by_clothing\": false, \"shell_on_back\": false, \"stands\": \"on all fours\"}";

    /** A finished process: its stdin is kept, its stdout was written to the redirect file at start. */
    static final class Done extends Process {
        final ByteArrayOutputStream stdin = new ByteArrayOutputStream();

        @Override
        public OutputStream getOutputStream() {
            return stdin;
        }

        @Override
        public InputStream getInputStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() {
            return 0;
        }

        @Override
        public boolean waitFor(long t, TimeUnit u) {
            return true;
        }

        @Override
        public int exitValue() {
            return 0;
        }

        @Override
        public void destroy() {
        }
    }

    /** One started process, as the job started it. */
    record Started(List<String> argv, Map<String, String> env, Done proc) {
        String stdin() {
            return proc.stdin.toString(StandardCharsets.UTF_8);
        }
    }

    /** Starts fakes that answer {@code answers} in turn (the text written to the redirected stdout). */
    static final class Fakes implements MeshDescribe.Starter {
        final List<String> answers;
        final List<Started> started = new ArrayList<>();

        Fakes(String... answers) {
            this.answers = List.of(answers);
        }

        @Override
        public Process start(ProcessBuilder pb) throws IOException {
            Done p = new Done();
            String a = started.size() < answers.size() ? answers.get(started.size()) : "";
            started.add(new Started(List.copyOf(pb.command()), new HashMap<>(pb.environment()), p));
            if (pb.redirectOutput().file() != null) {
                Files.writeString(pb.redirectOutput().file().toPath(), a);
            }
            if (pb.redirectError().file() != null) {
                Files.writeString(pb.redirectError().file().toPath(), "");
            }
            return p;
        }
    }

    /** {@code muse exec --json}'s stream with {@code text} as the answer. */
    static String museStream(String text) {
        JsonObject pl = new JsonObject();
        pl.addProperty("text", text);
        JsonObject e = new JsonObject();
        e.addProperty("payload_type", "run.output.delta");
        e.add("payload", pl);
        return e + "\n";
    }

    /** The Claude CLI's stream-json with {@code text} as the result. */
    static String claudeStream(String text) {
        JsonObject r = new JsonObject();
        r.addProperty("type", "result");
        r.addProperty("subtype", "success");
        r.addProperty("is_error", false);
        r.addProperty("result", text);
        return "{\"type\":\"system\"}\n" + r + "\n";
    }

    static MeshDescribe describer(List<Step> route, String key, Fakes fakes) {
        return new MeshDescribe("muse", MeshDescribe.MODEL_DEFAULT, p -> { }, () -> route, () -> key,
                () -> "/bin/claude", fakes);
    }

    @Test
    void onTheSignInEmberIsAskedWithNoKeyAnywhere() throws Exception {
        Fakes f = new Fakes(museStream(FOX));
        JsonObject a = describer(List.of(Step.MUSE_SUBSCRIPTION), KEY, f).describe(null, "a fox");
        assertEquals(4, a.get("legs").getAsInt());
        assertEquals(1, f.started.size());
        Started s = f.started.get(0);
        assertEquals(List.of("muse", "exec", "--json"), s.argv().subList(0, 3));
        assertFalse(s.argv().contains("--api-key-stdin"));
        assertFalse(s.env().containsKey("MUSE_API_KEY") || s.env().containsKey("META_API_KEY"));
        assertEquals("", s.stdin(), "the sign-in step writes nothing to stdin");
    }

    @Test
    void aMuseKeyStepPutsTheKeyOnStdinNeverOnTheCommandLine() throws Exception {
        // the sign-in answers something the schema refuses, so the route goes on to the key
        Fakes f = new Fakes(museStream("{\"legs\": \"four\"}"), museStream(FOX));
        JsonObject a = describer(List.of(Step.MUSE_SUBSCRIPTION, Step.MUSE_KEY), KEY, f).describe(null, "a fox");
        assertEquals("on all fours", a.get("stands").getAsString());
        assertEquals(2, f.started.size());
        Started key = f.started.get(1);
        assertEquals(List.of("muse", "exec", "--api-key-stdin", "--json"), key.argv().subList(0, 4));
        assertFalse(String.join(" ", key.argv()).contains(KEY), "the key is never on the command line");
        assertFalse(key.env().containsKey("MUSE_API_KEY"), "nor in the environment");
        assertEquals(KEY, key.stdin());
    }

    @Test
    void aMuseKeyStepWithNoKeyIsPassedOver() {
        Fakes f = new Fakes();
        IOException e = assertThrows(IOException.class,
                () -> describer(List.of(Step.MUSE_KEY), null, f).describe(null, "a fox"));
        assertTrue(e.getMessage().contains("no MUSE_API_KEY"), e.getMessage());
        assertTrue(f.started.isEmpty());
    }

    @Test
    void aClaudeStepAsksThePinnedHaikuWithThePictureInItsMessage(@TempDir Path tmp) throws Exception {
        Path img = tmp.resolve("ref.png");
        Files.write(img, new byte[] {(byte) 0xff, (byte) 0xd8, (byte) 0xff, (byte) 0xe0, 1, 2, 3});
        Fakes f = new Fakes(claudeStream("Here it is: " + FOX));
        JsonObject a = describer(List.of(Step.CLAUDE_SUBSCRIPTION), KEY, f).describe(img, "a fox");
        assertTrue(a.get("tail").getAsBoolean());
        Started s = f.started.get(0);
        List<String> argv = s.argv();
        assertEquals(MeshDescribe.HAIKU, argv.get(argv.indexOf("--model") + 1));
        assertEquals("", argv.get(argv.indexOf("--tools") + 1), "no tool of any kind");
        assertFalse(s.env().containsKey("ANTHROPIC_API_KEY"), "a subscription step never bills a key");
        JsonObject msg = JsonParser.parseString(s.stdin().strip()).getAsJsonObject();
        var content = msg.getAsJsonObject("message").getAsJsonArray("content");
        assertEquals("image/jpeg", content.get(0).getAsJsonObject().getAsJsonObject("source").get("media_type")
                .getAsString(), "the picture's own type, whatever its name");
        String q = content.get(1).getAsJsonObject().get("text").getAsString();
        assertTrue(q.startsWith("The attached image shows a fox."));
        assertTrue(q.contains("\"legs_hidden_by_clothing\"") && q.contains("\"upright on two legs\""),
                "a model not held to the schema is told its fields");
    }

    @Test
    void anEmptyRouteAsksNobody() {
        Fakes f = new Fakes();
        IOException e = assertThrows(IOException.class, () -> describer(List.of(), KEY, f).describe(null, "a fox"));
        assertTrue(e.getMessage().contains("helper.route.meshDescribe"), e.getMessage());
        assertTrue(f.started.isEmpty());
    }

    @Test
    void theClaudeResultIsReadOnlyFromASuccess() {
        assertEquals("{\"a\": 1}", MeshDescribe.claudeResult(claudeStream("ok {\"a\": 1} done")));
        assertNull(MeshDescribe.claudeResult("{\"type\":\"result\",\"subtype\":\"error_max_turns\",\"result\":\"{}\"}"));
        assertNull(MeshDescribe.claudeResult(claudeStream("no object")));
    }

    // ── the picture race ──────────────────────────────────────────────────────────────────────────────

    @Test
    void theRaceRunsOnTheFirstUsableMuseStep() {
        assertEquals(Step.MUSE_SUBSCRIPTION, MeshPictures.raceStep(List.of(Step.MUSE_SUBSCRIPTION, Step.MUSE_KEY), KEY));
        assertEquals(Step.MUSE_KEY, MeshPictures.raceStep(List.of(Step.MUSE_KEY, Step.MUSE_SUBSCRIPTION), KEY));
        assertEquals(Step.MUSE_SUBSCRIPTION, MeshPictures.raceStep(List.of(Step.MUSE_KEY, Step.MUSE_SUBSCRIPTION), null));
        assertNull(MeshPictures.raceStep(List.of(Step.MUSE_KEY), " "));
        assertNull(MeshPictures.raceStep(List.of(), KEY));
    }

    @Test
    void aRouteWithNoMuseStepSkipsTheRaceAndTheCreatureIsMadeFromTheWords(@TempDir Path tmp) throws Exception {
        for (List<Step> route : List.of(List.of(Step.CLAUDE_SUBSCRIPTION, Step.CLAUDE_KEY), List.<Step>of(),
                List.of(Step.MUSE_KEY))) {
            Fakes f = new Fakes();
            MeshPipeline.Picture pic = MeshPictures.race("muse", new MeshPipeline.Cancel(), (u, t) -> {
                throw new IOException("no web in a unit test");
            }, () -> route, () -> null, f);
            JsonObject rec = pic.find("Reynard the Fox", tmp, new MeshPipeline.Cancel());
            assertTrue(f.started.isEmpty(), route + ": no Muse process");
            String why = pic.failure(rec, "Reynard the Fox");
            assertNotNull(why, "no picture: the pipeline makes it from the wish's words");
            assertTrue(why.startsWith("picture: not searched"), why);
            assertTrue(Files.exists(tmp.resolve("picture.json")));
        }
    }

    @Test
    void theRaceOnTheKeyStepPutsTheKeyOnStdin(@TempDir Path tmp) throws Exception {
        Fakes f = new Fakes();
        MeshPictureEmber.Muse m = MeshPictures.museOn("muse", Step.MUSE_KEY, KEY, new MeshPipeline.Cancel(), f);
        m.start(List.of("exec", "--json", "--model", MeshPictureEmber.MODEL, "q"), tmp);
        Started s = f.started.get(0);
        assertEquals(List.of("muse", "exec", "--api-key-stdin", "--json"), s.argv().subList(0, 4));
        assertEquals(KEY, s.stdin());
        assertFalse(s.env().containsKey("MUSE_API_KEY"));
        MeshPictureEmber.Muse sub = MeshPictures.museOn("muse", Step.MUSE_SUBSCRIPTION, KEY, new MeshPipeline.Cancel(), f);
        sub.start(List.of("exec", "--json"), tmp);
        assertEquals(List.of("muse", "exec", "--json"), f.started.get(1).argv());
        assertEquals("", f.started.get(1).stdin());
    }
}
