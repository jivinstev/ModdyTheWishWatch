package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import com.moddingfromamod.runtime.BedrockAnimation;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptHeadAdoption;
import com.moddingfromamod.runtime.SculptLimbAdoption;
import com.moddingfromamod.runtime.SculptOrientation;
import org.junit.jupiter.api.Test;

/**
 * <b>Synthetic sculpts that came apart in motion, held together</b>: each read the way the game reads a saved
 * creature and put through every motion by {@link RigMotionOracle}. Each one opened on the code before the fix
 * that holds it (the joint, the motion and the gap are in its comment), at the largest angle of that motion.
 */
class RigMotionSculptsTest {

    static List<CreatureSculpt.Part> drawn(String json) {
        var parts = CreatureSculpt.parseParts(JsonParser.parseString(json).getAsJsonArray());
        return SculptLimbAdoption.adopt(SculptHeadAdoption.adopt(SculptOrientation.faceForward(parts)));
    }

    static List<RigMotionOracle.Opening> openings(String json) {
        return RigMotionOracle.check(drawn(json), BedrockAnimation.parseAll(CreatureFiles.animations()));
    }

    static RigMotionOracle.Review review(String json) {
        return RigMotionOracle.review(drawn(json), BedrockAnimation.parseAll(CreatureFiles.animations()));
    }

    /** "part~from" of each opening, for comparing without the widths. */
    static List<String> pairs(List<RigMotionOracle.Opening> os) {
        return os.stream().map(o -> o.part() + "~" + o.from()).sorted().toList();
    }

    /**
     * Shoes that stick out sideways make the rig read the legs as sprawled and hinge them at the inner face of the
     * whole leg, half way down it: sitting down swung each leg's top 3.7 px out of the body. Hinged where the leg
     * meets the body, it sits whole.
     */
    @Test
    void aLegHingedHalfWayDownSitsWithoutComingOffTheBody() {
        String shoes = """
                [{"name":"body","from":[-6,16,-4],"to":[6,30,3],"colour":"blue"},
                 {"name":"head","from":[-5,30,-5],"to":[5,40,4],"colour":"blue"},
                 {"name":"legL","from":[1,4,-2],"to":[5,17,1],"colour":"blue"},
                 {"name":"legR","from":[-5,4,-2],"to":[-1,17,1],"colour":"blue"},
                 {"name":"shoeL","parent":"legL","from":[1,0,-8],"to":[14,4,2],"colour":"red"},
                 {"name":"shoeR","parent":"legR","from":[-14,0,-8],"to":[-1,4,2],"colour":"red"}]""";
        assertEquals(List.of(), openings(shoes));
    }

    /**
     * A wing whose box overlaps the body's side is hinged at the body's edge, at the wing's own middle height,
     * which is outside where the two boxes meet: the top of the beat lifted it 1.3 px off the body.
     */
    @Test
    void aWingHingedOutsideWhereItMeetsTheBodyBeatsWithoutOpening() {
        String wings = """
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"purple"},
                 {"name":"head","from":[-3,12,-13],"to":[3,18,-8],"colour":"purple"},
                 {"name":"legL","from":[1,0,-2],"to":[4,8,1],"colour":"purple"},
                 {"name":"legR","from":[-4,0,-2],"to":[-1,8,1],"colour":"purple"},
                 {"name":"wingL","from":[4,13,-3],"to":[20,15,4],"colour":"purple"},
                 {"name":"wingR","from":[-20,13,-3],"to":[-4,15,4],"colour":"purple"},
                 {"name":"wingLowL","from":[4,8,-3],"to":[12,9,4],"colour":"purple"},
                 {"name":"wingLowR","from":[-12,8,-3],"to":[-4,9,4],"colour":"purple"}]""";
        assertEquals(List.of(), openings(wings));
    }

    /**
     * A head sculpted a pixel above its body and pivoted at its nose: nodding off to sleep about the nose lifted the
     * back of the head 1.9 px off the body. It nods about where it meets the body.
     */
    @Test
    void aHeadPivotedAtItsNoseNodsOffWithoutLiftingOffItsBody() {
        String nod = """
                [{"name":"body","from":[-6,6,-6],"to":[6,16,6],"colour":"pink"},
                 {"name":"head","from":[-4,17,-10],"to":[4,25,-2],"pivot":[0,17,-10],"colour":"pink"},
                 {"name":"legFL","from":[2,0,-5],"to":[4,6,-3],"colour":"pink"},
                 {"name":"legFR","from":[-4,0,-5],"to":[-2,6,-3],"colour":"pink"},
                 {"name":"legBL","from":[2,0,3],"to":[4,6,5],"colour":"pink"},
                 {"name":"legBR","from":[-4,0,3],"to":[-2,6,5],"colour":"pink"}]""";
        assertEquals(List.of(), openings(nod));
    }

    /**
     * A band round the upper arm hung from the body, and a stud on the band hung from nothing: the attack's swing
     * left the band 1.9 px behind its arm. Hung from the arm (the stud from the band), they swing with it.
     */
    @Test
    void aBandAndAStudOnASwingingArmGoWithIt() {
        String bands = """
                [{"name":"body","from":[-6,8,-4],"to":[6,22,4],"colour":"green"},
                 {"name":"head","from":[-4,22,-4],"to":[4,30,4],"colour":"green"},
                 {"name":"legL","from":[1,0,-2],"to":[5,8,2],"colour":"green"},
                 {"name":"legR","from":[-5,0,-2],"to":[-1,8,2],"colour":"green"},
                 {"name":"armL","from":[6,8,-2],"to":[10,22,2],"pivot":[8,21,0],"colour":"green"},
                 {"name":"armR","from":[-10,8,-2],"to":[-6,22,2],"pivot":[-8,21,0],"colour":"green"},
                 {"name":"bandR","parent":"body","from":[-10.5,15,-2.5],"to":[-5.5,17,2.5],"colour":"gold"},
                 {"name":"studR","from":[-9,16,-3],"to":[-7,18,-2],"colour":"gold"}]""";
        assertEquals(List.of(), openings(bands));
    }

