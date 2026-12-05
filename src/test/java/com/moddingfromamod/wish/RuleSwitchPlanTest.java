package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** #203 step 4: a rule as an on/off lamp, the pure half. */
class RuleSwitchPlanTest {

    @Test
    void aLampsRecipeNamesItsRuleAndNothingElseIsALamp() {
        String r = RuleSwitchPlan.recipe("cookie_cloud");
        assertTrue(RuleSwitchPlan.is(r));
        assertEquals("cookie_cloud", RuleSwitchPlan.ruleOf(r));
        assertFalse(RuleSwitchPlan.is("rule:"), "a lamp with no rule is no lamp");
        assertFalse(RuleSwitchPlan.is("starter_jump_boots"));
        assertFalse(RuleSwitchPlan.is("builder:abc"));
        assertFalse(RuleSwitchPlan.is(null));
        assertNull(RuleSwitchPlan.ruleOf("starter_jump_boots"));
    }

    @Test
    void itsNameAndPictureFollowTheSwitch() {
        assertEquals("💡 Cookie cloud: on", RuleSwitchPlan.name("cookie_cloud", true));
        assertEquals("💡 Cookie cloud: off", RuleSwitchPlan.name("cookie_cloud", false));
        assertEquals("Rain of frogs", RuleSwitchPlan.title("rain-of__frogs"));
        assertEquals("Your rule", RuleSwitchPlan.title("  "));
        assertEquals(RuleSwitchPlan.ICON_ON, RuleSwitchPlan.icon(true));
        assertEquals(RuleSwitchPlan.ICON_OFF, RuleSwitchPlan.icon(false));
    }

    @Test
    void theLampsPicturesAreInTheIconLibrary() throws Exception {
        try (var in = RuleSwitchPlanTest.class.getResourceAsStream("/items/icon-library.json")) {
            String lib = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertTrue(lib.contains("\"name\": \"" + RuleSwitchPlan.ICON_ON + "\""));
            assertTrue(lib.contains("\"name\": \"" + RuleSwitchPlan.ICON_OFF + "\""));
        }
    }

    @Test
    void whatModdySaysNamesTheRuleAndTheState() {
        assertTrue(RuleSwitchPlan.switched("cookie_cloud", false).contains("Cookie cloud is off"));
        assertTrue(RuleSwitchPlan.switched("cookie_cloud", true).contains("Cookie cloud is on"));
        assertTrue(RuleSwitchPlan.binned("cookie_cloud").contains("off"));
    }
}
