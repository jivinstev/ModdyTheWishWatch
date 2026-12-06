package com.moddingfromamod.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Arguments for a {@link ProcessBuilder} that survive Windows. Pure: no process, no Minecraft.
 *
 * <p>Windows has no argument LIST: a process gets ONE command line, which the program splits again by the Microsoft C
 * runtime's rules (Rust, Go and .NET programs use the same rules). Java's {@code ProcessBuilder} builds that line by
 * wrapping an argument holding a space in quotes, but it does <b>not</b> escape a quote INSIDE an argument. So
 * {@code -c run.system_prompt="You are a helpful assistant."}, which Muse Code needs as one argument, reached it as
 * several, and every {@code muse exec} answered with its usage text (measured on a windows-latest runner, Muse Code
 * 1.4.25, 2026-12-05). A wish's own words holding {@code "} would break the same way. macOS and Linux pass the list as
 * it is, so nothing changes there.
 *
 * <p>The fix: on Windows each argument after the program is quoted HERE, by the C runtime's rules (a quote becomes
 * {@code \"}, the backslashes before a quote and at the end are doubled). Java passes an argument that already starts
 * and ends with a quote through unchanged, so the program splits the line back into exactly the list it was given.
 *
 * <p><b>One known limit:</b> Java treats an argument ending in {@code \"} as NOT already quoted and wraps it again, so
 * an argument that needs quoting AND ends in a backslash (a folder path with a space and a trailing {@code \}) still
 * breaks. None of the Muse calls passes one: paths here are files, and prompts go through as text.
 */
public final class WindowsArgs {

    private WindowsArgs() {
    }

    /** Is this JVM on Windows ({@code os.name})? */
    public static boolean onWindows() {
        return onWindows(System.getProperty("os.name"));
    }

    static boolean onWindows(String osName) {
        return osName != null && osName.toLowerCase(Locale.ROOT).startsWith("windows");
    }

    /**
     * The empty input for a child's stdin: {@code NUL} on Windows, {@code /dev/null} elsewhere. A
     * {@code new File("/dev/null")} on Windows names a file that does not exist, so {@code start()} throws and the
     * program is never run (every Claude Code call on Windows, measured 2026-12-05).
     */
    public static java.io.File nullFile() {
        return nullFile(onWindows());
    }

    static java.io.File nullFile(boolean windows) {
        return new java.io.File(windows ? "NUL" : "/dev/null");
    }

    /** {@code argv} ready for a {@link ProcessBuilder} on this machine: unchanged off Windows. */
    public static List<String> forProcess(List<String> argv) {
        return forProcess(argv, onWindows());
    }

    /** {@code argv} with every argument after the program quoted for Windows when {@code windows}; else as it is. */
    public static List<String> forProcess(List<String> argv, boolean windows) {
        if (!windows || argv == null || argv.size() < 2) {
            return argv;
        }
        List<String> out = new ArrayList<>(argv.size());
        out.add(argv.get(0));    // the program: Java quotes its path itself
        for (int i = 1; i < argv.size(); i++) {
            out.add(quote(argv.get(i)));
        }
        return out;
    }

    /**
     * One argument as the C runtime reads it back: unchanged when it holds nothing the splitter treats specially,
     * else wrapped in quotes with every quote escaped and the backslashes that precede a quote (or the closing quote)
     * doubled.
     */
    public static String quote(String arg) {
        if (arg == null) {
            arg = "";
        }
        if (!arg.isEmpty() && arg.chars().noneMatch(c -> c == ' ' || c == '\t' || c == '"' || c == '\n'
                || c == '\r' || c == '\u000B')) {
            return arg;
        }
        StringBuilder sb = new StringBuilder(arg.length() + 8).append('"');
        int backslashes = 0;
        for (int i = 0; i < arg.length(); i++) {
            char c = arg.charAt(i);
            if (c == '\\') {
                backslashes++;
            } else if (c == '"') {
                sb.append("\\".repeat(backslashes * 2 + 1)).append('"');
                backslashes = 0;
            } else {
                sb.append("\\".repeat(backslashes)).append(c);
                backslashes = 0;
            }
        }
        return sb.append("\\".repeat(backslashes * 2)).append('"').toString();
    }

    /**
     * The C runtime's split of one command line's arguments (no program name), for the tests: what a program on
     * Windows reads back from {@link #quote}d arguments joined by spaces.
     */
    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        int i = 0;
        int n = line.length();
        while (i < n) {
            while (i < n && (line.charAt(i) == ' ' || line.charAt(i) == '\t')) {
                i++;
            }
            if (i >= n) {
                break;
            }
            StringBuilder a = new StringBuilder();
            boolean inQuotes = false;
            while (i < n) {
                char c = line.charAt(i);
                if (c == '\\') {
                    int bs = 0;
                    while (i < n && line.charAt(i) == '\\') {
                        bs++;
                        i++;
                    }
                    if (i < n && line.charAt(i) == '"') {
                        a.append("\\".repeat(bs / 2));
                        if (bs % 2 == 1) {
                            a.append('"');
                            i++;
                        }
                    } else {
                        a.append("\\".repeat(bs));
                    }
                    continue;
                }
                if (c == '"') {
                    if (inQuotes && i + 1 < n && line.charAt(i + 1) == '"') {
                        a.append('"');
                        i += 2;
                        continue;
                    }
                    inQuotes = !inQuotes;
                    i++;
                    continue;
                }
                if (!inQuotes && (c == ' ' || c == '\t')) {
                    break;
                }
                a.append(c);
                i++;
            }
            out.add(a.toString());
        }
        return out;
    }
}