    /** What the fixes leave alone: a creature whose joints already hold is drawn and hinged exactly as before. */
    @Test
    void aCreatureWhoseJointsHoldIsLeftExactlyAsItWas() {
        String fine = """
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"green"},
                 {"name":"head","from":[-3,12,-13],"to":[3,18,-8],"colour":"green"},
                 {"name":"legFL","from":[2,0,-7],"to":[4,8,-5],"colour":"green"},
                 {"name":"legFR","from":[-4,0,-7],"to":[-2,8,-5],"colour":"green"},
                 {"name":"legBL","from":[2,0,5],"to":[4,8,7],"colour":"green"},
                 {"name":"legBR","from":[-4,0,5],"to":[-2,8,7],"colour":"green"},
                 {"name":"tail","from":[-1,12,8],"to":[1,14,16],"colour":"green"}]""";
        var parts = CreatureSculpt.parseParts(JsonParser.parseString(fine).getAsJsonArray());
        var placed = drawn(fine);
        assertEquals(parts.size(), placed.size());
        for (int i = 0; i < parts.size(); i++) {
            assertEquals(parts.get(i).parent(), placed.get(i).parent(), parts.get(i).name());
            assertTrue(java.util.Arrays.equals(parts.get(i).from(), placed.get(i).from())
                    && java.util.Arrays.equals(parts.get(i).to(), placed.get(i).to()), parts.get(i).name() + " moved");
        }
        RigAnatomy a = RigAnatomy.of(RigFit.intoRigSpace(placed));
        assertEquals(Map.of(), a.closedJoints(), "no hinge needed moving");
        assertEquals(List.of(), openings(fine));
    }

    // ===================== what is a joint, and what only touches by chance =====================

    /**
     * An arm hung from the body's side that also rests against the shell on its back: the attack swings it 3.9 px
     * away from the shell, which is what an arm does. On {@code main} the oracle counted the shell (the biggest
     * box the arm touches) as a joint and failed it; the arm's own chain (the body it hangs from) never opens, so
     * that is a chance contact parting: a warning, not a failure.
     */
    @Test
    void anArmThatRestsAgainstAShellSwingsAwayFromItWithAWarningNotAFailure() {
        String shell = """
                [{"name":"body","from":[-12,14,-9],"to":[12,33,4],"colour":"green"},
                 {"name":"shell","from":[-13,15,2],"to":[13,34,10],"colour":"brown"},
                 {"name":"head","from":[-6,33,-8],"to":[6,43,2],"colour":"green"},
                 {"name":"legL","from":[3,0,-7],"to":[12,15,4],"colour":"green"},
                 {"name":"legR","from":[-12,0,-7],"to":[-3,15,4],"colour":"green"},
                 {"name":"armL","from":[12,20,-7],"to":[19,33,3],"colour":"green"},
                 {"name":"armR","from":[-19,20,-7],"to":[-12,33,3],"colour":"green"}]""";
        RigMotionOracle.Review r = review(shell);
        assertEquals(List.of(), r.failures());
        assertEquals(List.of("armR~shell"), pairs(r.warnings()), "the arm parts from the shell: " + r.warnings());
        assertEquals(RigMotionOracle.Contact.CHANCE, r.warnings().get(0).contact());
        assertTrue(r.warnings().get(0).px() > 3f, r.warnings().toString());
    }

    /**
     * The guard: a wing hung from the body that does not touch it, its root resting only on the folded hind leg
     * beside it. Its own chain never touches it, so the leg is all that holds it, and the beat lifts it 1.6 px off:
     * it hangs from nothing, a failure (as it was on {@code main}, where the leg was its joint).
     */
    @Test
    void aWingWhoseRootRestsOnlyOnALegHangsFromNothingAndFails() {
        String hung = """
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"purple"},
                 {"name":"head","from":[-3,12,-13],"to":[3,18,-8],"colour":"purple"},
                 {"name":"legFL","from":[1,0,-6],"to":[4,8,-3],"colour":"purple"},
                 {"name":"legFR","from":[-4,0,-6],"to":[-1,8,-3],"colour":"purple"},
                 {"name":"hindLegL","from":[5,3,1],"to":[10,14,8],"colour":"purple"},
                 {"name":"hindLegR","from":[-10,3,1],"to":[-5,14,8],"colour":"purple"},
                 {"name":"wingL","from":[7,14,2],"to":[18,15,6],"colour":"purple"},
                 {"name":"wingR","from":[-18,14,2],"to":[-7,15,6],"colour":"purple"}]""";
        List<RigMotionOracle.Opening> f = openings(hung);
        assertEquals(List.of("wingL~hindLegL", "wingR~hindLegR"), pairs(f), f.toString());
        for (RigMotionOracle.Opening o : f) {
            assertEquals(RigMotionOracle.Contact.HANGS_FROM_NOTHING, o.contact(), o.toString());
            assertTrue(o.px() > 1f, o.toString());
        }
    }
}
