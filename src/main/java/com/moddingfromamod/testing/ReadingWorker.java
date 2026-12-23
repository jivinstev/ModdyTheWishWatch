package com.moddingfromamod.testing;

import java.util.function.Supplier;

import com.google.gson.JsonObject;

/**
 * <b>A scripted worker that reads, as the model does</b>, for a GameTest that drives {@code tools/call} itself.
 *
 * <p>Under the default tool text ({@code tooldesc=short}, {@code ToolDescriptions}) a worker's call can be refused,
 * having done nothing, for two reasons that are about READING and not about the call: its tool's manual comes first
 * ("MANUAL FIRST", once per wish, or once per part), or the last reply was too long for one message and its rest comes
 * first ("REPLY CONTINUED"). A model reads what came and calls again; a scripted worker that did not would test the
 * handover of manuals instead of what its test is about. So such a call is made again, as the model would make it,
 * until it is answered. Any other refusal comes back as it was: nothing a test checks is answered for it.
 */
public final class ReadingWorker {

    /** The most times one call is made: a manual in parts and a held rest never need more. */
    private static final int MOST = 8;

    private ReadingWorker() {
    }

    /** {@code call}'s {@code result} object, made again after each refusal that only handed something over to read. */
    public static JsonObject reads(Supplier<JsonObject> call) {
        JsonObject result = call.get();
        for (int i = 1; i < MOST && onlyToRead(result); i++) {
            result = call.get();
        }
        return result;
    }

    /** True for a refusal that did nothing but hand over a manual or the rest of a reply. */
    public static boolean onlyToRead(JsonObject result) {
        if (result == null || !result.has("isError") || !result.get("isError").getAsBoolean()
                || !result.has("content") || result.getAsJsonArray("content").isEmpty()) {
            return false;
        }
        JsonObject first = result.getAsJsonArray("content").get(0).getAsJsonObject();
        String text = first.has("text") ? first.get("text").getAsString() : "";
        return onlyToRead(text);
    }

    /** {@link #onlyToRead(JsonObject)} for a reply's text. */
    public static boolean onlyToRead(String text) {
        return text != null && (text.startsWith("MANUAL FIRST:") || text.startsWith("REPLY CONTINUED:"));
    }
}
