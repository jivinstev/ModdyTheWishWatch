package com.moddingfromamod.agent;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * <b>No tool reply is cut off without a word</b>. Minecraft-free.
 *
 * <p>Measured 2026-12-19: Muse Code cuts every MCP reply at 32,768 bytes and the Claude CLI swaps one over 50,000
 * characters for a file the worker cannot read ({@link ToolDescriptions#REPLY_CAP_BYTES}). A reply longer than
 * {@link #CAP_BYTES} is therefore cut HERE, at a paragraph, and says so; the rest is held for the wish and comes with
 * the worker's next call. A next call that only looks ({@link #readOnly}) gets the rest above its own answer; any other
 * call is refused, having done nothing, with the rest — so no tool acts before the whole of the last reply was read.
 *
 * <p>On under {@code tooldesc=short} (the default) and {@code shorter}; {@code replycap=on|off} overrides
 * ({@code -Dmoddingfromamod.replycap}, {@code MODDINGFROMAMOD_REPLYCAP}). Under {@code tooldesc=full}, the A/B arm, it is
 * off and every reply is byte for byte the tool's own.
 */
public final class ReplyCap {

    public static final String KEY = "replycap";

    /** The longest reply, in UTF-8 bytes, a worker is sent. */
    public static final int CAP_BYTES = ToolDescriptions.REPLY_CAP_BYTES;

    static final String CUT_NOTE = "\n\n[THIS REPLY CONTINUES: it was too long for one message ({total} characters). "
            + "The rest ({rest} characters) is held for you, and it may be the manual of the tool you are about to "
            + "call. Read it BEFORE you write any call that makes or changes something: call set_status now (it "
            + "only sets his progress line, so it is never refused) and the rest comes with its answer. A call that "
            + "would change the world is refused, having done nothing, until you have read it.]";

    public static final String REST_REFUSAL = "REPLY CONTINUED: {tool} did not run and nothing changed. Your last reply "
            + "was too long for one message, and its rest is below. Read it, then make your call again.";

    static final String REST_HEADER = "(The rest of your last reply, which was too long for one message:)\n";
    static final String REST_FOOTER = "\n(End of the rest of your last reply. The answer to this call follows.)\n\n";

    private static final Map<String, String> PENDING = new ConcurrentHashMap<>();

    private ReplyCap() {
    }

    public static boolean on() {
        String v = com.moddingfromamod.runtime.RuntimeConfig.value("replycap", "REPLYCAP", KEY);
        if (v != null && !v.isBlank()) {
            String t = v.strip().toLowerCase(Locale.ROOT);
            if (t.equals("on") || t.equals("true")) {
                return true;
            }
            if (t.equals("off") || t.equals("false")) {
                return false;
            }
        }
        return ToolDescriptions.variant() != ToolDescriptions.Variant.FULL;
    }

    /** Tools that only look, so the rest of a reply can ride above their answer instead of refusing them. */
    public static boolean readOnly(String tool) {
        if (tool == null) {
            return false;
        }
        return tool.startsWith("list_") || tool.startsWith("inspect_") || tool.startsWith("find_")
                || tool.startsWith("look_") || tool.equals("set_status") || tool.equals("cbscript_help")
                || tool.equals("await_wish");
    }

    public static int bytes(String s) {
        return s == null ? 0 : s.getBytes(StandardCharsets.UTF_8).length;
    }

    /**
     * {@code text} cut so that it and {@code reserve} more bytes fit in {@code capBytes}: at the last blank line in the
     * second half of the room, else the last line break, else the last character that fits. [head, rest].
     */
    static String[] split(String text, int capBytes, int reserve) {
        int room = capBytes - reserve;
        if (bytes(text) <= capBytes) {
            return new String[] {text, ""};
        }
        // the longest prefix within `room` bytes
        int lo = 0;
        int hi = text.length();
        while (lo < hi) {
            int mid = (lo + hi + 1) >>> 1;
            if (bytes(text.substring(0, mid)) <= room) {
                lo = mid;
            } else {
                hi = mid - 1;
            }
        }
        int end = lo;
        if (end > 0 && end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        int para = text.lastIndexOf("\n\n", end);
        int line = text.lastIndexOf('\n', end);
        int cut = para > end / 2 ? para : line > end / 2 ? line : end;
        return new String[] {text.substring(0, cut), text.substring(cut).replaceFirst("^\\n+", "")};
    }

    /** The reply as it is sent for {@code key}'s wish: whole, or cut with its rest held. */
    public static ToolResult cap(String key, ToolResult r) {
        if (r == null || r.text() == null || bytes(r.text()) <= CAP_BYTES) {
            return r;
        }
        // room for the cut note as it is sent: its words and the two numbers put into it
        String[] hr = split(r.text(), CAP_BYTES, bytes(CUT_NOTE) + 40);
        PENDING.merge(key, hr[1], (old, add) -> old + "\n\n" + add);
        String note = CUT_NOTE.replace("{total}", String.valueOf(r.text().length()))
                .replace("{rest}", String.valueOf(hr[1].length()));
        return new ToolResult(hr[0] + note, r.isError(), r.imageBase64(), r.imageMime());
    }

    /** The held rest for this wish, taken (so it is given once), or null. */
    public static String take(String key) {
        return key == null ? null : PENDING.remove(key);
    }

    /** A look-only call's answer with the held rest above it (itself capped by {@link #cap}). */
    public static ToolResult withRest(String rest, ToolResult r) {
        return new ToolResult(REST_HEADER + rest + REST_FOOTER + r.text(), r.isError(), r.imageBase64(), r.imageMime());
    }

    /** Forget a finished wish's held rest (and, in tests, everything). */
    public static void forget(String key) {
        if (key == null) {
            PENDING.clear();
        } else {
            PENDING.remove(key);
        }
    }
}
