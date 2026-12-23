package com.moddingfromamod.runtime;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** What is worn on a moving limb is hung from it; what two limbs share, or what the trunk keeps, is not. */
class SculptRidersTest {

    private static List<CreatureSculpt.Part> parse(String json) {
        return CreatureSculpt.parseParts(JsonParser.parseString(json).getAsJsonArray());
    }

    private static final String ARMS = """
            {"name":"body","from":[-6,8,-4],"to":[6,22,4],"colour":"green"},
            {"name":"head","from":[-4,22,-4],"to":[4,30,4],"colour":"green"},
            {"name":"armL","from":[6,8,-2],"to":[10,22,2],"pivot":[8,21,0],"colour":"green"},
            {"name":"armR","from":[-10,8,-2],"to":[-6,22,2],"pivot":[-8,21,0],"colour":"green"}""";

    @Test
    void aBandRoundTheUpperArmAndAStudOnItRideTheArm() {
        var parts = parse("[" + ARMS + """
                ,{"name":"bandR","parent":"body","from":[-10.5,15,-2.5],"to":[-5.5,17,2.5],"colour":"gold"},
                 {"name":"studR","from":[-9,16,-3],"to":[-7,18,-2],"colour":"gold"}]""");
        assertEquals(Map.of("bandR", "armR", "studR", "bandR"), SculptLimbAdoption.adoptions(parts));
        var hung = SculptLimbAdoption.adopt(parts);
        for (int i = 0; i < parts.size(); i++) {
            assertArrayEquals(parts.get(i).from(), hung.get(i).from(), "nothing moves at rest: " + parts.get(i).name());
        }
    }

    @Test
    void aSmileOnASnoutRidesTheHead() {
        var parts = parse("""
                [{"name":"body","from":[-6,4,-6],"to":[6,14,6],"colour":"green"},
                 {"name":"head","from":[-4,14,-6],"to":[4,22,2],"colour":"green"},
                 {"name":"snout","parent":"head","from":[-2,15,-10],"to":[2,19,-6],"colour":"green"},
                 {"name":"smileL","from":[0,15,-10.5],"to":[2,16,-9.5],"colour":"black"}]""");
        assertEquals("snout", SculptLimbAdoption.adoptions(parts).get("smileL"));
    }

    @Test
    void aPartTwoLimbsShareStaysWhereItIs() {
        // a bar held in both hands: hung from either arm, the other would leave it
        var parts = parse("[" + ARMS + """
                ,{"name":"bar","from":[-11,9,-6],"to":[11,10,-2],"colour":"grey"}]""");
        assertFalse(SculptLimbAdoption.adoptions(parts).containsKey("bar"));
    }

    @Test
    void aPatchMostlyOnTheBodyStaysWithTheBody() {
        var parts = parse("[" + ARMS + """
                ,{"name":"patch","from":[-7,12,-5],"to":[-1,16,-4],"colour":"gold"}]""");
        assertFalse(SculptLimbAdoption.adoptions(parts).containsKey("patch"));
    }

    @Test
    void whatTheTrunkKeepsIsNeverARider() {
        // a snail's sole under its foot, with its tail resting on the sole: the limb adoption hangs the sole from
        // the foot and then leaves it with the trunk, so the tail is not left in the air -- and it stays left
        var parts = parse("""
                [{"name":"foot","from":[-4,2,-10],"to":[4,6,0],"colour":"grey"},
                 {"name":"sole","from":[-4,0,-10],"to":[4,2,10],"colour":"grey"},
                 {"name":"tail","from":[-1,2,4],"to":[1,4,10],"colour":"grey"}]""");
        assertFalse(SculptLimbAdoption.adoptions(parts).containsKey("sole"));
    }
}
