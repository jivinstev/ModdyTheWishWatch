package com.moddingfromamod.wish;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>The sentences an idea is made from</b> (#202): {@code nextwish/ideas.json}. Whole wishes for SOMETHING NEW, and
 * templates for the SAME INTEREST in another kind, filled from his own things ({@code {thing}}: the creature he keeps
 * making, {@code {colour}}: the colour he keeps choosing). Each line names the Builder kind the Apprentice must read it
 * as; {@code NextIdeaPoolTest} holds every line, filled for every example, to a sure reading of that kind. Pure.
 */
public final class NextIdeaPool {

    /** One line: its words (perhaps with slots), the kind it must be read as, and (a template) the kinds it follows. */
    public record Line(String words, String kind, List<String> after) {
        public Line {
            after = List.copyOf(after);
        }
    }

    public record Pool(List<Line> fresh, List<Line> interest) {
        public Pool {
            fresh = List.copyOf(fresh);
            interest = List.copyOf(interest);
        }
    }

    public static final String RESOURCE = "/nextwish/ideas.json";

    private static volatile Pool shipped;

    private NextIdeaPool() {
    }

    /** The pool the mod ships. */
    public static Pool shipped() {
        Pool p = shipped;
        if (p == null) {
            try (InputStream in = NextIdeaPool.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException(RESOURCE + " is not on the classpath");
                }
                p = read(JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject());
            } catch (java.io.IOException e) {
                throw new IllegalStateException("cannot read " + RESOURCE, e);
            }
            shipped = p;
        }
        return p;
    }

    static Pool read(JsonObject o) {
        if (!o.has("v") || o.get("v").getAsInt() != 1) {
            throw new IllegalStateException(RESOURCE + ": unknown version " + o.get("v"));
        }
        return new Pool(lines(o.getAsJsonArray("new")), lines(o.getAsJsonArray("interest")));
    }

    private static List<Line> lines(JsonArray a) {
        List<Line> out = new ArrayList<>();
        if (a == null) {
            return out;
        }
        for (JsonElement e : a) {
            JsonObject l = e.getAsJsonObject();
            List<String> after = new ArrayList<>();
            if (l.has("after")) {
                l.getAsJsonArray("after").forEach(x -> after.add(x.getAsString()));
            }
            out.add(new Line(l.get("words").getAsString(), l.get("kind").getAsString(), after));
        }
        return out;
    }

    /**
     * A line with its slots filled, or null when it needs one that is missing (no colour he keeps choosing, no
     * creature). "A" becomes "An" before a vowel ("An orange sword").
     */
    public static String fill(String words, String thing, String colour) {
        String w = words;
        if (w.contains("{thing}")) {
            if (thing == null || thing.isBlank()) {
                return null;
            }
            w = w.replace("{thing}", thing.strip().toLowerCase(Locale.ROOT));
        }
        if (w.contains("{colour}")) {
            if (colour == null || colour.isBlank()) {
                return null;
            }
            w = w.replace("{colour}", colour.strip().toLowerCase(Locale.ROOT));
        }
        if (w.matches("(?s)A [aeiouAEIOU].*")) {
            w = "An" + w.substring(1);
        }
        return w;
    }
}
