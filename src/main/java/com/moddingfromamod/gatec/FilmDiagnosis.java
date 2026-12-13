package com.moddingfromamod.gatec;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * <b>What a film saw, written into its verdict when it did not pass</b>, so a CI failure can be read from the job log
 * alone (#171): the artifact with the frames is often out of reach (the round's machine could not download it), and a
 * verdict's one line ("from ABOVE the face sits -0.50 of the head away") says what was wrong but not why.
 *
 * <p>Two kinds of entry. Every frame a film takes ({@link Screenshots#take}, the one shutter every film goes through)
 * is recorded with a fingerprint of its pixels, its mean brightness and where the camera was: two frames with one hash
 * are the same picture (a film photographed a stale frame), a black or white mean is a frame of nothing, and the
 * camera says whether the film's pose had applied. And each film {@link #measure}s the quantities its oracle reads (a
 * head's pitch, the shadow pixels per subject), the latest value per name, so a failure shows the numbers it was judged
 * on and every reading that led to them.
 *
 * <p>Pure: no Minecraft, so the report's shape is unit-tested; {@link Screenshots} and {@link ClientHarness} feed it.
 * Bounded: the first {@link #KEEP_FIRST} and the last {@link #KEEP_LAST} frames (a film can take hundreds), and each
 * measure's history to its last {@link #KEEP_HISTORY} readings. Thread-safe, because the server thread measures too.
 */
public final class FilmDiagnosis {

    static final int KEEP_FIRST = 8;
    static final int KEEP_LAST = 24;
    static final int KEEP_HISTORY = 12;
    /** Every Nth pixel along each axis is fingerprinted: cheap enough for the render thread of a timing film. */
    static final int SAMPLE_STEP = 4;

    /** One frame: its index in the film, ms since the client started, a fingerprint, the mean brightness (0-255), the camera. */
    record Frame(int index, long atMs, String hash, double brightness, String camera) {
        @Override
        public String toString() {
            return String.format(Locale.ROOT, "#%d at +%.1fs  hash %s  mean brightness %.1f  camera %s",
                    index, atMs / 1000.0, hash, brightness, camera);
        }
    }

    private static final FilmDiagnosis SHARED = new FilmDiagnosis(System.currentTimeMillis());

    private final long startMs;
    private final List<Frame> first = new ArrayList<>();
    private final List<Frame> last = new ArrayList<>();
    private final Map<String, List<String>> measures = new LinkedHashMap<>();
    private int frames;

    FilmDiagnosis(long startMs) {
        this.startMs = startMs;
    }

    /** The one diagnosis of this client's film. */
    public static FilmDiagnosis shared() {
        return SHARED;
    }

    /** Record a frame. {@code rgb} reads pixel (x, y) as 0xRRGGBB. */
    public synchronized Frame frame(int width, int height, PixelReader rgb, String camera, long nowMs) {
        long h = 0xcbf29ce484222325L;   // FNV-1a over the sampled pixels
        long sum = 0;
        int n = 0;
        for (int y = 0; y < height; y += SAMPLE_STEP) {
            for (int x = 0; x < width; x += SAMPLE_STEP) {
                int c = rgb.at(x, y) & 0xFFFFFF;
                h = (h ^ c) * 0x100000001b3L;
                sum += ((c >> 16) & 0xFF) + ((c >> 8) & 0xFF) + (c & 0xFF);
                n++;
            }
        }
        double mean = n == 0 ? 0 : sum / (3.0 * n);
        String hash = String.format(Locale.ROOT, "%016x", h).substring(0, 12) + " (" + width + "x" + height + ")";
        Frame f = new Frame(++frames, nowMs - startMs, hash, mean, camera);
        if (first.size() < KEEP_FIRST) {
            first.add(f);
        } else {
            last.add(f);
            if (last.size() > KEEP_LAST) {
                last.remove(0);
            }
        }
        return f;
    }

    /** Record a quantity the film's oracle reads; a name measured again keeps its earlier readings as history. */
    public synchronized void measure(String name, String value) {
        List<String> h = measures.computeIfAbsent(name, k -> new ArrayList<>());
        h.add(value);
        if (h.size() > KEEP_HISTORY) {
            h.remove(0);
        }
    }

    /** {@link #measure(String, String)} for a number. */
    public void measure(String name, double value) {
        measure(name, String.format(Locale.ROOT, "%.3f", value));
    }

    /** The block a failed verdict carries: every measure (latest last), then the frames. */
    public synchronized String report() {
        StringBuilder b = new StringBuilder("DIAGNOSIS (").append(frames).append(" frame(s) taken)");
        if (!measures.isEmpty()) {
            b.append("\n  measured:");
            for (var e : measures.entrySet()) {
                List<String> h = e.getValue();
                b.append("\n    ").append(e.getKey()).append(" = ").append(h.get(h.size() - 1));
                if (h.size() > 1) {
                    b.append("   (readings: ").append(String.join(", ", h)).append(')');
                }
            }
        }
        if (frames > 0) {
            b.append("\n  frames:");
            for (Frame f : first) {
                b.append("\n    ").append(f);
            }
            int shown = first.size() + last.size();
            if (frames > shown) {
                b.append("\n    ... ").append(frames - shown).append(" frame(s) not listed ...");
            }
            for (Frame f : last) {
                b.append("\n    ").append(f);
            }
            String repeat = repeatedHashes();
            if (repeat != null) {
                b.append("\n  ").append(repeat);
            }
        }
        return b.toString();
    }

    /** Consecutive listed frames with one fingerprint: the same picture taken twice. */
    private String repeatedHashes() {
        List<Frame> all = new ArrayList<>(first);
        all.addAll(last);
        List<String> pairs = new ArrayList<>();
        for (int i = 1; i < all.size(); i++) {
            Frame a = all.get(i - 1);
            Frame c = all.get(i);
            if (c.index() == a.index() + 1 && c.hash().equals(a.hash())) {
                pairs.add("#" + a.index() + "=#" + c.index());
            }
        }
        return pairs.isEmpty() ? null : "identical consecutive frames (a stale picture?): " + String.join(" ", pairs);
    }

    /** Reads one pixel as 0xRRGGBB. */
    @FunctionalInterface
    public interface PixelReader {
        int at(int x, int y);
    }
}
