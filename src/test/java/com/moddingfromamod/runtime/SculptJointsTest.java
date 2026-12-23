package com.moddingfromamod.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** A moving limb's root reaches into what it hangs from, as far as that part hides it. */
class SculptJointsTest {

    private static List<CreatureSculpt.Part> parse(String json) {
        return CreatureSculpt.parseParts(JsonParser.parseString(json).getAsJsonArray());
    }

    private static CreatureSculpt.Part named(List<CreatureSculpt.Part> parts, String name) {
        return parts.stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void aTailThatOnlyJustReachesTheBodyIsLengthenedIntoIt() {
        // one unit into the body: a sway opens a wedge at the root from the first degree
        var parts = parse("""
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"green"},
                 {"name":"tail","from":[-1,11,7],"to":[1,13,16],"colour":"green"}]""");
        assertEquals(Map.of("tail", 1f), SculptJoints.extensions(parts));
        var closed = SculptJoints.close(parts);
        assertArrayEquals(new float[]{-1, 11, 6}, named(closed, "tail").from(), "two units in, at the root end only");
        assertArrayEquals(new float[]{1, 13, 16}, named(closed, "tail").to(), "the tip stays where it was");
        assertArrayEquals(named(parts, "tail").pivot(), named(closed, "tail").pivot(), "it turns where it turned");
        assertSame(named(parts, "body"), named(closed, "body"));
    }

    @Test
    void aTiltedTailReachesInAlongItsOwnAxis() {
        // turned 20 degrees about Y: its root end still goes one unit into the body, measured along the tail
        var parts = parse("""
                [{"name":"body","from":[-6,8,-8],"to":[6,16,8],"colour":"green"},
                 {"name":"tail","from":[-1,11,7],"to":[1,13,16],"pivot":[0,12,7],"rotation":[0,20,0],"colour":"green"}]""");
        Map<String, Float> ext = SculptJoints.extensions(parts);
        assertTrue(ext.containsKey("tail") && ext.get("tail") > 0.5f, ext.toString());
        var tail = named(SculptJoints.close(parts), "tail");
        assertEquals(7f - ext.get("tail"), tail.from()[2], 1e-4f, "lengthened at its own root end");
        assertArrayEquals(new float[]{-1, 11}, new float[]{tail.from()[0], tail.from()[1]});
        assertArrayEquals(new float[]{1, 13, 16}, tail.to());
    }

    @Test
    void aLimbTheParentCannotHideIsLeftAsItIs() {
        // a head wider than the body it sits a pixel above: lengthened, it would show under its chin
        var parts = parse("""
                [{"name":"body","from":[-3,6,-3],"to":[3,16,3],"colour":"pink"},
                 {"name":"head","from":[-6,17,-6],"to":[6,27,6],"colour":"pink"}]""");
        assertEquals(Map.of(), SculptJoints.extensions(parts));
        assertSame(parts, SculptJoints.close(parts));
    }

    @Test
    void aLimbSeatedFlushOrDeepIsLeftAsItIs() {
        var parts = parse("""
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"green"},
                 {"name":"tail","from":[-1,11,8],"to":[1,13,16],"colour":"green"},
                 {"name":"armL","from":[5,8,-2],"to":[8,16,1],"colour":"green"},
                 {"name":"wingR","from":[-12,12,-2],"to":[-2,13,4],"colour":"green"}]""");
        assertEquals(Map.of(), SculptJoints.extensions(parts),
                "flush (tail, arm) is how creatures are built; three units in (wing) is deep enough");
    }

    @Test
    void aWalkingLegIsNeverLengthened() {
        // its hip is the top of its box where it meets the body: a longer leg would step differently
        var parts = parse("""
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"green"},
                 {"name":"legFL","from":[2,0,-7],"to":[4,9,-5],"colour":"green"}]""");
        assertEquals(Map.of(), SculptJoints.extensions(parts));
    }

    @Test
    void theRigDrawsTheLengthenedLimbWhereverTheCreatureIsPlaced() {
        var parts = parse("""
                [{"name":"body","from":[-5,8,-8],"to":[5,16,8],"colour":"green"},
                 {"name":"tail","from":[-1,11,7],"to":[1,13,16],"colour":"green"}]""");
        var placed = SculptLimbAdoption.adopt(parts);
        assertEquals(6f, named(placed, "tail").from()[2], 0.01f);
        assertTrue(SculptLimbAdoption.adopt(placed) == placed || named(SculptLimbAdoption.adopt(placed), "tail")
                .from()[2] == 6f, "a second pass changes nothing");
    }
}
