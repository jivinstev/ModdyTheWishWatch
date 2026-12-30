package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * The Java game steps and rig ({@link MeshGameSteps}, {@link MeshRig}) are the Python's ({@code hqmesh.game_steps} and
 * {@code rig_and_send}: attach21, attach23, meshrig24, sendfix23 with namefix23 and gamejoin23), FILE FOR FILE AND BYTE
 * FOR BYTE. Each {@code gamesteps_<creature>.zip} holds a real job's parts output ({@code seg.sculpt.json},
 * {@code main.json}) and every file the Python wrote from it, made by {@code tools/hqmesh-dev/gamesteps_fixtures.py}
 * (generic creatures only: a fox, a wolf, a big and a baby dragon, a tortoise, a snail, and the fox four times bigger so
 * the send must shrink it). Between them they move detached pieces in all three joining steps, re-express sticks,
 * re-assign strays and rename a leg; {@code gamesteps_rules.zip} covers what they do not reach: the names (namefix23
 * on made-up sculpts), the stick drop, and the Python number rules the port reproduces ({@code repr}, {@code round},
 * numpy's {@code round}).
 *
 * <p>Exact, not by tolerance: these steps are deterministic. Two things had to be matched to the ulp to get there, and
 * both are platform facts about the Python, not the creature: numpy hands 4x4 products to the BLAS (Apple's Accelerate
 * made these files: {@code fma(a2,b2,a0*b0) + fma(a3,b3,a1*b1)} for a matrix product, {@code (t0+t2)+(t1+t3)} for a
 * matrix-vector one; {@link MeshBoxMath#mul}), and the trig is the platform libm ({@code StrictMath} matched every
 * value these files need; {@code Math} did not). The Python itself would differ in the last ulp on a Linux server
 * (OpenBLAS and the Linux libm), which reaches only {@code rig_sent4.json}'s unrounded stick corners: {@code sent4.json} is whole
 * px and its rotations three places, which no ulp moves.
 *
 * <p>ONE deliberate difference ({@link MeshRig#rig}): where the Python broke a TIE by the order it walked a set of box
 * indices (CPython's hash-table order), the rig takes the nearest pivot (the tie rule). Each zip holds
 * the shipped Python's rig files and, in {@code ascending/}, the Python's rig re-run with those set walks ascending. On
 * five fixtures the rule agrees with one of them and the rig's files are that run's, byte for byte (fox, wolf, the
 * baby dragon and the giant: the shipped Python; the snail: ascending; fox and giant: both). On the other two it
 * agrees with neither on a few tied boxes (the big dragon 1, the tortoise 2, the same against both runs), which
 * {@link #whereNeitherOrderIsTheRuleOnlyTiedBoxesDiffer} pins box by box: the same shape, the part of the nearer joint.
 * {@code MeshRigTieTest} holds the rule itself and that the rig does not depend on the order of its input.
 */
class MeshGameStepsTest {

    /** The game steps' files: the Python's own, byte for byte. */
    private static final String[] STEPS = {"seg2.json", "seg2.sculpt.json", "final4.json", "rest4.json", "sculpt4.json"};
    /** The rig's files. */
    private static final String[] RIG = {"rig_sent4.json", "sent4.json"};

    private static Map<String, byte[]> unzip(String resource) throws IOException {
        Map<String, byte[]> out = new HashMap<>();
        try (InputStream in = MeshGameStepsTest.class.getResourceAsStream("/mesh/" + resource);
             ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                out.put(e.getName(), z.readAllBytes());
            }
        }
        return out;
    }

    private static String text(byte[] b) {
        return new String(b, StandardCharsets.UTF_8);
    }

    private static JsonObject json(byte[] b) {
        return JsonParser.parseString(text(b)).getAsJsonObject();
    }

    /** Equal texts, or a failure that shows where they part. */
    private static void assertSameText(String want, String got, String what) {
        if (want.equals(got)) {
            return;
        }
        int i = 0;
        while (i < Math.min(want.length(), got.length()) && want.charAt(i) == got.charAt(i)) {
            i++;
        }
        int from = Math.max(0, i - 300);
        assertEquals(want.substring(from, Math.min(want.length(), i + 300)), got.substring(from, Math.min(got.length(), i + 300)),
                what + " differs at character " + i);
    }

    private static MeshRig.Result run(Map<String, byte[]> files, Path dir) throws IOException {
        Files.write(dir.resolve("seg.sculpt.json"), files.get("seg.sculpt.json"));
        Files.write(dir.resolve("main.json"), files.get("main.json"));
        return MeshRig.runFolder(dir);
    }

    /**
     * Every game-step file is the shipped Python's, byte for byte; the rig's files are the Python run ({@code arm}:
     * {@code shipped} or {@code ascending}) whose set order happened to break each tie the nearest-pivot way, byte for
     * byte, where there is one ({@code differ} 0).
     */
    @ParameterizedTest
    @CsvSource({"fox,shipped,0", "wolf,shipped,0", "bigdragon,shipped,1", "babydragon,shipped,0", "tortoise,shipped,2",
        "snail,ascending,0", "giant,shipped,0", "fox,ascending,0", "giant,ascending,0", "bigdragon,ascending,1",
        "tortoise,ascending,2"})
    void everyFileIsWhatPythonWrote(String creature, String arm, int differ, @TempDir Path dir) throws IOException {
        Map<String, byte[]> files = unzip("gamesteps_" + creature + ".zip");
        String prefix = arm.equals("shipped") ? "" : arm + "/";
        MeshRig.Result r = run(files, dir);
        for (String f : STEPS) {
            assertSameText(text(files.get(f.equals("rest4.json") ? "final4.json" : f)),
                    Files.readString(dir.resolve(f), StandardCharsets.UTF_8), creature + ": " + f);
        }
        for (String f : RIG) {
            String got = Files.readString(dir.resolve(f), StandardCharsets.UTF_8);
            if (differ == 0) {
                assertSameText(text(files.get(prefix + f)), got, creature + ": " + f);
            } else {
                assertEquals(differ, tiedBoxes(json(files.get(prefix + f)), JsonParser.parseString(got).getAsJsonObject(),
                        json(files.get("seg2.sculpt.json")).getAsJsonObject("joints"), creature + " " + f).size(),
                        creature + ": " + f + " differs from the Python on the tied boxes only");
            }
        }
        JsonObject rig = json(files.get(prefix + "rig.json"));
        assertEquals(rig.getAsJsonObject("rig_log").get("sticks_turned").getAsInt(), r.sticksTurned(), creature);
        assertEquals(rig.getAsJsonObject("rig_log").get("reassigned").getAsInt(), r.reassigned(), creature);
        assertEquals(rig.get("boxes").getAsInt(), r.sent().getAsJsonArray("parts").size(), creature);
        assertTrue(r.onePiece(), creature + ": the game calls it one piece");
    }

    /**
     * The boxes whose part differs from the Python's, each checked: the same boxes in the same order and the same shape
     * (from, to, rotation, colour), and a box that joined another part joined the one whose joint is nearer it.
     */
    private static List<Integer> tiedBoxes(JsonObject python, JsonObject java, JsonObject joints, String what) {
        JsonArray want = python.getAsJsonArray("parts");
        JsonArray got = java.getAsJsonArray("parts");
        assertEquals(want.size(), got.size(), what);
        List<Integer> moved = new ArrayList<>();
        for (int i = 0; i < want.size(); i++) {
            JsonObject w = want.get(i).getAsJsonObject();
            JsonObject g = got.get(i).getAsJsonObject();
            for (String k : new String[]{"from", "to", "rotation", "colour"}) {
                assertEquals(w.get(k), g.get(k), what + " box " + i + " " + k);
            }
            String pw = w.get("part").getAsString();
            String pg = g.get("part").getAsString();
            if (!pw.equals(pg)) {
                double[] c = centre(w);
                assertTrue(MeshParts.jointDistance(MeshBoxMath.vec(joints.get(pg)), c)
                        < MeshParts.jointDistance(MeshBoxMath.vec(joints.get(pw)), c),
                        what + " box " + i + ": " + pg + "'s joint is nearer than " + pw + "'s");
                moved.add(i);
            }
        }
        return moved;
    }

    private static double[] centre(JsonObject p) {
        double[] a = MeshBoxMath.vec(p.get("from"));
        double[] b = MeshBoxMath.vec(p.get("to"));
        return new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
    }

    /**
     * The wolf's tail is two pieces of three boxes: three by the tail's joint and three on the low rump. The shipped
     * Python met the first first and made it the tail; walked ascending it met the rump first and made THAT the tail
     * (30 boxes followed). The rule picks the piece by the joint, whatever the order.
     */
    @Test
    void theWolfsTailSitsByItsPivot(@TempDir Path dir) throws IOException {
        run(unzip("gamesteps_wolf.zip"), dir);
        JsonObject skel = MeshSkeleton.skeleton(json(Files.readAllBytes(dir.resolve("sent4.json"))));
        JsonObject tail = null;
        for (JsonElement e : skel.getAsJsonArray("parts")) {
            if (e.getAsJsonObject().get("part").getAsString().equals("tail")) {
                tail = e.getAsJsonObject();
            }
        }
        assertEquals("[-4.0,14.0,13.0]", tail.get("from").toString());
        assertEquals("[-2.0,22.0,15.0]", tail.get("to").toString());
        assertEquals("[-0.0,21.0,13.0]", tail.get("pivot").toString());
    }

    /** Where neither Python run broke the ties the nearest-pivot way: exactly these boxes, each to the nearer joint. */
    @ParameterizedTest
    @CsvSource({"bigdragon,175", "tortoise,112 113"})
    void whereNeitherOrderIsTheRuleOnlyTiedBoxesDiffer(String creature, String boxes, @TempDir Path dir) throws IOException {
        Map<String, byte[]> files = unzip("gamesteps_" + creature + ".zip");
        run(files, dir);
        JsonObject got = json(Files.readAllBytes(dir.resolve("rig_sent4.json")));
        JsonObject joints = json(files.get("seg2.sculpt.json")).getAsJsonObject("joints");
        List<Integer> want = new ArrayList<>();
        for (String b : boxes.split(" ")) {
            want.add(Integer.parseInt(b));
        }
        assertEquals(want, tiedBoxes(json(files.get("rig_sent4.json")), got, joints, creature));
        assertEquals(want, tiedBoxes(json(files.get("ascending/rig_sent4.json")), got, joints, creature));
    }

    @Test
    void theGiantIsShrunkIntoTheGamesRange() throws IOException {
        JsonObject sent = json(unzip("gamesteps_giant.zip").get("sent4.json"));
        double top = 0;
        for (JsonElement e : sent.getAsJsonArray("parts")) {
            top = Math.max(top, e.getAsJsonObject().getAsJsonArray("to").get(1).getAsDouble());
        }
        assertTrue(top <= 128, "the fit kept the giant inside the game's range: top " + top);
    }

    private static JsonObject rules() throws IOException {
        return json(unzip("gamesteps_rules.zip").get("gamesteps_rules.json"));
    }

    @Test
    void theNamesAreNamefix23s() throws IOException {
        for (JsonElement c : rules().getAsJsonArray("namefix")) {
            JsonObject cs = c.getAsJsonObject();
            List<String> log = new ArrayList<>();
            JsonObject got = MeshRig.nameFix(cs.getAsJsonObject("in"), log);
            assertEquals(PyJson.dumps(cs.get("out"), 1), PyJson.dumps(got, 1));
            List<String> want = new ArrayList<>();
            cs.getAsJsonArray("log").forEach(x -> want.add(x.getAsString()));
            assertEquals(want, log);
        }
    }

    @Test
    void theStickDropIsTheJobs() throws IOException {
        for (JsonElement c : rules().getAsJsonArray("drop")) {
            JsonObject cs = c.getAsJsonObject();
            JsonObject sent = cs.getAsJsonObject("in").deepCopy();
            List<String> dropped = MeshRig.dropSticks(sent);
            assertEquals(PyJson.dumps(cs.get("out"), 1), PyJson.dumps(sent, 1));
            List<String> want = new ArrayList<>();
            cs.getAsJsonArray("dropped").forEach(x -> want.add(x.getAsString()));
            assertEquals(want, dropped);
        }
    }

    @Test
    void numbersAreWrittenAndRoundedAsPythonDoes() throws IOException {
        int n = 0;
        for (JsonElement c : rules().getAsJsonArray("numbers")) {
            JsonObject cs = c.getAsJsonObject();
            double x = cs.get("x").getAsDouble();
            assertEquals(cs.get("repr").getAsString(), PyJson.repr(x), "repr");
            assertEquals(cs.get("r2").getAsDouble(), PyJson.round(x, 2), 0.0, "round(" + x + ", 2)");
            assertEquals(cs.get("r3").getAsDouble(), PyJson.round(x, 3), 0.0, "round(" + x + ", 3)");
            assertEquals(cs.get("r4").getAsDouble(), PyJson.round(x, 4), 0.0, "round(" + x + ", 4)");
            assertEquals(cs.get("np2").getAsDouble(), PyJson.npRound(x, 2), 0.0, "np.round(" + x + ", 2)");
            assertEquals(cs.get("np3").getAsDouble(), PyJson.npRound(x, 3), 0.0, "np.round(" + x + ", 3)");
            n++;
        }
        assertTrue(n > 500, "the number fixture holds " + n + " values");
    }
}
