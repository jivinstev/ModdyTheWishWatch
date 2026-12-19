package com.moddingfromamod.agent;

import java.util.List;

import com.google.gson.JsonObject;

/**
 * <b>A call that carries another one</b>, so the agent spends one turn where it spent two.
 *
 * <p>Every turn of a wish re-reads the whole context (the tool list alone is ~100K tokens on Muse Wonder), and on a
 * measured run a third of a creature wish's turns were bookkeeping that could have ridden a call it was making anyway:
 * {@code add_template} straight after {@code finish_building}, a {@code set_status} straight after {@code plan_wish}.
 * A folded call is a field of the carrying call; {@code McpProtocol} runs it, after the carrying call stood, as its
 * own call of the folded tool, so it meets every gate, hook and log row the agent's own call of it would. The folded
 * tool keeps working on its own.
 *
 * <p>Pure, so {@code FoldedCallsTest} pins which fields fold into what.
 */
public final class FoldedCalls {

    private FoldedCalls() {
    }

    /** One folded call: the tool it is, its arguments, and the carrying call's field it came from. */
    public record Fold(String tool, JsonObject args, String field) {
    }

    /** {@code finish_building}'s {@code template}: an {@code add_template}, after the wish was shown. */
    public static final String TEMPLATE = "template";

    /**
     * The calls folded into this one, to run after it — none when it was refused, since a refused carrying call
     * changed nothing and will be sent again.
     */
    public static List<Fold> of(String tool, JsonObject args, boolean carrierRefused) {
        if (carrierRefused || args == null) {
            return List.of();
        }
        if ("finish_building".equals(tool) && args.has(TEMPLATE) && args.get(TEMPLATE).isJsonObject()
                && !args.getAsJsonObject(TEMPLATE).isEmpty()) {
            return List.of(new Fold("add_template", args.getAsJsonObject(TEMPLATE).deepCopy(), TEMPLATE));
        }
        return List.of();
    }

    /**
     * A call folded in to run BEFORE its carrier, or a note saying why it was not ({@code fold} null), or nothing.
     */
    public record Before(Fold fold, String note) {
        public static final Before NOTHING = new Before(null, "");
    }

    /**
     * <b>{@code finish_wish}'s {@code template}</b>: the button for a wish that ends with {@code finish_wish} alone
     * (one with nothing to photograph, so no {@code finish_building} to carry it).
     *
     * <p>BEFORE the carrier, not after: {@code finish_wish} records a wish's parts on the recipes it taught and
     * closes the run, so a button taught after it would be a button with no wish. Three rules, each a risk named
     * when this was proposed:
     * <ul>
     *   <li><b>Only a granted wish teaches a button.</b> A {@code failed} verdict saves nothing, and says so. (A
     *       verdict the mod then COERCES to failed is undone by {@code McpProtocol}, which forgets what this saved.)</li>
     *   <li><b>Never twice.</b> A template id this wish already taught ({@code finish_building}'s {@code template}
     *       or {@code add_template}) is not saved again, and the agent is told it is there once.</li>
     *   <li><b>{@code add_template} is unchanged</b>: the fold is an ordinary call of it.</li>
     * </ul>
     *
     * @param taught the template ids this wish has already taught
     */
    public static Before before(String tool, JsonObject args, java.util.Collection<String> taught) {
        return before(tool, args, true, false, taught);
    }

    /**
     * @param wishOpen      does this worker hold a wish? A button taught by no wish is a button of nobody's.
     * @param awaitingPhoto has this wish something to photograph and no finish_building yet? Then finish_wish is
     *                      about to send it to finish_building, whose `template` carries its button after the photo:
     *                      teaching it now, before anything was looked at, is the order that once cost the photo.
     */
    public static Before before(String tool, JsonObject args, boolean wishOpen, boolean awaitingPhoto,
                                java.util.Collection<String> taught) {
        if (!"finish_wish".equals(tool) || args == null || !args.has(TEMPLATE) || !args.get(TEMPLATE).isJsonObject()
                || args.getAsJsonObject(TEMPLATE).isEmpty()) {
            return Before.NOTHING;
        }
        if (!wishOpen) {
            return new Before(null, "\n\n`template` was NOT saved: this worker holds no open wish.");
        }
        if (awaitingPhoto) {
            return new Before(null, "\n\n`template` was NOT saved: this wish has something to photograph, so its "
                    + "button goes in finish_building's `template`, after the photo.");
        }
        JsonObject template = args.getAsJsonObject(TEMPLATE).deepCopy();
        var verdict = com.moddingfromamod.wish.WishVerdict.claimedIn(args);
        if (!verdict.granted()) {
            return new Before(null, "\n\n`template` was NOT saved: this wish ended "
                    + verdict.name().toLowerCase(java.util.Locale.ROOT)
                    + ", and only a granted wish teaches a button.");
        }
        String id = template.has("id") && template.get("id").isJsonPrimitive()
                ? template.get("id").getAsString().trim() : "";
        if (!id.isEmpty() && taught != null && taught.contains(id)) {
            return new Before(null, "\n\n`template` was not saved again: this wish already taught '" + id
                    + "' (finish_building's `template` or add_template), so the button is there once.");
        }
        return new Before(new Fold("add_template", template, TEMPLATE), "");
    }

    /** Did this {@code finish_wish} answer end the wish as FAILED? ({@code FinishWishTool}'s own words.) */
    public static boolean endedFailed(ToolResult finishWish) {
        return finishWish != null && !finishWish.isError() && finishWish.text() != null
                && ENDED_FAILED.matcher(finishWish.text()).find();
    }

    private static final java.util.regex.Pattern ENDED_FAILED =
            java.util.regex.Pattern.compile("(?m)^Wish \\S+ ended as FAILED\\b");

    /** What the agent reads about a folded call, after the carrying call's own answer. */
    public static String reply(Fold fold, ToolResult result) {
        String text = result == null ? "" : result.text();
        if (result != null && result.isError()) {
            return "\n\n`" + fold.field() + "` (" + fold.tool() + ") was NOT done: " + text
                    + "\nTo try again, call " + fold.tool() + " itself with the fix.";
        }
        return "\n\n`" + fold.field() + "` (" + fold.tool() + "): " + text;
    }
}
