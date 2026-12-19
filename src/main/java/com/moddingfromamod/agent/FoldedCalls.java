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
