package com.moddingfromamod.runtime;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.vanilla.RigLocomotion;
import com.moddingfromamod.vanilla.RigTransform;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** a creature stays in one piece while it MOVES, not only standing still. */
class SculptLimbAdoptionTest {

    private static List<CreatureSculpt.Part> parse(String json) {
        return CreatureSculpt.parseParts(JsonParser.parseString(json).getAsJsonArray());
    }

    private static Set<String> bonesMoved(JsonObject anims) {
        Set<String> out = new HashSet<>();
        for (var a : anims.getAsJsonObject("animations").entrySet()) {
            out.addAll(a.getValue().getAsJsonObject().getAsJsonObject("bones").keySet());
        }
        return out;
    }

    @Test
    void noStandardClipMovesTheBody() throws Exception {
        assertFalse(bonesMoved(CreatureFiles.animations()).contains("body"),
                "legs and arms are ROOT bones beside the body: a body that bobs lifts off them");
        try (var dirs = Files.list(Path.of("src/main/resources/starter-library/species"))) {
            for (Path d : dirs.toList()) {
                Path f = d.resolve("animations.json");
                if (Files.exists(f)) {
                    assertFalse(bonesMoved(JsonParser.parseString(Files.readString(f)).getAsJsonObject())
                            .contains("body"), f + " still moves the body");
                }
            }
        }
    }

    @Test
    void theAdoptedLimbsAreTheOnesTheClipsSwing() {
        Set<String> swung = bonesMoved(CreatureFiles.animations());
        swung.remove("head");   // the head has its own adoption
        assertEquals(SculptLimbAdoption.SWUNG, swung);
    }

    @Test
    void aClawOnASwingingArmHangsFromIt() {
        var parts = parse("""
                [{"name":"body","from":[-6,8,-4],"to":[6,20,4],"colour":"green"},
                 {"name":"armR","from":[-9,10,-2],"to":[-6,20,2],"colour":"green"},
                 {"name":"clawR1","from":[-9,8,-2],"to":[-7,10,0],"colour":"white"}]""");
        assertEquals(Map.of("clawR1", "armR"), SculptLimbAdoption.adoptions(parts));
        var adopted = SculptLimbAdoption.adopt(parts);
        assertEquals("armR", adopted.get(2).parent());
        assertEquals(parts.get(2).from()[1], adopted.get(2).from()[1], "nothing moves at rest");
    }

    @Test
    void aSecondClawRestingOnTheFirstRidesTheArmToo() {
        var parts = parse("""
                [{"name":"body","from":[-6,8,-4],"to":[6,20,4],"colour":"green"},
                 {"name":"armR","from":[-9,10,-2],"to":[-6,20,2],"colour":"green"},
                 {"name":"clawR1","from":[-9,7,-2],"to":[-6,10,1],"colour":"white"},
                 {"name":"clawR2","from":[-9,5,-2],"to":[-7,7,0],"colour":"white"}]""");
        assertEquals(Map.of("clawR1", "armR", "clawR2", "clawR1"), SculptLimbAdoption.adoptions(parts));
    }

    @Test
    void aShoulderPadThatRestsOnTheBodyMoreStaysWithTheBody() {
        var parts = parse("""
                [{"name":"body","from":[-6,8,-4],"to":[6,20,4],"colour":"green"},
                 {"name":"armR","from":[-9,10,-2],"to":[-6,20,2],"colour":"green"},
                 {"name":"pad","from":[-8,18,-3],"to":[-2,21,3],"colour":"red"}]""");
        assertEquals(Map.of(), SculptLimbAdoption.adoptions(parts));
    }

    /** Every corner of every part at rest, as the rig draws it. */
    private static Map<String, float[][]> rest(List<CreatureSculpt.Part> parts) {
        return RigLocomotion.corners(RigTransform.mirrorIntoWorldSpace(parts), Map.of(), null);
    }

    /** The largest move of any corner between two drawings of the same creature at rest. */
    private static float restMove(List<CreatureSculpt.Part> before, List<CreatureSculpt.Part> after) {
        Map<String, float[][]> a = rest(before);
        Map<String, float[][]> b = rest(after);
        float worst = 0f;
        for (var e : a.entrySet()) {
            for (int i = 0; i < 8; i++) {
                for (int k = 0; k < 3; k++) {
                    worst = Math.max(worst, Math.abs(e.getValue()[i][k] - b.get(e.getKey())[i][k]));
                }
            }
        }
        return worst;
    }

