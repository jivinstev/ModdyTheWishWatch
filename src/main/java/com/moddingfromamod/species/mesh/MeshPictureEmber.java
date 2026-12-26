package com.moddingfromamod.species.mesh;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * The three Ember calls of the named-character picture step, each a {@code muse exec} on the server's Muse Code
 * subscription, ported from the Python with the same prompts, flags and parsing:
 * <ul>
 *   <li>{@link #classify}: {@code kick23.classify}, the wish sorted (a named character, and up to three wiki pages
 *       about it);</li>
 *   <li>{@link #harvest}: {@code refweb23.harvest} (its default mode), ONE model turn that runs three web searches at
 *       once; the image addresses are read straight off the event stream as the results arrive and the run is ended
 *       once they are in;</li>
 *   <li>{@link #pick}: {@code refpics22.pick}, the picture picked from the numbered contact sheet, which is also the
 *       safety screen.</li>
 * </ul>
 * Only typed values cross back (addresses, a number, a list of numbers, a sentence): no page text reaches anything.
 */
public final class MeshPictureEmber {

    private MeshPictureEmber() {}

    public static final String MODEL = "muse-ember-1.0";

    /** Starts {@code muse} with these arguments (without the program name) in {@code cwd}. The server's is
     *  {@link MeshPictureRace#muse()}; a test gives recorded answers. */
    public interface Muse {
        Process start(List<String> args, Path cwd) throws IOException;
    }

    /** Text Ember wrote: every {@code run.output.delta} event's text (or delta), in order. */
    static String outputText(String stdout) {
        StringBuilder t = new StringBuilder();
        for (String line : stdout.split("\r\n|\r|\n", -1)) {
            JsonObject e = event(line);
            if (e != null && "run.output.delta".equals(str(e.get("payload_type")))) {
                JsonObject p = e.get("payload") != null && e.get("payload").isJsonObject()
                        ? e.getAsJsonObject("payload") : new JsonObject();
                String s = str(p.get("text"));
                if (s == null || s.isEmpty()) {
                    s = str(p.get("delta"));
                }
                if (s != null) {
                    t.append(s);
                }
            }
        }
        return t.toString();
    }

    /** One event line, or null when it is not a JSON object (Python's json.loads raising ValueError). */
    static JsonObject event(String line) {
        try {
            JsonElement e = JsonParser.parseString(line);
            return e.isJsonObject() ? e.getAsJsonObject() : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    static String str(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static final Pattern OBJECT = Pattern.compile("\\{.*\\}", Pattern.DOTALL);

    /** {@code m = re.search(r"\{.*\}", text, re.S); json.loads(m.group(0)) if m else None}; a malformed object
     *  throws, as json.loads does. */
    static JsonObject firstObject(String text) {
        Matcher m = OBJECT.matcher(text);
        if (!m.find()) {
            return null;
        }
        JsonElement e = JsonParser.parseString(m.group());
        if (!e.isJsonObject()) {
            throw new IllegalStateException("not a JSON object: " + MeshPictureFetch.head(m.group(), 200));
        }
        return e.getAsJsonObject();
    }

    /** Python's {@code json.dumps(s)} for a string (ensure_ascii: anything outside space..tilde escaped). */
    static String pyJson(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"' -> b.append("\\\"");
                case '\\' -> b.append("\\\\");
                case '\n' -> b.append("\\n");
                case '\r' -> b.append("\\r");
                case '\t' -> b.append("\\t");
                case '\b' -> b.append("\\b");
                case '\f' -> b.append("\\f");
                default -> {
                    if (c < 0x20 || c > 0x7e) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
                }
            }
        }
        return b.append('"').toString();
    }

    /** The muse process's whole stdout and stderr, or a timeout. */
    record Run(String stdout, String stderr, boolean timedOut) {}

    /** Runs a muse call to the end ({@code subprocess.run(..., capture_output=True, timeout=...)}); timeoutMs 0 waits
     *  as long as it takes. */
    static Run run(MeshPictureRace.Procs procs, Muse muse, List<String> args, Path cwd, long timeoutMs)
            throws IOException, InterruptedException {
        Process p = procs.start(muse, args, cwd);
        try {
            StringBuilder err = new StringBuilder();
            Thread et = drain(p.getErrorStream(), err);
            StringBuilder out = new StringBuilder();
            Thread ot = drain(p.getInputStream(), out);
            boolean done = true;
            if (timeoutMs <= 0) {
                p.waitFor();
            } else {
                done = p.waitFor(timeoutMs, TimeUnit.MILLISECONDS);
            }
            if (!done) {
                MeshPictureRace.Procs.kill(p);
                return new Run("", "", true);
            }
            ot.join(2000);
            et.join(2000);
            synchronized (out) {
                synchronized (err) {
                    return new Run(out.toString(), err.toString(), false);
                }
            }
        } finally {
            procs.done(p);
        }
    }

    private static Thread drain(java.io.InputStream in, StringBuilder into) {
        Thread t = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                char[] buf = new char[8192];
                int n;
                while ((n = r.read(buf)) > 0) {
                    synchronized (into) {
                        into.append(buf, 0, n);
                    }
                }
            } catch (IOException ignored) {
                // the process was ended
            }
        }, "mesh-picture-muse-out");
        t.setDaemon(true);
        t.start();
        return t;
    }

    static Path workspace(String prefix) throws IOException {
        return Files.createTempDirectory(prefix);
    }

    // ------------------------------------------------------------------ classify (kick23.classify)

    static final String CLASSIFY_SCHEMA = "{\"type\": \"object\", \"additionalProperties\": false, \"required\": "
            + "[\"new_creature\", \"edit\", \"named_character\", \"size_blocks\", \"description\", \"id\", \"wiki_pages\", "
            + "\"legs\"], \"properties\": {\"new_creature\": {\"type\": \"boolean\"}, \"edit\": {\"type\": \"boolean\"}, "
            + "\"named_character\": {\"anyOf\": [{\"type\": \"null\"}, {\"type\": \"string\"}]}, \"size_blocks\": "
            + "{\"anyOf\": [{\"type\": \"null\"}, {\"type\": \"number\"}]}, \"description\": {\"type\": \"string\"}, "
            + "\"id\": {\"type\": \"string\"}, \"wiki_pages\": {\"type\": \"array\", \"items\": {\"type\": \"string\"}}, "
            + "\"legs\": {\"type\": \"integer\"}}}";

    static String classifyPrompt(String text) {
        return "A child typed this wish in a Minecraft mod: " + pyJson(text) + "\nAnswer: new_creature = true if it "
                + "asks for a NEW creature, animal, monster or character to be made (not an item, building, picture or "
                + "event); edit = true if it asks to CHANGE a creature it already has (\"make my dragon have...\"); "
                + "named_character = the name if it names a known character from a game, film, show or book, else null; "
                + "size_blocks = how tall in blocks if it asks for a giant or tiny one (giant 5-8), else null; "
                + "description = what the creature looks like, for an illustrator, in plain words: the child's words plus "
                + "the obvious colours and parts, no name; id = a short snake_case id for it; "
                + "wiki_pages = for a named character only, 1 to 3 full URLs of wiki pages about THAT character that show "
                + "its official artwork (its franchise's own fandom wiki page, its Wikipedia page), else []; "
                + "legs = how many legs it stands and walks on (0 for none). JSON only.";
    }

    /** kick23.classify: the wish sorted, or null when Ember gave no object. A malformed object throws (json.loads).
     *  timeoutMs 0: no limit of its own (the Python had none; the caller bounds the whole step). */
    public static JsonObject classify(MeshPictureRace.Procs procs, Muse muse, String text, long timeoutMs)
            throws IOException, InterruptedException {
        Path work = workspace("kick23-");
        Path sp = work.resolve("schema.json");
        Files.writeString(sp, CLASSIFY_SCHEMA);
        List<String> args = List.of("exec", "--json", "--trust-workspace", "--workspace", work.toString(), "--model",
                MODEL, "--reasoning-effort", "low", "--disable-reminders", "--disable-web-tools", "--preset", "empty",
                "--no-foreign-personal-context", "-c", "run.system_prompt=\"You sort wishes. JSON only.\"",
                "--output-schema", sp.toString(), classifyPrompt(text));
        Run r = run(procs, muse, args, work, timeoutMs);
        return r.timedOut() ? null : firstObject(outputText(r.stdout()));
    }

    // ------------------------------------------------------------------ harvest (refweb23.harvest)

    public static final int HARVEST_SEARCHES = 3;
    public static final int HARVEST_PAGES = 2;
    public static final double HARVEST_GRACE_S = 1.5;
    public static final double HARVEST_TIMEOUT_S = 20;

    static final Pattern DENY = Pattern.compile("(rule34|r34|e621|gelbooru|danbooru|nhentai|hentai|deviantart|pixiv|"
            + "furaffinity|tumblr|reddit|4chan|imgur|pinterest|xxx|porn|nsfw|onlyfans|patreon)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    static final Pattern NOT_PAGE = Pattern.compile("^deepwiki\\.|wikipedia\\.org|fan-?fiction|fanon|/f(/|$)|"
            + "/index\\.php$|/Special:|/Category:|/User|_Wiki$|/wiki/$", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    static final Pattern WIKI_HOST = Pattern.compile("(fandom\\.com|wiki\\.gg|wikipedia\\.org|wiki\\.[a-z]+$|wiki\\.com$|"
            + "[a-z]wiki\\.[a-z]+$|^wiki[a-z]+\\.[a-z]+$|pedia\\.|minecraft\\.wiki|wikia)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    static final Pattern FILE_PAGE = Pattern.compile("/(?:wiki/)?(?:File|Image):[^/?#]+\\.(?:png|webp)$|"
            + "[?&]title=(?:File|Image):[^&]+\\.(?:png|webp)", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    static final Pattern DIRECT = Pattern.compile("\\.(?:png|webp)(?:[?/#].*)?$",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern TITLE_PARAM = Pattern.compile("[?&]title=((?:File|Image):[^&]+)");
    private static final Pattern ARTICLE = Pattern.compile("^/(wiki/|w/)?[^:]+$");

    static String harvestPrompt(String wish) {
        String who = "the well-known character named in this wish: " + pyJson(wish);
        return "Right now, in ONE step, make " + HARVEST_SEARCHES + " web_search calls at the same time to find official "
                + "artwork image files of " + who + ", using the character's usual full name: (1) '<name> official artwork "
                + "png'; (2) '<name> <franchise> render png', where <franchise> is the series the character comes from "
                + "(e.g. 'The Wind in the Willows', not a single game's title); (3) '<name> png' with site: on the franchise's fan "
                + "wiki. Only query 3 may use site:. Do not open any page. "
                + "If the wish names no well-known character, make no calls and answer {}.";
    }

    /** refweb23.harvest(None, wish): the wiki pages (at most two) then the image addresses the searches found.
     *  The process is ended as soon as the three searches are in, 1.5 s after the first, or at 20 s. */
    public static List<String> harvest(MeshPictureRace.Procs procs, Muse muse, String wish)
            throws IOException, InterruptedException {
        Path work = workspace("refweb23h-");
        List<String> args = List.of("exec", "--json", "--workspace", work.toString(), "--model", MODEL,
                "--reasoning-effort", "low", "--disable-reminders", "--disable-shell", "--disable-write",
                "--approval-mode", "never", "--approval-judge", "off", "--no-foreign-personal-context",
                "-c", "run.system_prompt=\"You search the web for official reference pictures for a children's game.\"",
                harvestPrompt(wish));
        long t0 = System.nanoTime();
        Process p = procs.start(muse, args, work);
        List<String> urls = new ArrayList<>();
        List<String> pages = new ArrayList<>();
        try {
            BlockingQueue<Object> lines = new LinkedBlockingQueue<>();
            Object eof = new Object();
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = r.readLine()) != null) {
                        lines.add(l);
                    }
                } catch (IOException ignored) {
                    // ended
                } finally {
                    lines.add(eof);
                }
            }, "mesh-picture-harvest");
            reader.setDaemon(true);
            reader.start();
            drain(p.getErrorStream(), new StringBuilder());
            long first = -1;
            int n = 0;
            while (secs(t0) < HARVEST_TIMEOUT_S) {
                if (first >= 0 && (n >= HARVEST_SEARCHES || secs(first) > HARVEST_GRACE_S)) {
                    break;
                }
                Object o = lines.poll(200, TimeUnit.MILLISECONDS);
                if (o == null) {
                    if (!p.isAlive() && lines.isEmpty()) {
                        break;
                    }
                    continue;
                }
                if (o == eof) {
                    break;
                }
                JsonObject e = event((String) o);
                if (e == null || !"tool.result".equals(str(e.get("payload_type")))) {
                    continue;
                }
                JsonObject pl = e.get("payload") != null && e.get("payload").isJsonObject()
                        ? e.getAsJsonObject("payload") : new JsonObject();
                JsonObject facts = pl.get("correlation_facts") != null && pl.get("correlation_facts").isJsonObject()
                        ? pl.getAsJsonObject("correlation_facts") : new JsonObject();
                if (!"web_search".equals(str(facts.get("tool_name")))) {
                    continue;
                }
                String text = str(pl.get("text"));
                JsonObject d = event(text == null || text.isEmpty() ? "{}" : text);
                if (d == null) {
                    continue;
                }
                n++;
                if (first < 0) {
                    first = System.nanoTime();
                }
                JsonArray results = d.get("results") != null && d.get("results").isJsonArray()
                        ? d.getAsJsonArray("results") : new JsonArray();
                for (JsonElement x : results) {
                    if (!x.isJsonObject()) {
                        continue;
                    }
                    JsonElement ue = x.getAsJsonObject().get("url");
                    String u = (ue == null || ue.isJsonNull() ? "" : ue.isJsonPrimitive() ? ue.getAsString() : ue.toString()).strip();
                    String add = addressOf(u, pages);
                    if (add != null && !urls.contains(add)) {
                        urls.add(add);
                    }
                }
            }
        } finally {
            if (p.isAlive()) {
                MeshPictureRace.Procs.kill(p);
            }
            procs.done(p);
        }
        List<String> all = new ArrayList<>(pages);
        all.addAll(urls);
        return all;
    }

    private static double secs(long t0) {
        return (System.nanoTime() - t0) / 1e9;
    }

    /** One search result's address as refweb23.harvest keeps it: an image address (null: not one), or, for a wiki
     *  article page, added to {@code pages} (and null returned). */
    static String addressOf(String u, List<String> pages) {
        MeshPictureFetch.Url pu = MeshPictureFetch.Url.parse(u);
        if (!"https".equals(pu.scheme()) || pu.netloc().isEmpty() || DENY.matcher(u).find()) {
            return null;
        }
        Matcher m = TITLE_PARAM.matcher(u);
        if (m.find()) {
            String f = MeshPictureFetch.unquote(m.group(1));
            f = f.substring(f.indexOf(':') + 1);
            return pu.scheme() + "://" + pu.netloc().toLowerCase(java.util.Locale.ROOT) + pu.path()
                    + "?title=Special:FilePath/" + MeshPictureFetch.quote(f.replace(" ", "_"), "/");
        }
        if (FILE_PAGE.matcher(pu.path()).find() || DIRECT.matcher(pu.path()).find()) {
            return pu.scheme() + "://" + pu.netloc().toLowerCase(java.util.Locale.ROOT) + pu.path();
        }
        if (WIKI_HOST.matcher(pu.netloc()).find() && !NOT_PAGE.matcher(pu.netloc() + pu.path()).find()
                && ARTICLE.matcher(MeshPictureFetch.unquote(pu.path())).matches() && pages.size() < HARVEST_PAGES) {
            String page = pu.scheme() + "://" + pu.netloc().toLowerCase(java.util.Locale.ROOT) + pu.path();
            if (!pages.contains(page)) {
                pages.add(page);
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ pick (refpics22.pick)

    static final String PICK_SCHEMA = "{\"type\": \"object\", \"additionalProperties\": false, \"required\": "
            + "[\"pick\", \"why\", \"unsuitable\"], \"properties\": {\"pick\": {\"type\": \"integer\"}, \"why\": "
            + "{\"type\": \"string\"}, \"unsuitable\": {\"type\": \"array\", \"items\": {\"type\": \"integer\"}}}}";
    static final String SCENE = "The picture must be the character on a plain or white background: a picture with "
            + "scenery, a room, a vehicle, a machine or other objects behind or beside the character is not acceptable.\n";
    static final String MERCHSOFT = "Prefer the character itself as drawn or animated over a toy, figure, doll, plush, "
            + "LEGO or other merchandise version, a statue, or a collectible on a stand; pick a merchandise picture only "
            + "if no other picture fits.\n";

    /** The default picker's prompt (no arm: the background sentence and the soft no-merchandise preference). */
    static String pickPrompt(String cid, List<String> titles) {
        String name = cid.replace("_", " ");
        StringBuilder list = new StringBuilder();
        for (int i = 0; i < titles.size(); i++) {
            if (i > 0) {
                list.append('\n');
            }
            list.append(i + 1).append(": ").append(MeshPictureFetch.head(titles.get(i), 90));
        }
        return "The attached image is a numbered contact sheet of pictures found for " + name + ". Pick the ONE "
                + "number whose picture is best to build a 3D model of " + name + " from: exactly " + name + " (not a "
                + "relative, a baby or junior version, a costume or an alternate form of them), alone (no other "
                + "characters), the WHOLE body from head to feet with nothing cut off, a front or three-quarter view, "
                + "standing in a plain pose, holding nothing it only happens to hold in that picture (food, a power-up, "
                + "a ball, another character); a signature item the character always carries (a hero's hammer, sword or "
                + "shield) is part of it. Official artwork or a clean render, no vehicle, no logo, no text. "
                + SCENE + MERCHSOFT + "In `unsuitable`, list "
                + "every number that is not fit for a young child (violent, gory, frightening, rude, suggestive or adult) "
                + "or is clearly fan art or a parody; never pick one of those. Answer pick 0 if none fits. JSON only.\n"
                + "Each number's file name, as the site named it (a hint, not proof: read it for another character's "
                + "name, 'jr', 'baby', a logo, a cover, a screenshot, or an artist's credit):\n"
                + list;
    }

    /** Ember's answer to the pick: the object (or null: no answer) and the muse call's stderr, how long it took,
     *  whether the call was retried, whether it timed out. */
    record Pick(JsonObject answer, String stderr, double seconds, boolean retried, boolean timedOut) {}

    /** The pick call: timed out at {@code timeoutS}; one retry only for a FAST failure with no answer (under 8 s). */
    static Pick pick(MeshPictureRace.Procs procs, Muse muse, String cid, List<String> titles, Path contact,
                     double timeoutS) throws IOException, InterruptedException {
        Path work = workspace("refpick22-");
        Path sp = work.resolve("schema.json");
        Files.writeString(sp, PICK_SCHEMA);
        List<String> args = List.of("exec", "--json", "--trust-workspace", "--workspace", work.toString(), "--model",
                MODEL, "--reasoning-effort", "low", "--disable-reminders", "--disable-web-tools", "--preset", "empty",
                "--no-foreign-personal-context", "-c", "run.system_prompt=\"You pick pictures. JSON only.\"",
                "--output-schema", sp.toString(), "--image", contact.toAbsolutePath().toString(),
                pickPrompt(cid, titles));
        long t1 = System.nanoTime();
        boolean retried = false;
        while (true) {
            long tTry = System.nanoTime();
            Run r = run(procs, muse, args, work, (long) (timeoutS * 1000));
            if (r.timedOut()) {
                return new Pick(null, "", timeoutS, retried, true);
            }
            String text = outputText(r.stdout());
            if (!text.strip().isEmpty() || retried || secs(tTry) > 8) {
                return new Pick(firstObject(text), r.stderr(), secs(t1), retried, false);
            }
            retried = true;
        }
    }
}
