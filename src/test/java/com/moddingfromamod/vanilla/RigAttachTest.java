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

    private static RigAnatomy anatomy(String partsJson) {
        return RigAnatomy.of(RigFit.intoRigSpace(com.moddingfromamod.runtime.SculptOrientation.faceForward(
                CreatureSculpt.parseParts(JsonParser.parseString(partsJson).getAsJsonArray()))));
    }

    private static float[] bounds(float[][] c) {
        return RigAnatomy.bounds(c);
    }

    /** A neck sculpted ahead of the head is not the head: the eyes close into the HEAD. */
    @Test
    void aNeckListedBeforeTheHeadIsNotTheHeadAndTheEyesCloseIntoTheHead() {
        RigAnatomy a = anatomy("""
                [{"name":"body","from":[-4,6,-6],"to":[4,14,6],"colour":"purple"},
                 {"name":"neck","from":[-2,12,-9],"to":[2,20,-5],"colour":"purple"},
                 {"name":"head","from":[-3,18,-14],"to":[3,24,-8],"colour":"purple"},
                 {"name":"eyeL","parent":"head","from":[1,21,-15],"to":[2,22,-14],"colour":"black"},
                 {"name":"eyeR","parent":"head","from":[-2,21,-15],"to":[-1,22,-14],"colour":"black"}]""");
        assertEquals("head", a.head());
        RigLocomotion.Plan plan = RigLocomotion.plan(a);
        var asleep = RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 0, 0, 1, 0, 0, 0, 0, 0), 0);
        Map<String, float[][]> c = RigLocomotion.corners(a.parts(), asleep.pose(), asleep.root());
        float[] head = bounds(c.get("head"));
        for (String eye : List.of("eyeL", "eyeR")) {
            assertTrue(RigAnatomy.gap(bounds(c.get(eye)), head) < 0.01f, eye + " shut its eye off the head, "
                    + RigAnatomy.gap(bounds(c.get(eye)), head) + " px away");
        }
    }

    /** A snail's eye at the end of a stalk does not "close" by flying into its head. */
    @Test
    void anEyeOnAStalkAboveTheHeadDoesNotClose() {
        RigAnatomy a = anatomy("""
                [{"name":"body","from":[-3,0,-8],"to":[3,4,8],"colour":"grey"},
                 {"name":"head","from":[-2,2,-11],"to":[2,6,-7],"colour":"grey"},
                 {"name":"eyestalkL","parent":"head","from":[1,6,-10],"to":[2,12,-9],"colour":"grey"},
                 {"name":"eyeTipL","parent":"eyestalkL","from":[0.5,12,-10.5],"to":[2.5,14,-8.5],"colour":"black"},
                 {"name":"eyeR","parent":"head","from":[-2,4,-12],"to":[-1,5,-11],"colour":"black"}]""");
        List<String> eyes = a.eyes().stream().map(RigAnatomy.Eye::bone).toList();
        assertEquals(List.of("eyeR"), eyes, "only the eye on the head closes");
    }

    /** An eye on a muzzle in front of the head closes into the muzzle (it sits 6 px in front of the head box). */
    @Test
    void anEyeOnAMuzzleClosesIntoTheMuzzle() {
        RigAnatomy a = anatomy("""
                [{"name":"body","from":[-8,20,-6],"to":[8,40,8],"colour":"green"},
                 {"name":"head","from":[-12,39,-19],"to":[12,58,-1],"colour":"green"},
                 {"name":"muzzle","parent":"head","from":[-9,40,-26],"to":[9,52,-19],"colour":"green"},
                 {"name":"eyeL","parent":"head","from":[4,48,-26],"to":[7,51,-25],"colour":"white"},
                 {"name":"pupilL","parent":"head","from":[5,49,-27],"to":[6,50,-26],"colour":"black"}]""");
        assertEquals(List.of("eyeL", "pupilL"), a.eyes().stream().map(RigAnatomy.Eye::bone).sorted().toList());
        RigLocomotion.Plan plan = RigLocomotion.plan(a);
        var asleep = RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 0, 0, 1, 0, 0, 0, 0, 0), 0);
        Map<String, float[][]> c = RigLocomotion.corners(a.parts(), asleep.pose(), asleep.root());
        float[] muzzle = bounds(c.get("muzzle"));
        for (String eye : List.of("eyeL", "pupilL")) {
            float[] e = bounds(c.get(eye));
            assertTrue(RigAnatomy.gap(e, muzzle) < 0.01f, eye + " shut off the muzzle");
            // closed: behind the muzzle's front face, not in front of it
            assertTrue(e[2] >= muzzle[2] - 0.01f, eye + " still stands in front of the muzzle asleep: " + java.util.Arrays.toString(e));
        }
    }

    /** ...but an eye on what it hangs from still closes: the builder jellyfish's eyes are on its bell, below its head. */
    @Test
    void theJellyfishStillClosesTheEyesOnItsBell() throws Exception {
        var o = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/builder-bodies/species/jellyfish/sculpt.json"))).getAsJsonObject();
        RigAnatomy a = anatomy(o.get("parts").toString());
        assertEquals(List.of("eyeL", "eyeR"), a.eyes().stream().map(RigAnatomy.Eye::bone).sorted().toList());
    }

    /** The attack clip's swing at its widest, as the game poses it. */
    private static Map<String, float[][]> attacking(RigAnatomy a, float progress) {
        var clips = com.moddingfromamod.runtime.BedrockAnimation.parseAll(CreatureFiles.animations());
        var clip = com.moddingfromamod.runtime.AnimationState.pose(clips, com.moddingfromamod.runtime.AnimationState.select(true, progress, 0, 0, 0));
        var o = RigLocomotion.pose(RigLocomotion.plan(a), clip, RigLocomotion.Weights.NONE, 0,
                RigLocomotion.Stride.of(0, 0));
        return RigLocomotion.corners(a.parts(), o.pose(), o.root());
    }

    @Test
    void anArmPivotedAtItsHandSwingsAboutItsShoulder() {
        RigAnatomy a = anatomy("""
                [{"name":"body","from":[-4,8,-3],"to":[4,20,3],"colour":"green"},
                 {"name":"head","from":[-3,20,-3],"to":[3,26,3],"colour":"green"},
                 {"name":"legL","from":[0,0,-1],"to":[3,8,2],"colour":"green"},
                 {"name":"legR","from":[-3,0,-1],"to":[0,8,2],"colour":"green"},
                 {"name":"armR","from":[-7,9,-1.5],"to":[-4,20,1.5],"pivot":[-5.5,9,0],"colour":"green"},
                 {"name":"armL","from":[4,9,-1.5],"to":[7,20,1.5],"pivot":[5.5,20,0],"colour":"green"}]""");
        assertTrue(a.shoulder("armR") != null, "an arm pivoted at its hand is given a shoulder");
        assertTrue(a.shoulder("armL") == null, "an arm pivoted at its shoulder keeps its pivot");
        Map<String, float[][]> rest = RigLocomotion.corners(a.parts(), Map.of(), null);
        float[] body = bounds(rest.get("body"));
        for (float progress : new float[]{0.2f, 0.4f, 0.6f, 0.8f}) {
            Map<String, float[][]> c = attacking(a, progress);
            float[] top = bounds(c.get("armR"));
            // its top end, which met the body at rest, still meets it mid-swing
            float[] shoulderEnd = topQuarter(rest.get("armR"), c.get("armR"));
            assertTrue(RigAnatomy.gap(shoulderEnd, body) <= 1f, "armR's shoulder left the body by "
                    + RigAnatomy.gap(shoulderEnd, body) + " px at attack " + progress + " (arm " + java.util.Arrays.toString(top) + ")");
        }
    }

    /** The box of the four corners that were an arm's upper end at rest, wherever they are now. */
    static float[] topQuarter(float[][] restCorners, float[][] c) {
        Integer[] idx = {0, 1, 2, 3, 4, 5, 6, 7};
        java.util.Arrays.sort(idx, (x, y) -> Float.compare(restCorners[y][1], restCorners[x][1]));
        float[] b = {Float.MAX_VALUE, Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        for (int i = 0; i < 4; i++) {
            float[] v = c[idx[i]];
            for (int k = 0; k < 3; k++) {
                b[k] = Math.min(b[k], v[k]);
                b[k + 3] = Math.max(b[k + 3], v[k]);
            }
        }
        return b;
    }

    /** Every reference creature sculpted its arms' pivots at the shoulder: none of them moves differently. */
    @Test
    void noReferenceCreatureHasItsArmReHinged() throws Exception {
        int seen = 0;
        for (String root : List.of("src/main/resources/builder-bodies/species", "src/main/resources/starter-library/species")) {
            try (var dirs = Files.list(Path.of(root))) {
                for (Path d : dirs.toList()) {
                    Path f = d.resolve("sculpt.json");
                    if (!Files.exists(f)) {
                        continue;
                    }
                    var o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                    List<CreatureSculpt.Part> parts = new ArrayList<>(CreatureSculpt.parseParts(o.getAsJsonArray("parts")));
                    if (o.has("kits")) {
                        parts.addAll(com.moddingfromamod.runtime.SculptKits.expand(o.getAsJsonArray("kits"), parts));
                    }
                    RigAnatomy a = RigAnatomy.of(RigFit.intoRigSpace(com.moddingfromamod.runtime.SculptOrientation.faceForward(parts)));
                    for (String arm : com.moddingfromamod.runtime.SculptLimbAdoption.SWUNG) {
                        assertTrue(a.shoulder(arm) == null, d.getFileName() + "'s " + arm + " would be re-hinged");
                    }
                    seen++;
                }
            }
        }
        assertEquals(55, seen, "44 builder species and 11 starters");
    }
}
