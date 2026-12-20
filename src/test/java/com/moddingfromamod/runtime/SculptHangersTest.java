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
    void aPartMostlyOutsideTheLegsFootprintStays() {
        var parts = parse("""
                [{"name":"body","from":[-6,10,-6],"to":[6,18,6],"colour":"brown"},
                 {"name":"legL","from":[2,5,-1],"to":[4,10,1],"colour":"brown"},
                 {"name":"mat","from":[-5,4,-5],"to":[5,5,5],"colour":"white"}]""");
        var a = SculptLimbAdoption.adoptions(parts);
        assertFalse(a.containsKey("mat"), "a mat a leg stands on is mostly outside its footprint: " + a);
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
