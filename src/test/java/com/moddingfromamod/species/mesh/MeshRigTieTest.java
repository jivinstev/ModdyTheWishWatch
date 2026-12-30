package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The tie rule: where the prototype broke a tie by the order it walked a set, the Java takes the
 * NEAREST PIVOT ({@link MeshRig#rig}, {@link MeshParts#voteWinner}). A tied vote goes to the part whose joint is
 * nearest the box; of a part's equal biggest pieces the one nearest its joint is its main piece; and the result does
 * not depend on the order of the input boxes.
 */
class MeshRigTieTest {

    private static JsonObject box(String name, String part, double x0, double y0, double z0, double x1, double y1, double z1) {
        JsonObject b = new JsonObject();
        b.addProperty("name", name);
        b.add("from", PyJson.floats(x0, y0, z0));
        b.add("to", PyJson.floats(x1, y1, z1));
        b.addProperty("part", part);
        return b;
    }

    private static JsonObject sculpt(List<JsonObject> boxes) {
        JsonArray a = new JsonArray();
        boxes.forEach(a::add);
        JsonObject sc = new JsonObject();
        sc.add("parts", a);
        return sc;
    }

    private static JsonObject joints(Object... kv) {
        JsonObject j = new JsonObject();
        for (int i = 0; i < kv.length; i += 2) {
            double[] v = (double[]) kv[i + 1];
            j.add((String) kv[i], PyJson.floats(v[0], v[1], v[2]));
        }
        return j;
    }

    /** Each output box's part, keyed by the input box's name (the rig renames boxes but keeps their order). */
    private static Map<String, String> partsByInputName(List<JsonObject> in, MeshRig.Rigged r) {
        Map<String, String> out = new LinkedHashMap<>();
        JsonArray got = r.sculpt().getAsJsonArray("parts");
        for (int i = 0; i < in.size(); i++) {
            out.put(in.get(i).get("name").getAsString(), got.get(i).getAsJsonObject().get("part").getAsString());
        }
        return out;
    }

    /**
     * Two parts, a and b, and a stray piece of a third part, x, that touches one box of each: one vote each. It joins
     * the one whose joint is nearer, whichever that is (so neither the name nor the order decides).
     */
    private static String strayGoesTo(double[] jointA, double[] jointB, boolean reversed) {
        List<JsonObject> boxes = new ArrayList<>(List.of(
                box("body", "body", 0, 10, 0, 2, 12, 2),
                box("a1", "a", 0, 0, 0, 2, 2, 2),
                box("b1", "b", 6, 0, 0, 8, 2, 2),
                box("x1", "x", 20, 0, 0, 22, 2, 2),
                box("x2", "x", 22, 0, 0, 24, 2, 2),
                box("stray", "x", 2.5, 0, 0, 5.5, 2, 2)));
        if (reversed) {
            Collections.reverse(boxes);
        }
        MeshRig.Rigged r = MeshRig.rig(sculpt(boxes), joints("body", new double[]{1, 11, 1}, "a", jointA, "b", jointB,
                "x", new double[]{21, 1, 1}));
        return partsByInputName(boxes, r).get("stray");
    }

    @Test
    void aTiedVoteGoesToTheNearestPivot() {
        for (boolean reversed : new boolean[]{false, true}) {
            assertEquals("b", strayGoesTo(new double[]{0, 1, 1}, new double[]{7, 1, 1}, reversed), "b's joint is nearer");
            assertEquals("a", strayGoesTo(new double[]{3, 1, 1}, new double[]{8, 1, 1}, reversed), "a's joint is nearer");
        }
    }

    @Test
    void ofEqualPiecesTheOneByTheJointIsThePart() {
        for (boolean nearFirst : new boolean[]{false, true}) {
            for (boolean jointByQ : new boolean[]{false, true}) {
                List<JsonObject> p = List.of(box("p1", "tail", 0, 0, 0, 1, 1, 1), box("p2", "tail", 1, 0, 0, 2, 1, 1));
                List<JsonObject> q = List.of(box("q1", "tail", 10, 0, 0, 11, 1, 1), box("q2", "tail", 11, 0, 0, 12, 1, 1));
                List<JsonObject> boxes = new ArrayList<>(List.of(
                        box("body1", "body", 0, 1, 0, 2, 2, 1), box("body2", "body", 10, 1, 0, 12, 2, 1),
                        box("body3", "body", 2, 1.5, 0, 10, 2.5, 1)));
                List<JsonObject> near = jointByQ ? q : p;
                List<JsonObject> far = jointByQ ? p : q;
                boxes.addAll(nearFirst ? near : far);
                boxes.addAll(nearFirst ? far : near);
                double[] j = jointByQ ? new double[]{11.5, 0.5, 0.5} : new double[]{0.5, 0.5, 0.5};
                MeshRig.Rigged r = MeshRig.rig(sculpt(boxes), joints("body", new double[]{6, 1.5, 0.5}, "tail", j));
                Map<String, String> parts = partsByInputName(boxes, r);
                for (JsonObject b : near) {
                    assertEquals("tail", parts.get(b.get("name").getAsString()), "the piece by the joint stays the tail");
                }
                for (JsonObject b : far) {
                    assertEquals("body", parts.get(b.get("name").getAsString()), "the other piece joins the body it touches");
                }
            }
        }
    }

    @Test
    void theVoteOfABoxsSamplesTiesToTheNearestJoint() {
        Map<Integer, String> names = Map.of(3, "leg_fl", 4, "leg_fr");
        Map<String, double[]> joints = Map.of("leg_fl", new double[]{-4, 8, -16}, "leg_fr", new double[]{4, 8, -16});
        java.util.function.ToIntFunction<Integer> tied = g -> 3;
        assertEquals(4, MeshParts.voteWinner(List.of(3, 4), tied, names, joints, new double[]{1, 4, -14}));
        assertEquals(3, MeshParts.voteWinner(List.of(4, 3), tied, names, joints, new double[]{-1, 4, -14}));
        // more votes still win, however far their joint
        assertEquals(3, MeshParts.voteWinner(List.of(4, 3), g -> g == 3 ? 5 : 4, names, joints, new double[]{3, 4, -14}));
    }

    // ------------------------------------------------------------------------------------------------ input order

    private static Map<String, byte[]> unzip(String resource) throws IOException {
        Map<String, byte[]> out = new LinkedHashMap<>();
        try (InputStream in = MeshRigTieTest.class.getResourceAsStream("/mesh/" + resource);
             ZipInputStream z = new ZipInputStream(in)) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null) {
                out.put(e.getName(), z.readAllBytes());
            }
        }
        return out;
    }

    /**
     * What the rig decided, whatever the order: each box (by its shape) with its part, and the parts' named root boxes.
     * Which box hangs from which inside a part, and the {@code pieceN} names, follow the input order and move nothing.
     */
    private static List<String> decided(JsonObject rigged) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : rigged.getAsJsonArray("parts")) {
            JsonObject p = e.getAsJsonObject();
            String name = p.get("name").getAsString();
            out.add(p.get("from") + " " + p.get("to") + " " + p.get("rotation") + " " + p.get("part")
                    + (name.matches("piece\\d+") ? "" : " root=" + name + " pivot=" + p.get("pivot")));
        }
        Collections.sort(out);
        return out;
    }

    @ParameterizedTest
    @ValueSource(strings = {"fox", "wolf", "bigdragon", "babydragon", "tortoise", "snail", "giant"})
    void theRigDoesNotDependOnTheInputOrder(String creature) throws IOException {
        Map<String, byte[]> files = unzip("gamesteps_" + creature + ".zip");
        JsonObject sculpt4 = JsonParser.parseString(new String(files.get("sculpt4.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject seg2 = JsonParser.parseString(new String(files.get("seg2.sculpt.json"), StandardCharsets.UTF_8)).getAsJsonObject();
        JsonObject joints = seg2.getAsJsonObject("joints");
        List<String> want = decided(MeshRig.rig(sculpt4, joints).sculpt());
        Random rnd = new Random(3224);
        for (int t = 0; t < 3; t++) {
            List<JsonElement> shuffled = new ArrayList<>();
            sculpt4.getAsJsonArray("parts").forEach(shuffled::add);
            Collections.shuffle(shuffled, rnd);
            JsonObject sc = sculpt4.deepCopy();
            JsonArray a = new JsonArray();
            shuffled.forEach(x -> a.add(x.deepCopy()));
            sc.add("parts", a);
            assertEquals(want, decided(MeshRig.rig(sc, joints).sculpt()), creature + ": shuffle " + t);
        }
        assertTrue(want.size() > 100, creature);
    }
}