    private static CreatureSculpt.Part named(List<CreatureSculpt.Part> parts, String name) {
        return parts.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void aClawOnATiltedArmHangsFromItWithoutMovingAtRest() {
        var parts = parse("""
                [{"name":"body","from":[-6,8,-4],"to":[6,20,4],"colour":"green"},
                 {"name":"armR","from":[-9,10,-2],"to":[-6,20,2],"pivot":[-7.5,20,0],
                  "rotation":[0,0,20],"colour":"green"},
                 {"name":"clawR1","from":[-9,8,-2],"to":[-7,10,0],"colour":"white"}]""");
        var adopted = SculptLimbAdoption.adopt(parts);
        assertEquals("armR", named(adopted, "clawR1").parent());
        assertTrue(restMove(parts, adopted) < 0.01f, "the claw moved at rest: " + restMove(parts, adopted));
    }

    /**
     * The shape a generated creature has: feet hung from the BODY beside legs that are tilted and named
     * for their corner (legFL), toes hung from the foot. Lying down, the legs folded and the feet stayed
     * where they stood, 6.5 px from their legs.
     */
    private static final String SPLAYED = """
            [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"purple"},
             {"name":"legFL","parent":"body","from":[2,3,-7],"to":[5,10,-4],"pivot":[3.5,10,-5.5],
              "rotation":[10,0,-12],"colour":"purple"},
             {"name":"legFR","parent":"body","from":[-5,3,-7],"to":[-2,10,-4],"pivot":[-3.5,10,-5.5],
              "rotation":[10,0,12],"colour":"purple"},
             {"name":"footFL","parent":"body","from":[2,0,-8],"to":[6,3,-4],"colour":"purple"},
             {"name":"footFR","parent":"body","from":[-6,0,-8],"to":[-2,3,-4],"colour":"purple"},
             {"name":"toeFL","parent":"footFL","from":[3,0,-9],"to":[4,1,-8],"colour":"white"},
             {"name":"belly","parent":"body","from":[-4,7,-6],"to":[4,9,6],"colour":"pink"}]""";

    @Test
    void aFootHungFromTheBodyBesideATiltedLegHangsFromTheLeg() {
        var parts = parse(SPLAYED);
        assertEquals(Map.of("footFL", "legFL", "footFR", "legFR"), SculptLimbAdoption.adoptions(parts));
        var adopted = SculptLimbAdoption.adopt(parts);
        assertEquals("footFL", named(adopted, "toeFL").parent(), "the toe still hangs from its foot");
        assertTrue(restMove(parts, adopted) < 0.01f,
                "the creature moved at rest (the foot or the toe that hangs from it): " + restMove(parts, adopted));
        assertSame(adopted, SculptLimbAdoption.adopt(adopted), "a second read adopts nothing");
    }

    @Test
    void aBellyOrAWingBesideALegStaysWithTheBody() {
        var parts = parse("""
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"purple"},
                 {"name":"legFL","from":[2,0,-7],"to":[5,10,-4],"colour":"purple"},
                 {"name":"haunch","from":[2,8,-7],"to":[6,12,-3],"colour":"purple"},
                 {"name":"wingTipL","parent":"body","from":[5,1,-6],"to":[6,9,-5],"colour":"black"}]""");
        assertEquals(Map.of(), SculptLimbAdoption.adoptions(parts),
                "a box beside the top of a leg is the body's, and a wing hinges on its own");
    }

    @Test
    void aSoleThatCarriesTheTailStaysPut() {
        // a snail whose body box is called "foot": the sole under it carries the tail, which stays.
        var parts = parse("""
                [{"name":"foot","from":[-3,0,-10],"to":[3,4,10],"colour":"grey"},
                 {"name":"sole","from":[-2,-1,-8],"to":[2,0,12],"colour":"grey"},
                 {"name":"tail","from":[-1,-1,12],"to":[1,0,16],"colour":"grey"}]""");
        assertFalse(SculptLimbAdoption.adoptions(parts).containsKey("sole"));
    }

    @Test
    void theRigReadsALimbByTheSameRule() {
        for (String n : List.of("legFL", "footFR", "frontPawL", "hoofBR", "armR", "kit_leg_row3", "shin")) {
            assertTrue(SculptLimbAdoption.isLimbName(n), n);
        }
        for (String n : List.of("armorPlate", "clawR1", "fingerL", "kit_spike_row2", "body", "tail")) {
            assertFalse(SculptLimbAdoption.isLimbName(n), n);
        }
    }

    @Test
    void theStarterCatsBackPawsSwingWithItsBackLegs() throws Exception {
        var o = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/starter-library/species/cat/sculpt.json"))).getAsJsonObject();
        var moves = SculptLimbAdoption.adoptions(CreatureSculpt.parseParts(o.getAsJsonArray("parts")));
        assertEquals("armR", moves.get("legR2"));
        assertEquals("armL", moves.get("legL2"));
        assertTrue(moves.keySet().stream().noneMatch(SculptLimbAdoption.SWUNG::contains));
    }

    @Test
    void aCreatureSavedBeforeTheRuleIsAdoptedWhereItIsDrawn() throws Exception {
        // ModelRepository.drawnParts adopts at READ, so a sculpt saved (the starter cat's file is
        // one) is drawn whole; and reading it again changes nothing (an adopted part is no longer a root).
        var o = JsonParser.parseString(Files.readString(
                Path.of("src/main/resources/starter-library/species/cat/sculpt.json"))).getAsJsonObject();
        var drawn = SculptLimbAdoption.adopt(SculptOrientation.faceForward(CreatureSculpt.parseParts(o.getAsJsonArray("parts"))));
        assertEquals("armR", drawn.stream().filter(p -> p.name().equals("legR2")).findFirst().orElseThrow().parent());
        assertEquals("armL", drawn.stream().filter(p -> p.name().equals("legL2")).findFirst().orElseThrow().parent());
        assertTrue(SculptLimbAdoption.adopt(drawn) == drawn, "a second read adopts nothing");
    }
}
