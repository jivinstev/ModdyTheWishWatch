package com.moddingfromamod.wish;

import java.util.ArrayList;
import java.util.List;

/**
 * What Moddy is going to build, decided <b>before</b> it builds any of it.
 *
 * <p><b>Why plan at all.</b> The agent used to work out each piece as it went, which meant the world
 * narrated its construction order: in one build the Create gears appeared several seconds before the
 * housing grew around them. The child was watching the workshop instead of the result. Deciding
 * everything up front — across every kind of thing a wish needs, creature and datapack and
 * contraption together — is what makes the build a single burst rather than a serial.
 *
 * <p>It also buys the child a real progress bar. "Making something amazing…" for eleven minutes is
 * indistinguishable from a hang; <b>"Giving Spikor his fire (2 of 3)"</b> is a promise with an end
 * in sight, and a 7-year-old can read it.
 *
 * <p>Pure and Minecraft-free: the step arithmetic and the label are unit-tested, because getting
 * "0 of 3" or "4 of 3" in front of a child is exactly the kind of small wrongness that reads as
 * broken.
 */
public final class WishPlan {

    /** More steps than this and the bar stops meaning anything to a child. */
    public static final int MAX_STEPS = 8;

    /** A step label longer than this won't fit the bar; it gets trimmed. */
    public static final int MAX_LABEL = 48;

    /**
     * The placeholder's one line while Moddy is still working out WHAT to build. It carries
     * no count: "(1 of 1)" read as a wish on its LAST step during the slowest part of the wish.
     */
    public static final String THINKING_LABEL = "Moddy is planning…";

    private final List<String> steps;

    /** True for the stand-in shown before {@code plan_wish} arrives; it never shows a count. */
    private final boolean thinking;

    /** 1-based; 0 means "planned but nothing started yet". */
    private int current;

    /**
     * <b>A detour inside the current step</b>: what a long piece of work inside one step is actually doing right now
     * (a detailed creature's "Sculpting your dragon in 3D..."), told by the work itself rather than by the plan. Null
     * when there is none. While it is set the bar reads its words and fills within the current step by its fraction;
     * {@link #endDetour} puts the plan's own step back, so the bar leaves the plan only while that work runs.
     */
    private String detourLabel;

    /** How far through the detour, 0..1. */
    private float detourFraction;

    private WishPlan(List<String> steps, boolean thinking) {
        this.steps = steps;
        this.thinking = thinking;
        this.current = 0;
    }

    /**
     * The stand-in bar shown while Moddy is planning: one step, already started, whose label
     * never carries "(1 of 1)". {@code setPlan} replaces it, and the count starts with the real plan.
     */
    public static WishPlan thinking() {
        WishPlan p = new WishPlan(List.of(THINKING_LABEL), true);
        p.startStep(1);
        return p;
    }

    public boolean isThinking() {
        return thinking;
    }

    /**
     * Build a plan from whatever the agent passed, or null if there is nothing usable. Blank entries
     * are dropped and the list is capped rather than rejected — a slightly shortened plan is far
     * better for the child than no bar at all.
     */
    public static WishPlan of(List<String> rawSteps) {
        if (rawSteps == null) {
            return null;
        }
        List<String> clean = new ArrayList<>();
        for (String s : rawSteps) {
            if (s == null || s.isBlank()) {
                continue;
            }
            String t = s.strip();
            clean.add(t.length() > MAX_LABEL ? t.substring(0, MAX_LABEL).strip() : t);
            if (clean.size() >= MAX_STEPS) {
                break;
            }
        }
        return clean.isEmpty() ? null : new WishPlan(clean, false);
    }

    public int size() {
        return steps.size();
    }

    /** 1-based index of the step being worked on; 0 before the first {@link #startStep}. */
    public int current() {
        return current;
    }

    public List<String> steps() {
        return List.copyOf(steps);
    }

    public boolean isComplete() {
        return current > steps.size();
    }

    /**
     * Move to step {@code n} (1-based). Clamped to a REAL step rather than validated: an agent that
     * miscounts must not be able to put "5 of 3" on a child's screen, must not crash the wish, and
     * must not accidentally declare itself finished — which is why finishing has its own method.
     */
    public synchronized void startStep(int n) {
        this.current = Math.max(0, Math.min(steps.size(), n));
        this.detourLabel = null;   // the plan moved on: whatever ran inside the last step is over
    }

