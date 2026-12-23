package com.moddingfromamod.runtime;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** What hangs under a leg's end, though wider than the leg, goes where the leg goes. */
public class SculptHangersTest {

    private static List<CreatureSculpt.Part> parse(String json) {
        return CreatureSculpt.parseParts(JsonParser.parseString(json).getAsJsonArray());
    }

    /**
     * The measured shape: a sock 2 px over the end of a thin leg and bigger than it, a shoe flush under the sock and
     * bigger again, a toe on the shoe's front and a stripe round it. All of them hang from nothing. (Whole units: a
     * sculpt's boxes are.)
     */
    public static final String FEET = """
            [{"name":"body","from":[-6,10,-6],"to":[6,18,6],"colour":"brown"},
             {"name":"legL","from":[2,5,-1],"to":[4,10,1],"colour":"brown"},
             {"name":"sockL","from":[1,3,-1],"to":[4,7,1],"colour":"white"},
             {"name":"shoeL","from":[1,0,-2],"to":[4,3,2],"colour":"red"},
             {"name":"toeL","from":[1,0,2],"to":[4,1,3],"colour":"red"},
             {"name":"stripeL","from":[0,1,-3],"to":[5,2,3],"colour":"white"},
             {"name":"legR","from":[-4,5,-1],"to":[-2,10,1],"colour":"brown"},
             {"name":"sockR","from":[-4,3,-1],"to":[-1,7,1],"colour":"white"},
             {"name":"shoeR","from":[-4,0,-2],"to":[-1,3,2],"colour":"red"},
             {"name":"toeR","from":[-4,0,2],"to":[-1,1,3],"colour":"red"},
             {"name":"stripeR","from":[-5,1,-3],"to":[0,2,3],"colour":"white"}]""";

    /**
     * The measured hedgehog's left foot (stored px), and its mirror: a narrow ankle sock, a shoe four times its
     * footprint flush under it (only a quarter of the shoe lies under the sock), a toe and a stripe on the shoe.
     */
    public static final String WIDE_SHOE = """
            [{"name":"body","from":[-14,16,-14],"to":[14,26,4],"colour":"brown"},
             {"name":"legL","from":[3,9,-7],"to":[7,16,-2],"colour":"brown"},
             {"name":"sockL","from":[2,6,-8],"to":[8,11,-1],"colour":"white"},
             {"name":"shoeL","from":[2,0,-15],"to":[13,6,1],"colour":"red"},
             {"name":"shoeToeL","from":[3,0,-17],"to":[13,4,-13],"colour":"red"},
             {"name":"shoeStripeL","from":[5,0,-16],"to":[7,7,1],"colour":"white"},
             {"name":"legR","from":[-7,9,-7],"to":[-3,16,-2],"colour":"brown"},
             {"name":"sockR","from":[-8,6,-8],"to":[-2,11,-1],"colour":"white"},
             {"name":"shoeR","from":[-13,0,-15],"to":[-2,6,1],"colour":"red"},
             {"name":"shoeToeR","from":[-13,0,-17],"to":[-3,4,-13],"colour":"red"},
             {"name":"shoeStripeR","from":[-7,0,-16],"to":[-5,7,1],"colour":"white"}]""";

    @Test
    void aShoeFarWiderThanTheAnkleAboveItHangsFromTheLegToo() {
        Map<String, String> want = new LinkedHashMap<>();
        for (String s : new String[]{"L", "R"}) {
            want.put("sock" + s, "leg" + s);
            want.put("shoe" + s, "sock" + s);
            want.put("shoeToe" + s, "shoe" + s);
            want.put("shoeStripe" + s, "shoe" + s);
        }
        assertEquals(new java.util.TreeMap<>(want), new java.util.TreeMap<>(SculptLimbAdoption.adoptions(parse(WIDE_SHOE))));
    }

