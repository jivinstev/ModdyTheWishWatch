package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.TreeSet;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/**
 * A making call's {@code step}: which numbers move the bar, which do not, what the agent is told, and which tools
 * take the field. Each risk named when it was proposed has a case: a wrong number, a skipped number, a number past
 * the plan, a number behind the bar, and {@code set_status} applying a step twice.
 */
class PlanStepTest {

    private static JsonObject json(String s) {
        return JsonParser.parseString(s).getAsJsonObject();
    }

    @Test
    void readsAWholeNumberFromOneAndNothingElse() {
        assertEquals(PlanStep.NONE, PlanStep.read(json("{}")));
        assertEquals(PlanStep.NONE, PlanStep.read(null));
        assertEquals(2, PlanStep.read(json("{\"step\":2}")));
        assertEquals(2, PlanStep.read(json("{\"step\":\"2\"}")), "a number sent as text is still the number");
        assertEquals(3, PlanStep.read(json("{\"step\":3.0}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":2.5}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":0}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":-1}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":\"two\"}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":{\"n\":2}}")));
        assertEquals(-1, PlanStep.read(json("{\"step\":[2]}")));
    }

    @Test
    void theNextStepMovesTheBarAndSaysNothing() {
        PlanStep.Move m = PlanStep.resolve(2, 3, 1);
        assertTrue(m.moves());
        assertEquals(2, m.to());
        assertEquals("", m.note());
    }

    @Test
    void noStepAskedMovesNothingAndSaysNothing() {
        PlanStep.Move m = PlanStep.resolve(PlanStep.NONE, 3, 1);
        assertFalse(m.moves());
        assertEquals("", m.note());
    }

    @Test
    void aSkippedStepIsWhereTheAgentSaysItIs() {
        // 1 → 3: the agent is starting step 3 (step 2 needed no call of its own); the bar follows it
        PlanStep.Move m = PlanStep.resolve(3, 3, 1);
        assertEquals(3, m.to());
        assertEquals("", m.note());
    }

    @Test
    void aStepPastThePlanShowsTheLastStepNeverDone() {
        PlanStep.Move m = PlanStep.resolve(5, 2, 1);
        assertEquals(2, m.to(), "clamped to the last step: only finish_building fills the bar");
        assertTrue(m.note().contains("2 steps"), m.note());
        assertTrue(m.note().contains("finish_building"), m.note());
    }

    @Test
    void aStepBehindTheBarLeavesItAndSaysWhy() {
        PlanStep.Move m = PlanStep.resolve(1, 3, 2);
        assertFalse(m.moves(), "the bar never goes back");
        assertTrue(m.note().contains("step 2"), m.note());
    }

    @Test
    void theStepTheBarIsOnAlreadyIsQuiet() {
        PlanStep.Move m = PlanStep.resolve(2, 3, 2);
        assertFalse(m.moves());
        assertEquals("", m.note());
    }

    @Test
    void aNumberThatIsNotAStepMovesNothingAndSaysSo() {
        PlanStep.Move m = PlanStep.resolve(-1, 3, 1);
        assertFalse(m.moves());
        assertTrue(m.note().contains("did not move"), m.note());
    }

    @Test
    void aWishWithNoPlanMovesNothingAndSaysSo() {
        PlanStep.Move m = PlanStep.resolve(2, 0, 0);
        assertFalse(m.moves());
        assertTrue(m.note().contains("plan_wish"), m.note());
    }

    @Test
    void setStatusIsNotACarrierSoAStepIsNeverAppliedTwice() {
        assertFalse(PlanStep.TOOLS.contains("set_status"));
        assertFalse(PlanStep.TOOLS.contains("plan_wish"));
        assertFalse(PlanStep.TOOLS.contains("finish_building"));
    }

    @Test
    void everyCarrierDeclaresStepAndEveryToolThatDeclaresItIsACarrier() {
        Set<String> declared = new TreeSet<>();
        Set<String> names = new TreeSet<>();
        for (McpTool t : WishAgent.buildTools().all()) {
            names.add(t.name());
            JsonObject props = t.inputSchema().getAsJsonObject("properties");
            if (props != null && props.has(PlanStep.FIELD) && !"set_status".equals(t.name())) {
                declared.add(t.name());
            }
        }
        assertTrue(names.containsAll(PlanStep.TOOLS), "a carrier that is not a tool: " + PlanStep.TOOLS);
        assertEquals(new TreeSet<>(PlanStep.TOOLS), declared,
                "McpProtocol reads `step` only from PlanStep.TOOLS: a tool that declares it must be listed, "
                        + "and a listed tool must declare it");
    }
}