    /**
     * Show what a long piece of work inside the current step is doing, in its own words, {@code fraction} (0..1) of
     * the way through it. The words are trimmed to {@link #MAX_LABEL}; blank words keep the last ones and move only the
     * fraction. A fraction never goes backwards within one detour: a bar that shrinks reads as broken.
     */
    public synchronized void detour(String words, float fraction) {
        float f = Float.isNaN(fraction) ? 0f : Math.max(0f, Math.min(1f, fraction));
        String w = words == null ? "" : words.strip();
        if (w.length() > MAX_LABEL) {
            w = w.substring(0, MAX_LABEL).strip();
        }
        if (detourLabel == null) {
            detourFraction = 0f;
            if (w.isEmpty()) {
                return;   // nothing to say yet: the plan's step stays
            }
        }
        if (!w.isEmpty()) {
            detourLabel = w;
        }
        detourFraction = Math.max(detourFraction, f);
    }

    /** The detour is over: the bar reads the plan's own step again. */
    public synchronized void endDetour() {
        detourLabel = null;
        detourFraction = 0f;
    }

    /** Is a detour showing? */
    public synchronized boolean detouring() {
        return detourLabel != null;
    }

    /** What the child reads as the step now: the detour's words while one runs, else {@link #currentLabel}. */
    public synchronized String shownLabel() {
        return detourLabel != null ? detourLabel : currentLabel();
    }

    /**
     * Everything planned is built. Only {@code finish_building} says this, which is the point: the bar
     * reaching full and the child being told "it's ready" are the same event, so the bar can never
     * sit at 100% while Moddy is still working.
     */
    public synchronized void markComplete() {
        this.current = steps.size() + 1;
        this.detourLabel = null;
    }

    /** Advance one step. Used when the agent doesn't say which — the common case. */
    public void advance() {
        startStep(current + 1);
    }

    /** The label of the step being worked on, or "" before the first one. */
    public String currentLabel() {
        if (current < 1) {
            return "";
        }
        return steps.get(Math.min(current, steps.size()) - 1);
    }

    /**
     * The line the child reads, e.g. {@code "Giving Spikor his fire (2 of 3)"}. Falls back to the
     * caller's own text before any step has started, so the bar is never blank. A thinking plan and
     * a one-step plan carry no count: "(1 of 1)" tells a child nothing, and on the planning
     * placeholder it said the wish was on its last step.
     */
    public synchronized String progressLabel(String fallback) {
        if (detourLabel != null) {
            return detourLabel;   // the work inside this step says what it is doing; the count comes back after
        }
        if (current < 1) {
            return fallback == null ? "" : fallback;
        }
        if (thinking || steps.size() == 1) {
            return currentLabel();
        }
        return currentLabel() + " (" + Math.min(current, steps.size()) + " of " + steps.size() + ")";
    }

    /**
     * How full the bar is, 0..1. Deliberately reports a step as <b>finished</b> only once the next
     * one starts — a bar that hits 100% while Moddy is still working is a lie the child can see.
     */
    public synchronized float fraction() {
        if (steps.isEmpty()) {
            return 0f;
        }
        // a detour fills the current step's share by its own fraction, and never past it: the step is not done until
        // the next one starts
        float within = detourLabel == null || current < 1 || current > steps.size() ? 0f : detourFraction * 0.95f;
        float f = (Math.max(0, current - 1) + within) / steps.size();
        return Math.max(0f, Math.min(1f, f));
    }

    /**
     * <b>The plan line the child reads</b>, naming what the AGENT said the wish is about.
     *
     * <p>This is the first time a thing of his is named for a wish: the local resolver used to name
     * one at submit, before anyone had read his words, and was wrong 4 times in 4. Now the name
     * comes from {@code plan_wish}'s {@code about}, so it is the agent's reading, said once.
     *
     * @param aboutName how the thing is said ({@code "your Pegasus"}), or blank for something new
     */
    public static String line(List<String> steps, String aboutName) {
        StringBuilder sb = new StringBuilder("✨ Here's my plan");
        if (aboutName != null && !aboutName.isBlank()) {
            sb.append(" for ").append(aboutName.strip());
        }
        sb.append(": ");
        for (int i = 0; i < (steps == null ? 0 : steps.size()); i++) {
            sb.append(i == 0 ? "" : " → ").append(steps.get(i));
        }
        return sb.toString();
    }
}
