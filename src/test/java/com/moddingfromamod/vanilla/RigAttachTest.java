package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.ModelRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <b>What rides a moving part moves with it, in every pose the rig writes</b>, read the way the game reads
 * a saved creature ({@link ModelRepository#drawnParts}) and posed by {@link RigLocomotion}.
 *
 * <p>Two parts move as one rigid piece when every corner of one keeps its distance to every corner of the
 * other. That is what a foot on its leg, or a tentacle under the head it hangs from, must do.
 */
class RigAttachTest {

    @AfterEach
    void clear() {
        System.clearProperty("moddingfromamod.modelDir");
        ModelRepository.clearCache();
    }

    /** A generated four-legged creature: tilted legs named for their corner, feet hung from the BODY. */
    private static final String SPLAYED = """
            [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"purple"},
             {"name":"head","from":[-3,12,-12],"to":[3,18,-8],"colour":"purple"},
             {"name":"legFL","parent":"body","from":[2,3,-7],"to":[5,10,-4],"pivot":[3.5,10,-5.5],
              "rotation":[10,0,-12],"colour":"purple"},
             {"name":"legFR","parent":"body","from":[-5,3,-7],"to":[-2,10,-4],"pivot":[-3.5,10,-5.5],
              "rotation":[10,0,12],"colour":"purple"},
             {"name":"legHL","parent":"body","from":[2,3,4],"to":[5,10,7],"pivot":[3.5,10,5.5],
              "rotation":[-10,0,-12],"colour":"purple"},
             {"name":"legHR","parent":"body","from":[-5,3,4],"to":[-2,10,7],"pivot":[-3.5,10,5.5],
              "rotation":[-10,0,12],"colour":"purple"},
             {"name":"footFL","parent":"body","from":[2,0,-8],"to":[6,3,-4],"colour":"purple"},
             {"name":"footFR","parent":"body","from":[-6,0,-8],"to":[-2,3,-4],"colour":"purple"},
             {"name":"footHL","parent":"body","from":[2,0,3],"to":[6,3,7],"colour":"purple"},
             {"name":"footHR","parent":"body","from":[-6,0,3],"to":[-2,3,7],"colour":"purple"}]""";

    private static List<CreatureSculpt.Part> drawn(Path repo, String key, String partsJson) throws Exception {
        System.setProperty("moddingfromamod.modelDir", repo.toString());
        ModelRepository.clearCache();
        var parts = CreatureSculpt.parseParts(JsonParser.parseString(partsJson).getAsJsonArray());
        CreatureFiles.write(key, parts, "{\"id\":\"" + key + "\",\"parts\":" + partsJson + "}");
        return ModelRepository.drawnParts(key);
    }

    /** The worst change of distance between a corner of {@code a} and a corner of {@code b}, rest to pose. */
    private static float bend(Map<String, float[][]> rest, Map<String, float[][]> posed, String a, String b) {
        float worst = 0f;
        for (int i = 0; i < 8; i++) {
            for (int j = 0; j < 8; j++) {
                worst = Math.max(worst, Math.abs(dist(posed.get(a)[i], posed.get(b)[j]) - dist(rest.get(a)[i], rest.get(b)[j])));
            }
        }
        return worst;
    }

    private static float dist(float[] p, float[] q) {
        return (float) Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]));
    }

    /** Every pose the rig writes at full weight, by name. */
    private static Map<String, RigLocomotion.Out> poses(RigLocomotion.Plan plan) {
        Map<String, RigLocomotion.Out> out = new java.util.LinkedHashMap<>();
        out.put("sit", RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 1, 0, 0, 0, 0, 0, 0, 0), 0));
        out.put("lie", RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 0, 1, 0, 0, 0, 0, 0, 0), 0));
        out.put("swim", RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 1, 0, 0, 0, 0, 0, 0, 0, 0), 4));
        for (int k = 0; k < 8; k++) {
            out.put("walk " + k + "/8", RigLocomotion.pose(plan, Map.of(), RigLocomotion.Weights.NONE, 0,
                    new RigLocomotion.Stride(k / 8f, 1f)));
        }
        return out;
    }

    @Test
    void aFootHungFromTheBodyStaysOnItsTiltedLegInEveryPose(@TempDir Path repo) throws Exception {
        List<CreatureSculpt.Part> rig = RigFit.intoRigSpace(drawn(repo, "splayed", SPLAYED));
        RigLocomotion.Plan plan = RigLocomotion.plan(RigAnatomy.of(rig));
        Map<String, float[][]> rest = RigLocomotion.corners(rig, Map.of(), null);
        for (var e : poses(plan).entrySet()) {
            Map<String, float[][]> c = RigLocomotion.corners(rig, e.getValue().pose(), e.getValue().root());
            for (String corner : List.of("FL", "FR", "HL", "HR")) {
                float b = bend(rest, c, "leg" + corner, "foot" + corner);
                assertTrue(b < 0.01f, "foot" + corner + " came off leg" + corner + " by " + b + " px at " + e.getKey());
            }
        }
    }

    @Test
    void aSteppingFootGoesNoMoreThanAPixelThroughTheFloor(@TempDir Path repo) throws Exception {
        // a long foot hung from its leg: turned about the hip, its toe dips at the end of a stride
        String longFoot = """
                [{"name":"body","from":[-4,10,-4],"to":[4,20,4],"colour":"green"},
                 {"name":"legL","from":[1,2,-1],"to":[4,10,2],"colour":"green"},
                 {"name":"legR","from":[-4,2,-1],"to":[-1,10,2],"colour":"green"},
                 {"name":"footL","from":[1,0,-7],"to":[4,2,2],"colour":"green"},
                 {"name":"footR","from":[-4,0,-7],"to":[-1,2,2],"colour":"green"}]""";
        List<CreatureSculpt.Part> rig = RigFit.intoRigSpace(drawn(repo, "longfoot", longFoot));
        RigAnatomy a = RigAnatomy.of(rig);
        RigLocomotion.Plan plan = RigLocomotion.plan(a);
        for (int k = 0; k < 16; k++) {
            RigLocomotion.Out o = RigLocomotion.pose(plan, Map.of(), RigLocomotion.Weights.NONE, 0,
                    new RigLocomotion.Stride(k / 16f, 1f));
            float low = Float.MAX_VALUE;
            for (float[][] cs : RigLocomotion.corners(rig, o.pose(), o.root()).values()) {
                for (float[] v : cs) {
                    low = Math.min(low, v[1]);
                }
            }
            assertTrue(a.groundY() - low <= RigLocomotion.FOOT_DIP + 0.01f,
                    "a toe went " + (a.groundY() - low) + " px through the floor at stride " + k + "/16");
        }
    }

    @Test
    void anOctopusMovesItsTentaclesWithItsHead() throws Exception {
        Path f = Path.of("src/main/resources/builder-bodies/species/octopus/sculpt.json");
        String parts = JsonParser.parseString(Files.readString(f)).getAsJsonObject().get("parts").toString();
        Path repo = Files.createTempDirectory("octopus");
        List<CreatureSculpt.Part> loaded = drawn(repo, "octopus", parts);
        List<String> tentacles = new ArrayList<>();
        for (CreatureSculpt.Part p : loaded) {
            if (p.name().startsWith("tentacle")) {
                assertEquals("head", p.parent(), p.name() + " is left a root under the head it hangs from");
                tentacles.add(p.name());
            }
        }
        assertEquals(8, tentacles.size());
        List<CreatureSculpt.Part> rig = RigFit.intoRigSpace(loaded);
        RigLocomotion.Plan plan = RigLocomotion.plan(RigAnatomy.of(rig));
        Map<String, float[][]> rest = RigLocomotion.corners(rig, Map.of(), null);
        // asleep, the head bows; the tentacles go with it rather than staying where they stood
        RigLocomotion.Out asleep = RigLocomotion.pose(plan, Map.of(),
                new RigLocomotion.Weights(0, 0, 0, 0, 1, 0, 0, 0, 0, 0), 0);
        Map<String, float[][]> c = RigLocomotion.corners(rig, asleep.pose(), asleep.root());
        float headMoved = dist(rest.get("head")[0], c.get("head")[0]);
        assertTrue(headMoved > 0.5f, "the head does not move asleep, so this proves nothing");
        for (String t : tentacles) {
            assertTrue(dist(rest.get(t)[7], c.get(t)[7]) > 0.5f, t + " stayed where it stood while the head bowed");
        }
    }
}