    /**
     * A second measured sculpt (stored px): two shoes the same size touching SIDE BY SIDE at x=0, each under its own
     * leg, a thin sock inside each leg's bottom, a stripe hung from each shoe.
     */
    public static final String TWO_SHOES = """
            [{"name":"legL","from":[-6,3,-2],"to":[-1,9,2],"colour":"brown"},
             {"name":"legR","from":[1,3,-2],"to":[6,9,2],"colour":"brown"},
             {"name":"sockL","from":[-6,3,-3],"to":[-1,4,3],"colour":"white"},
             {"name":"sockR","from":[1,3,-3],"to":[6,4,3],"colour":"white"},
             {"name":"shoeL","from":[-7,0,-6],"to":[0,3,3],"colour":"red"},
             {"name":"shoeR","from":[0,0,-6],"to":[7,3,3],"colour":"red"},
             {"name":"shoeStripeL","parent":"shoeL","from":[-7,1,-6],"to":[0,2,-5],"colour":"white"},
             {"name":"shoeStripeR","parent":"shoeR","from":[0,1,-6],"to":[7,2,-5],"colour":"white"}]""";

    /** The leg a part's chain reaches, following the adoptions, then the stored parents. */
    private static String legAbove(String name, Map<String, String> adopted, List<CreatureSculpt.Part> parts) {
        Map<String, String> parent = new LinkedHashMap<>();
        parts.forEach(p -> parent.put(p.name(), p.parent()));
        String at = name;
        for (int i = 0; at != null && i < 10; i++) {
            if (at.startsWith("leg")) {
                return at;
            }
            at = adopted.containsKey(at) ? adopted.get(at) : parent.get(at);
        }
        return null;
    }

    @Test
    void twoShoesSideBySideEachHangFromTheirOwnLeg() {
        var parts = parse(TWO_SHOES);
        var a = SculptLimbAdoption.adoptions(parts);
        for (String s : new String[]{"L", "R"}) {
            assertEquals("leg" + s, legAbove("shoe" + s, a, parts), "shoe" + s + " under its own leg: " + a);
            assertEquals("leg" + s, legAbove("sock" + s, a, parts), "sock" + s + " under its own leg: " + a);
            assertEquals("leg" + s, legAbove("shoeStripe" + s, a, parts), "stripe with its shoe: " + a);
        }
    }

    /**
     * A biped whose arms hang down so each hand, resting on its arm's end, has its top at the thigh's bottom and its
     * footprint over most of the thigh's; a claw on the hand. The hand passes the under-a-leg test, but it is the arm's.
     */
    public static final String HAND_BY_THIGH = """
            [{"name":"body","from":[-6,12,-4],"to":[6,22,4],"colour":"green"},
             {"name":"thighL","from":[1,6,-1],"to":[6,12,1],"colour":"green"},
             {"name":"thighR","from":[-6,6,-1],"to":[-1,12,1],"colour":"green"},
             {"name":"armL","from":[6,8,-2],"to":[10,20,2],"colour":"green"},
             {"name":"armR","from":[-10,8,-2],"to":[-6,20,2],"colour":"green"},
             {"name":"handL","from":[3,4,-2],"to":[10,8,2],"colour":"tan"},
             {"name":"handR","from":[-10,4,-2],"to":[-3,8,2],"colour":"tan"},
             {"name":"clawHandL1","from":[8,2,-1],"to":[10,4,1],"colour":"white"}]""";

    @Test
    void aHandAtTheThighsBottomStaysWithItsArm() {
        var parts = parse(HAND_BY_THIGH);
        var a = SculptLimbAdoption.adoptions(parts);
        assertEquals("armL", legAbove2("handL", a, parts), "the hand is the arm's: " + a);
        assertEquals("armR", legAbove2("handR", a, parts), "the hand is the arm's: " + a);
        assertEquals("armL", legAbove2("clawHandL1", a, parts), "its claw goes with it: " + a);
    }

