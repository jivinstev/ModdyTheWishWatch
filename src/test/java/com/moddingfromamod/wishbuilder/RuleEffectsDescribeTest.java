package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import com.google.gson.JsonParser;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * A Builder rule's lamp is called by what the rule does, never the Builder's "new rule": two rules in his Wish Bag
 * used to read the same, and a player could not tell which lamp switched which.
 */
class RuleEffectsDescribeTest {

    @Test
    void aRuleIsDescribedByWhatItDoesAndWhen() {
        assertEquals("Bounce up high when I jump", RuleEffects.describe("when:jumps", "rule:bounce", ""));
        assertEquals("Fireworks at sunrise", RuleEffects.describe("when:sunrise", "rule:fireworks", ""));
        assertEquals("A happy tune every 10 seconds", RuleEffects.describe("when:every", "rule:music", ""));
        assertEquals("Drops a cake when a cow is defeated",
                RuleEffects.describe("when:mob_dies", "rule:cake", "mob:minecraft:cow"));
        assertEquals("It wears a gold hat when a zombie appears",
                RuleEffects.describe("when:mob_spawns", "rule:hat", "mob:minecraft:zombie"));
    }

    @Test
    void anUnknownEffectIsBlankAndAnUnknownTriggerIsTheEffectAlone() {
        assertEquals("", RuleEffects.describe("when:jumps", "rule:no_such_effect", ""));
        assertEquals("Sparkles", RuleEffects.describe("when:no_such_trigger", "rule:sparkles", ""));
    }

    @Test
    void everyBuilderRuleHasItsOwnLampWords() {
        Set<String> seen = new HashSet<>();
        for (String when : RuleEffects.TRIGGERS) {
            for (RuleEffects.Effect e : RuleEffects.ALL) {
                if (!e.fits(when)) {
                    continue;
                }
                String who = RuleEffects.MOB_TRIGGERS.contains(when) ? "mob:minecraft:cow" : "";
                String words = RuleEffects.describe("when:" + when, "rule:" + e.id(), who);
                assertNotEquals("", words, when + " " + e.id());
                assertEquals(true, seen.add(words), "two rules read the same: " + words);
            }
        }
    }

    @Test
    void aRulesLampReadsWhatItDoesAndHisNameWhenHeGaveOne() {
        BuilderSpec jump = BuilderSpec.read(JsonParser.parseString(
                "{\"builder\":1,\"kind\":\"rule\",\"opts\":{\"when\":\"when:jumps\",\"does\":\"rule:bounce\"}}").getAsJsonObject());
        assertEquals("Bounce up high when I jump", BuilderMake.ruleLabel(jump));
        assertEquals("Moon boots", BuilderMake.ruleLabel(jump.withName("Moon boots")));
    }
}
