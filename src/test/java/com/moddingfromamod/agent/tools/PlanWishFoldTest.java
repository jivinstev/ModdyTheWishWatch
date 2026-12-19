package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * {@code plan_wish} carries the calls that used to follow it in a turn of their own: the spot it confirms (as
 * {@code conjure_at} did), how the bar moves (no {@code set_status} for a one-step plan) and its lookups. Measured on
 * Muse Wonder, those turns each re-read the whole context.
 */
class PlanWishFoldTest {

    @Test
    void aThingThatAppearsHasItsSpotLockedAndNeedsNoConjureAt() {
        for (String kind : new String[] {"creature", "building", "picture", "event"}) {
            String note = PlanWishTool.spotNote(true, kind);
            assertTrue(note.contains("LOCKED") && note.contains("no conjure_at"), kind + ": " + note);
            assertTrue(note.contains("`up`") && note.contains("`at`"), "the two reasons to move it: " + note);
        }
    }

    @Test
    void anItemOrNoSpotOrNoKindSaysNothingAboutTheSpot() {
        assertEquals("", PlanWishTool.spotNote(true, "item"));
        assertEquals("", PlanWishTool.spotNote(true, "other"));
        assertEquals("", PlanWishTool.spotNote(false, "creature"));
        assertEquals("", PlanWishTool.spotNote(true, null));
    }

    @Test
    void aOneStepPlanIsToldNotToSpendASetStatus() {
        String one = PlanWishTool.stepsNote(1);
        assertTrue(one.contains("`status`") && one.contains("not with set_status"), one);
        String three = PlanWishTool.stepsNote(3);
        assertTrue(three.contains("set_status") && three.contains("`step`") && three.contains("step 2"), three);
        assertFalse(three.contains("not with set_status"), three);
    }

    @Test
    void theSchemaOffersFindAndStatus() {
        var props = new PlanWishTool().inputSchema().getAsJsonObject("properties");
        assertTrue(props.has("find") && props.has("status"), props.keySet().toString());
    }
}
