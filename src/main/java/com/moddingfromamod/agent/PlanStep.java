package com.moddingfromamod.agent;

import java.util.Set;

import com.google.gson.JsonObject;

/**
 * <b>A making call's {@code step}</b>: which step of the plan this call STARTS, so his progress bar moves in the
 * same turn as the work and a plan of several steps needs no {@code set_status} turn between them.
 *
 * <p>Measured before this (9 real Wonder wishes, 2026-12-19): with the plan's lookups and the button folded, the
 * turns left were a {@code set_status} as step 2 started, in 3 of the 9, about 3.4 s each. {@code McpProtocol}
 * reads the field when the call arrives, beside the ride-along {@code status} ({@code ToolNarrator}), and moves the
 * bar through {@code WishProgress.startStep}, the same path {@code set_status}'s own {@code step} takes;
 * {@code set_status} keeps its own field and is not read here, so a step is never applied twice.
 *
 * <p>The bar never claims progress the agent did not name, and never goes back: a step past the plan shows the last
 * step (never "done", which only {@code finish_building} says), a step behind the bar leaves it where it is, and a
 * step that is not a whole number from 1 moves nothing. Each of those is said back to the agent in one line, so it
 * learns the plan's real size rather than repeating the slip. Pure, so {@code PlanStepTest} pins every case.
 */
public final class PlanStep {

    private PlanStep() {
    }

    /** The field. */
    public static final String FIELD = "step";

    /**
     * The tools that take {@code step}: the making tools. Not {@code set_status}, which applies its own.
     * {@code PlanStepTest} holds this list and the tools' schemas to each other.
     */
    public static final Set<String> TOOLS = Set.of(
            "build_structure", "sculpt_creature", "paint_surface", "paint_creature", "author_datapack",
            "define_creature", "modify_mob", "make_item", "stage_event", "apply_effect", "modify_player");

    /** The schema text, once, so every making tool says the same thing. */
    public static final String DESCRIPTION = "If you called plan_wish with several steps: the step this call "
            + "STARTS (2, 3…). Moves his progress bar in this same turn, so no set_status is needed.";

    /** Add {@code step} to a making tool's schema. */
    public static void addTo(JsonObject schema) {
        Schemas.prop(schema, FIELD, "integer", DESCRIPTION);
    }

    /** No step was asked for. */
    public static final int NONE = 0;

    /** Where the bar goes ({@code to}, or -1 for "it does not move") and what the agent is told ("" for nothing). */
    public record Move(int to, String note) {
        public boolean moves() {
            return to > 0;
        }
    }

    /** The asked step, {@link #NONE} when absent, and -1 when present but not a whole number from 1. */
    public static int read(JsonObject args) {
        if (args == null || !args.has(FIELD)) {
            return NONE;
        }
        try {
            var el = args.get(FIELD);
            if (!el.isJsonPrimitive()) {
                return -1;
            }
            double d = el.getAsDouble();
            if (d != Math.rint(d) || d < 1 || d > 1_000) {
                return -1;
            }
            return (int) d;
        } catch (RuntimeException e) {
            return -1;
        }
    }

    /**
     * Decide the move.
     *
     * @param asked    {@link #read}'s answer
     * @param planSize the plan's steps, 0 when the wish has no plan
     * @param current  the step the bar is on (0 before the first)
     */
    public static Move resolve(int asked, int planSize, int current) {
        if (asked == NONE) {
            return new Move(-1, "");
        }
        if (asked < 0) {
            return new Move(-1, "`step` is the number of the plan step this call starts (1, 2, 3…); "
                    + "the bar did not move.");
        }
        if (planSize <= 0) {
            return new Move(-1, "`step` moves the bar of a plan_wish plan, and this wish has none; nothing moved.");
        }
        if (asked > planSize) {
            return new Move(planSize, "Your plan has " + planSize + " step" + (planSize == 1 ? "" : "s")
                    + ", so the bar shows step " + planSize + "; finish_building fills it.");
        }
        if (asked < current) {
            return new Move(-1, "The bar is already on step " + current + " and does not go back; it stayed there.");
        }
        if (asked == current) {
            return new Move(-1, "");
        }
        return new Move(asked, "");
    }
}
