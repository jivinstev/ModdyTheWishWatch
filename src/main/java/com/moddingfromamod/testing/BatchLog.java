package com.moddingfromamod.testing;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Names the batch each Gate B test ran in, Minecraft-free (Gate A tests it).
 *
 * <p>The framework runs a batch's tests all at once and starts the next batch only when every one has ended, but
 * hands no reporter the batch's index. A test that starts while none is running therefore begins a new batch (or,
 * rarely, a late starter after the others finished: the index is inferred, and says so in docs/GATE_B.md). Each
 * start is turned into a log line, {@code [gt-batch] #n <batch> origin (x,y,z) tests=[...]} for the batch's first
 * test and {@code [gt-batch] #n member <test> origin (x,y,z)} for the rest, so a failure excerpt can name the
 * neighbours that ran beside it and where their plots were.
 */
public final class BatchLog {
    public static final String TAG = "[gt-batch]";

    /** What one test was told about its batch. */
    public record Placement(int index, String origin) { }

    private int index;
    private int running;
    private String batchName;
    private final Map<String, Placement> placed = new LinkedHashMap<>();

    /** A test body started. Returns the log line to write. */
    public synchronized String started(String test, String batch, int x, int y, int z) {
        String origin = "(" + x + "," + y + "," + z + ")";
        boolean first = running == 0 || !batch.equals(batchName);
        if (first) {
            index++;
            batchName = batch;
        }
        running++;
        placed.put(test, new Placement(index, origin));
        return first
                ? TAG + " #" + index + " " + batch + " origin " + origin + " tests=[" + test + "]"
                : TAG + " #" + index + " member " + test + " origin " + origin;
    }

    /** Is no test running? The next one to start begins a new batch. */
    public synchronized boolean idle() {
        return running == 0;
    }

    /** The batch that ran last (or is running): its index and name. */
    public synchronized String current() {
        return "#" + index + " " + batchName;
    }

    /** A test ended (passed or failed). */
    public synchronized void ended() {
        if (running > 0) {
            running--;
        }
    }

    /** Where a test ran, or null when it never started here. */
    public synchronized Placement placement(String test) {
        return placed.get(test);
    }
}
