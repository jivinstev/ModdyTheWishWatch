package com.moddingfromamod.wish;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.player.PlayerPowers;
import org.junit.jupiter.api.Test;

/** A power given forever is an on/off lamp in his Wish Bag, as a rule is: the pure half. */
class PowerSwitchPlanTest {

    private static PlayerPowers.Spec p(String id) {
        return PlayerPowers.find(id);
    }

    @Test
    void aLampsRecipeNamesItsPower() {
        String r = PowerSwitchPlan.recipe("no_fall_damage");
        assertTrue(PowerSwitchPlan.is(r));
        assertEquals("no_fall_damage", PowerSwitchPlan.powerOf(r));
        assertFalse(PowerSwitchPlan.is("power:"), "a lamp with no power is no lamp");
        assertFalse(PowerSwitchPlan.is(RuleSwitchPlan.recipe("no_fall_damage")), "a rule's lamp is not a power's");
        assertFalse(PowerSwitchPlan.is(null));
        assertNull(PowerSwitchPlan.powerOf("starter_jump_boots"));
    }

    @Test
    void itsNameSaysItIsAPowerAndWhichOne() {
        assertEquals("💡 Power: No fall damage (on)", PowerSwitchPlan.name(p("no_fall_damage"), PlayerPowers.Level.NORMAL, true));
        assertEquals("💡 Power: No fall damage (off)", PowerSwitchPlan.name(p("no_fall_damage"), PlayerPowers.Level.NORMAL, false));
        assertEquals("Super jump", PowerSwitchPlan.title(p("jump"), PlayerPowers.Level.SUPER), "how strong, when he asked");
        assertEquals("Extra giant", PowerSwitchPlan.title(p("giant"), PlayerPowers.Level.EXTRA));
        assertEquals("No fall damage", PowerSwitchPlan.title(p("no_fall_damage"), PlayerPowers.Level.SUPER),
                "a power with no strength to it is never super");
        assertEquals("Never die", PowerSwitchPlan.title(p("never_die"), PlayerPowers.Level.SUPER));
    }

    @Test
    void everyPowerButAResetHasALamp() {
        for (String id : PlayerPowers.names()) {
            assertEquals(!id.equals("normal_size"), PowerSwitchPlan.hasLamp(p(id)), id);
        }
        assertFalse(PowerSwitchPlan.hasLamp(null));
    }

    @Test
    void powersThatSetTheSameThingConflictAndNoOthers() {
        assertTrue(PowerSwitchPlan.conflicts(p("giant"), p("tiny")), "two sizes");
        assertTrue(PowerSwitchPlan.conflicts(p("tiny"), p("normal_size")), "a size and the reset");
        assertTrue(PowerSwitchPlan.conflicts(p("no_fall_damage"), p("heavy_falls")), "one attribute");
        assertFalse(PowerSwitchPlan.conflicts(p("no_fall_damage"), p("jump")), "two powers he can have at once");
        assertFalse(PowerSwitchPlan.conflicts(p("giant"), p("fast")));
        assertFalse(PowerSwitchPlan.conflicts(p("giant"), p("giant")), "never itself");
        assertFalse(PowerSwitchPlan.conflicts(p("giant"), null));
    }

    @Test
    void whatModdySaysNamesThePowerAndTheState() {
        assertTrue(PowerSwitchPlan.switched("No fall damage", false).contains("No fall damage is off"));
        assertTrue(PowerSwitchPlan.switched("No fall damage", true).contains("No fall damage is on"));
        assertTrue(PowerSwitchPlan.binned("No fall damage").contains("off"));
        assertTrue(PowerSwitchPlan.pinned("No fall damage").contains("Wish Bag"));
    }
}
