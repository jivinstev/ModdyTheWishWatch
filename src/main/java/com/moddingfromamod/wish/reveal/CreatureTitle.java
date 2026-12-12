package com.moddingfromamod.wish.reveal;

import java.util.Locale;

/**
 * <b>A built creature's name as a title that fits the screen</b> ({@link RigAssembly}'s finish). Pure.
 *
 * <p>A vanilla title is drawn four times the size of chat text and is never wrapped, so a long name runs off both edges
 * ("ICICLE THE PENGUIN!" did, filmed on an 854-wide window). The narrowest common screen is about 427 GUI pixels wide
 * (an 854x480 window at GUI scale 2; 1920x1080 at scale 4 is 480), so a title may be {@link #TITLE_MAX} font pixels
 * wide (×4 is 360, with room either side) and a subtitle {@link #SUBTITLE_MAX} (×2 is 400). A name that fits is the title as before: {@code ICICLE!}. A longer one
 * keeps as many of its leading words as fit (a leading "the", "a" or "an" dropped first, and never ending on a
 * small word such as "the" or "of") as the big title, and the
 * whole name goes on the subtitle line, drawn at twice chat size, so nothing of it is lost: {@code ICICLE!} over
 * "Icicle the Penguin". A word too long on its own, or a subtitle still too wide, is cut with an ellipsis.
 *
 * <p>Widths are the default font's advances (glyph plus one pixel of spacing), which is what the client measures.
 */
public final class CreatureTitle {

    private CreatureTitle() {
    }

    /** The widest title, in font pixels (drawn ×4). */
    public static final int TITLE_MAX = 90;
    /** The widest subtitle, in font pixels (drawn ×2). */
    public static final int SUBTITLE_MAX = 200;

    /** Small words a short title never ends on ("ICICLE THE!" reads as a mistake). */
    private static final java.util.Set<String> FILLER = java.util.Set.of("THE", "A", "AN", "OF", "AND", "IN", "ON", "AT",
            "TO", "WITH", "FROM");

    /** What to show: the big title and, for a long name, the whole name under it (else null). */
    public record Lines(String title, String subtitle) {
    }

    /** The title for a creature called {@code name}, or null for a blank name. */
    public static Lines of(String name) {
        if (name == null || name.isBlank()) {
            return null;
        }
        String clean = name.strip().replaceAll("\\s+", " ");
        String full = clean.toUpperCase(Locale.ROOT) + "!";
        if (width(full) <= TITLE_MAX) {
            return new Lines(full, null);
        }
        String[] words = clean.toUpperCase(Locale.ROOT).split(" ");
        int from = 0;
        if (words.length > 1 && (words[0].equals("THE") || words[0].equals("A") || words[0].equals("AN"))) {
            from = 1;
        }
        StringBuilder fit = new StringBuilder();
        for (int i = from; i < words.length; i++) {
            String next = fit.length() == 0 ? words[i] : fit + " " + words[i];
            if (width(next + "!") > TITLE_MAX) {
                break;
            }
            fit.setLength(0);
            fit.append(next);
        }
        String kept = fit.toString();
        while (kept.contains(" ") && FILLER.contains(kept.substring(kept.lastIndexOf(' ') + 1))) {
            kept = kept.substring(0, kept.lastIndexOf(' '));
        }
        String title = !kept.isEmpty() ? kept + "!" : cut(words[from], TITLE_MAX, "…!");
        return new Lines(title, width(clean) <= SUBTITLE_MAX ? clean : cut(clean, SUBTITLE_MAX, "…"));
    }

    /** {@code s} shortened until it and {@code tail} fit in {@code max}. */
    static String cut(String s, int max, String tail) {
        String t = s;
        while (!t.isEmpty() && width(t.strip() + tail) > max) {
            t = t.substring(0, t.offsetByCodePoints(t.length(), -1));
        }
        return t.strip() + tail;
    }

    /** How wide {@code s} is in the default font, in pixels. */
    public static int width(String s) {
        int w = 0;
        for (int i = 0; i < s.length(); ) {
            int c = s.codePointAt(i);
            w += advance(c);
            i += Character.charCount(c);
        }
        return w;
    }

    static int advance(int c) {
        return switch (c) {
            case '!', '.', ',', ':', ';', '|', 'i', '\'' -> 2;
            case 'l', '`' -> 3;
            case 'I', 't', ' ', '"', '(', ')', '[', ']', '*', '{', '}' -> 4;
            case 'f', 'k', '<', '>' -> 5;
            case '@', '~' -> 7;
            case '…' -> 8;
            default -> c < 128 ? 6 : 8;    // an unfamiliar glyph is counted wide, so it never runs over
        };
    }
}