    /** The arm or leg a part's chain reaches, following the adoptions, then the stored parents. */
    private static String legAbove2(String name, Map<String, String> adopted, List<CreatureSculpt.Part> parts) {
        Map<String, String> parent = new LinkedHashMap<>();
        parts.forEach(p -> parent.put(p.name(), p.parent()));
        String at = name;
        for (int i = 0; at != null && i < 10; i++) {
            if (at.startsWith("arm") || at.startsWith("thigh")) {
                return at;
            }
            at = adopted.containsKey(at) ? adopted.get(at) : parent.get(at);
        }
        return null;
    }

    @Test
    void aSockAShoeAndWhatSitsOnTheShoeHangFromTheLeg() {
        Map<String, String> want = new LinkedHashMap<>();
        for (String s : new String[]{"L", "R"}) {
            want.put("sock" + s, "leg" + s);
            want.put("shoe" + s, "sock" + s);
            want.put("toe" + s, "shoe" + s);
            want.put("stripe" + s, "shoe" + s);
        }
        assertEquals(new java.util.TreeMap<>(want), new java.util.TreeMap<>(SculptLimbAdoption.adoptions(parse(FEET))));
    }

    @Test
    void hangingThemChangesNothingAtRest() {
        var parts = parse(FEET);
        var hung = SculptLimbAdoption.adopt(parts);
        var before = SculptLimbAdoption.restCorners(parts);
        var after = SculptLimbAdoption.restCorners(hung);
        for (var e : before.entrySet()) {
            for (int i = 0; i < 8; i++) {
                assertArrayEquals(e.getValue()[i], after.get(e.getKey())[i], 1e-4f, e.getKey());
            }
        }
        assertEquals("legL", hung.stream().filter(p -> p.name().equals("sockL")).findFirst().orElseThrow().parent());
    }

    @Test
    void aPartUnderTwoLegsStaysWhereItIs() {
        var parts = parse("""
                [{"name":"body","from":[-5,6,-6],"to":[5,14,6],"colour":"brown"},
                 {"name":"legL","from":[0,3,-3],"to":[2,5,3],"colour":"brown"},
                 {"name":"legR","from":[-2,3,-3],"to":[0,5,3],"colour":"brown"},
                 {"name":"board","from":[-2,1,-3],"to":[2,3,3],"colour":"white"}]""");
        assertFalse(SculptLimbAdoption.adoptions(parts).containsKey("board"));
    }

    @Test
    void aPartThatOnlyMeetsTheLegsCornerStays() {
        var parts = parse("""
                [{"name":"body","from":[-6,10,-6],"to":[6,18,6],"colour":"brown"},
                 {"name":"legL","from":[2,5,-1],"to":[4,10,1],"colour":"brown"},
                 {"name":"rock","from":[3,2,0],"to":[8,5,5],"colour":"grey"}]""");
        var a = SculptLimbAdoption.adoptions(parts);
        assertFalse(a.containsKey("rock"), "a quarter of the leg's footprint is no contact face: " + a);
    }

    @Test
    void theRuleItself() {
        var parts = parse(FEET);
        Map<String, CreatureSculpt.Part> byName = new LinkedHashMap<>();
        parts.forEach(p -> byName.put(p.name(), p));
        var box = SculptLimbAdoption.restCorners(parts);
        assertEquals("legL", SculptHangers.under("sockL", byName, Map.of(), box));
        assertEquals(null, SculptHangers.under("shoeL", byName, Map.of(), box), "under a sock that hangs from nothing");
        assertEquals("sockL", SculptHangers.under("shoeL", byName, Map.of("sockL", "legL"), box));
        assertEquals(null, SculptHangers.under("body", byName, Map.of(), box));
        assertTrue(SculptHangers.isLeg(byName.get("legL")));
        assertFalse(SculptHangers.isLeg(parse("[{\"name\":\"armL\",\"from\":[0,0,0],\"to\":[1,1,1]}]").get(0)));
    }
}
