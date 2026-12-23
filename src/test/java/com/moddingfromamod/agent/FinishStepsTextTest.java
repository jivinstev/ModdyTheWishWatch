package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.worker.WorkerPrompt;
import org.junit.jupiter.api.Test;

/**
 * <b>The wish's last steps are one call each, and the text the model reads says so</b>, under the default
 * ({@code tooldesc} short). Measured with the step merge in: the model still taught a button with add_template and
 * THEN called finish_wish, and still called set_status straight after plan_wish or conjure_at, each a whole turn
 * (2.5 to 4 s) of every wish, though finish_wish takes the `template` and plan_wish and the making tools take a
 * `status`.
 */
class FinishStepsTextTest {

    private static String served(String tool) {
        for (McpTool t : WishAgent.buildTools().all()) {
            if (t.name().equals(tool)) {
                return ToolDescriptions.served(t, ToolDescriptions.variant()).replace("\n", " ");
            }
        }
        throw new AssertionError("no tool " + tool);
    }

    @Test
    void finishWishSaysToPassTheTemplateHere() {
        String d = served("finish_wish");
        assertTrue(d.contains("Pass it HERE, in `template`") && d.contains("not an add_template and then this"), d);
    }

    @Test
    void addTemplateIsForTeachingOutsideTheEndOfAWish() {
        String d = served("add_template");
        assertTrue(d.contains("OUTSIDE the end of a wish") && d.contains("finish_building's `template`")
                && d.contains("finish_wish's `template`"), d);
    }

    @Test
    void setStatusSaysThePlanAndTheMakingToolsCarryAStatus() {
        String d = served("set_status");
        assertTrue(d.contains("plan_wish's `status`") && d.contains("making tool's own `status`")
                && d.contains("never call this straight after plan_wish, conjure_at or a making call"), d);
    }

    @Test
    void theBriefTeachesACommandWishInFinishWish() {
        String p = WorkerPrompt.text().replace("\n", " ").replaceAll(" +", " ");
        assertTrue(p.contains("teach it in finish_wish's `template`"), "a command wish is taught at its end");
        assertTrue(!p.contains("Teach the watch with add_template"), "the brief's last word still sends it to add_template");
    }
}
