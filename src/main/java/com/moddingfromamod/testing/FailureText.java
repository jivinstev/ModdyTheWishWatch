package com.moddingfromamod.testing;

/**
 * How a failed test's message is kept in the Gate B run record: Minecraft-free, so Gate A tests it.
 *
 * <p>The record used to keep only the first line, which lost every "rungs:" trace and "whyRefused" a test
 * put on the lines after it. Now up to {@link #MAX_CHARS} characters are kept, a newline written as the two
 * characters {@code \n} so the record's error stays one line of JSON text and {@code gate.py}'s one-line
 * summary can still show the first line (everything before the first {@code \n}).
 */
public final class FailureText {
    /** About 2 KB: a ladder trace fits, a whole stack dump does not. */
    public static final int MAX_CHARS = 2048;
    private static final String CUT = "...(cut)";

    private FailureText() {}

    public static String keep(String message) {
        if (message == null) {
            return null;
        }
        String s = message.replace("\r\n", "\n").replace("\r", "\n").strip();
        s = s.replace("\\", "\\\\").replace("\n", "\\n");
        if (s.length() > MAX_CHARS) {
            s = s.substring(0, MAX_CHARS - CUT.length()) + CUT;
        }
        return s;
    }
}
