package com.moddingfromamod.redstone;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/**
 * A tune for note blocks, read without Minecraft. Written as words separated by spaces, one per beat: a note name
 * ({@code C4}, {@code F#3}, {@code Bb4}; the octave optional, 4 when left out), a note block's own number ({@code 0} low
 * F# to {@code 24} high F#), a rest ({@code -}), notes sounded together joined by {@code +} ({@code C4+E4}), and
 * {@code :n} after any of them to hold it for n beats ({@code G4:2}). The tune is moved by whole octaves to fit the
 * note block's two octaves; one wider than that is refused.
 *
 * <p>{@link #beats()} is the tune as played: for each beat, the pitches (0-24) that sound on it.
 */
public record Tune(List<List<Integer>> beats, String why) {

    /** The most beats one tune plays (a long song is about a hundred). */
    public static final int MAX_BEATS = 256;
    /** The most notes in one tune. */
    public static final int MAX_NOTES = 400;
    /** A note block's lowest note: F#3 (MIDI 54). */
    static final int LOW_MIDI = 54;

    public boolean ok() {
        return why == null;
    }

    /** The pitches it uses, lowest first: one note block each. */
    public List<Integer> pitches() {
        TreeSet<Integer> s = new TreeSet<>();
        beats.forEach(s::addAll);
        return List.copyOf(s);
    }

    public int notes() {
        return beats.stream().mapToInt(List::size).sum();
    }

    static Tune no(String why) {
        return new Tune(List.of(), why);
    }

    public static Tune parse(String text) {
        if (text == null || text.isBlank()) {
            return no("the tune is empty: write its notes, e.g. \"C4 C4 G4 G4 A4 A4 G4:2\"");
        }
        // raw: MIDI numbers for named notes, or -1000-n for a note block's own number n (never moved)
        List<List<Integer>> raw = new ArrayList<>();
        boolean named = false, numbered = false;
        for (String word : text.trim().split("[\\s,|]+")) {
            if (word.isEmpty()) {
                continue;
            }
            int hold = 1;
            int colon = word.indexOf(':');
            if (colon >= 0) {
                try {
                    hold = Integer.parseInt(word.substring(colon + 1));
                } catch (NumberFormatException e) {
                    return no("\"" + word + "\": after the colon is how many beats to hold it (a number)");
                }
                if (hold < 1 || hold > 16) {
                    return no("\"" + word + "\": a note is held for 1 to 16 beats");
                }
                word = word.substring(0, colon);
            }
            List<Integer> beat = new ArrayList<>();
            if (!word.equals("-") && !word.equals(".") && !word.equalsIgnoreCase("r")) {
                for (String n : word.split("\\+")) {
                    Integer m;
                    if (n.matches("\\d{1,2}")) {
                        int v = Integer.parseInt(n);
                        if (v > 24) {
                            return no("\"" + n + "\": a note block's notes are 0 to 24");
                        }
                        m = -1000 - v;
                        numbered = true;
                    } else {
                        m = midi(n);
                        if (m == null) {
                            return no("\"" + n + "\" is not a note: write a letter A-G, then # or b, then an octave "
                                    + "(C4, F#3, Bb4), or a note block's number 0-24, or - for a rest");
                        }
                        named = true;
                    }
                    if (!beat.contains(m)) {
                        beat.add(m);
                    }
                }
            }
            raw.add(beat);
            for (int i = 1; i < hold; i++) {
                raw.add(List.of());
            }
        }
        if (named && numbered) {
            return no("write the tune in note names or in note block numbers, not both");
        }
        while (!raw.isEmpty() && raw.get(raw.size() - 1).isEmpty()) {
            raw.remove(raw.size() - 1);        // a held last note: nothing more to play
        }
        if (raw.isEmpty()) {
            return no("the tune has no notes, only rests");
        }
        if (raw.size() > MAX_BEATS) {
            return no("the tune is " + raw.size() + " beats; one plays at most " + MAX_BEATS);
        }
        int shift = 0;
        if (named) {
            int lo = Integer.MAX_VALUE, hi = Integer.MIN_VALUE;
            for (List<Integer> b : raw) {
                for (int m : b) {
                    lo = Math.min(lo, m);
                    hi = Math.max(hi, m);
                }
            }
            if (hi - lo > 24) {
                return no("the tune spans " + (hi - lo) + " semitones; a note block plays two octaves (24)");
            }
            // whole octaves, as few as will do, so it sounds where it was written whenever it can
            while (lo + shift < LOW_MIDI) {
                shift += 12;
            }
            while (hi + shift > LOW_MIDI + 24) {
                shift -= 12;
            }
            if (lo + shift < LOW_MIDI) {
                // two octaves wide but not on F#: the nearest fit by semitones
                shift = LOW_MIDI - lo;
            }
        }
        List<List<Integer>> beats = new ArrayList<>();
        int count = 0;
        for (List<Integer> b : raw) {
            List<Integer> out = new ArrayList<>();
            for (int m : b) {
                out.add(m <= -1000 ? -1000 - m : m + shift - LOW_MIDI);
            }
            count += out.size();
            beats.add(List.copyOf(out));
        }
        if (count > MAX_NOTES) {
            return no("the tune has " + count + " notes; one plays at most " + MAX_NOTES);
        }
        return new Tune(List.copyOf(beats), null);
    }

    /** MIDI number of a note name (C4 = 60), or null. */
    static Integer midi(String name) {
        String s = name.trim();
        if (s.isEmpty()) {
            return null;
        }
        int base = switch (Character.toUpperCase(s.charAt(0))) {
            case 'C' -> 0;
            case 'D' -> 2;
            case 'E' -> 4;
            case 'F' -> 5;
            case 'G' -> 7;
            case 'A' -> 9;
            case 'B' -> 11;
            default -> -1;
        };
        if (base < 0) {
            return null;
        }
        int i = 1;
        int acc = 0;
        while (i < s.length() && (s.charAt(i) == '#' || s.charAt(i) == 'b' || s.charAt(i) == '♯' || s.charAt(i) == '♭')) {
            acc += s.charAt(i) == '#' || s.charAt(i) == '♯' ? 1 : -1;
            i++;
        }
        int octave = 4;
        if (i < s.length()) {
            String o = s.substring(i).toLowerCase(Locale.ROOT);
            if (!o.matches("-?\\d")) {
                return null;
            }
            octave = Integer.parseInt(o);
        }
        return (octave + 1) * 12 + base + acc;
    }
}
