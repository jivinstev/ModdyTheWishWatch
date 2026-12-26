package com.moddingfromamod.species.mesh;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * One lane of the named-character picture step: the prototype's {@code refpics22.py} as the race runs it
 * ({@code REFS_RANK=full}, the default picker), ported decision for decision. From a lane's addresses (wiki pages
 * and/or image addresses) it lists candidate pictures the way the game finds artwork (each page's MediaWiki image
 * list, PNG/WebP only, a 512 px thumbnail; the wiki's own file search; the wiki's page search when the page gave no
 * artwork), ranks them (named for the character, then render/artwork, then taller than wide and big), downloads the
 * top 16 eight at a time within a 12 s budget (a web picture must be a cut-out of at least 200 px), keeps 8, lays them
 * on white, makes the numbered contact sheet and has Ember pick one ({@link MeshPictureEmber#pick}). It writes what
 * refpics22 wrote: {@code cand_NN.png}, {@code contact.png}, {@code pick.json} and, when a picture was picked,
 * {@code ref.png}. Minecraft-free.
 */
public final class MeshPictureFetch {

    private MeshPictureFetch() {}

    /** Fetches a URL's body ({@code urllib.request.urlopen}: redirects followed, an HTTP error status throws). The
     *  URL is already quoted. The server's is {@link MeshPictureRace#http()}; a test gives recorded answers. */
    public interface Http {
        byte[] get(String url, double timeoutS) throws IOException;
    }

    static final String UA = "moddy/1.0 (blocky art reference)";
    static final int MIN_EDGE = 200;
    static final int THUMB = 512;
    public static final int KEEP = 8;
    public static final double GET_TIMEOUT_S = 8;
    public static final double FETCH_BUDGET_S = 12;
    public static final double PICK_TIMEOUT_S = 20;
    private static final Set<String> ALPHA = Set.of("image/png", "image/webp");
    private static final int UNI = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;

    /** refpics22.get: the URL quoted as Python quoted it (letters outside ASCII encoded, its punctuation kept). */
    static byte[] get(Http http, String url, double timeoutS) throws IOException {
        return http.get(quote(url, ":/?&=%#+,;@!$'()*~"), timeoutS);
    }

    static String getText(Http http, String url) throws IOException {
        return new String(get(http, url, GET_TIMEOUT_S), StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------------ Python's text and URL helpers

    /** {@code urllib.parse.quote(s, safe)}. */
    static String quote(String s, String safe) {
        StringBuilder b = new StringBuilder();
        for (byte x : s.getBytes(StandardCharsets.UTF_8)) {
            int c = x & 0xff;
            if (c < 0x80 && (Character.isLetterOrDigit(c) || "_.-~".indexOf(c) >= 0 || safe.indexOf(c) >= 0)) {
                b.append((char) c);
            } else {
                b.append('%').append(String.format("%02X", c));
            }
        }
        return b.toString();
    }

    /** {@code urllib.parse.unquote(s)}: %XX runs decoded as UTF-8, errors replaced; a stray % kept. */
    static String unquote(String s) {
        if (s.indexOf('%') < 0) {
            return s;
        }
        StringBuilder b = new StringBuilder();
        ByteArrayOutputStream run = new ByteArrayOutputStream();
        int i = 0;
        while (i < s.length()) {
            char c = s.charAt(i);
            if (c == '%' && i + 2 < s.length() && hex(s.charAt(i + 1)) >= 0
                    && hex(s.charAt(i + 2)) >= 0) {
                run.write(hex(s.charAt(i + 1)) * 16 + hex(s.charAt(i + 2)));
                i += 3;
                continue;
            }
            if (run.size() > 0) {
                b.append(run.toString(StandardCharsets.UTF_8));
                run.reset();
            }
            b.append(c);
            i++;
        }
        if (run.size() > 0) {
            b.append(run.toString(StandardCharsets.UTF_8));
        }
        return b.toString();
    }

    private static int hex(char c) {
        return Character.digit(c, 16) >= 0 && c < 0x80 ? Character.digit(c, 16) : -1;
    }

    /** The first n code points ({@code s[:n]}). */
    static String head(String s, int n) {
        if (s == null) {
            return null;
        }
        return s.codePointCount(0, s.length()) <= n ? s : s.substring(0, s.offsetByCodePoints(0, n));
    }

    /** The last n code points ({@code s[-n:]}). */
    static String tail(String s, int n) {
        int c = s.codePointCount(0, s.length());
        return c <= n ? s : s.substring(s.offsetByCodePoints(0, c - n));
    }

    /** {@code round(x, 1)}. */
    static double round1(double x) {
        return new BigDecimal(x).setScale(1, RoundingMode.HALF_EVEN).doubleValue();
    }

    /** {@code urllib.parse.urlparse}: scheme, netloc, path (params split off the last segment). */
    record Url(String scheme, String netloc, String path) {
        static Url parse(String url) {
            String scheme = "";
            String rest = url;
            int colon = url.indexOf(':');
            if (colon > 0 && Character.isLetter(url.charAt(0)) && url.substring(0, colon).chars()
                    .allMatch(ch -> ch < 0x80 && (Character.isLetterOrDigit(ch) || ch == '+' || ch == '-' || ch == '.'))) {
                scheme = url.substring(0, colon).toLowerCase(Locale.ROOT);
                rest = url.substring(colon + 1);
            }
            String netloc = "";
            if (rest.startsWith("//")) {
                int end = rest.length();
                for (char d : new char[] {'/', '?', '#'}) {
                    int k = rest.indexOf(d, 2);
                    if (k >= 0 && k < end) {
                        end = k;
                    }
                }
                netloc = rest.substring(2, end);
                rest = rest.substring(end);
            }
            int h = rest.indexOf('#');
            if (h >= 0) {
                rest = rest.substring(0, h);
            }
            int q = rest.indexOf('?');
            if (q >= 0) {
                rest = rest.substring(0, q);
            }
            int semi = rest.contains("/") ? rest.indexOf(';', rest.lastIndexOf('/')) : rest.indexOf(';');
            if (semi >= 0) {
                rest = rest.substring(0, rest.indexOf(';'));
            }
            return new Url(scheme, netloc, rest);
        }
    }

    // ------------------------------------------------------------------ listing a page's candidates

    private static ExecutorService pool(int n, String name) {
        return Executors.newFixedThreadPool(n, r -> {
            Thread t = new Thread(r, name);
            t.setDaemon(true);
            return t;
        });
    }

    private static JsonObject obj(JsonElement e, String k) {
        JsonElement v = e != null && e.isJsonObject() ? e.getAsJsonObject().get(k) : null;
        return v != null && v.isJsonObject() ? v.getAsJsonObject() : new JsonObject();
    }

    /** {@code (d.get("query") or {}).get("pages") or {}}.values(); a pages LIST throws, as .values() would. */
    private static List<JsonObject> pages(JsonElement d) {
        JsonElement p = obj(d, "query").get("pages");
        List<JsonObject> out = new ArrayList<>();
        if (p == null || p.isJsonNull()) {
            return out;
        }
        for (var e : p.getAsJsonObject().entrySet()) {
            out.add(e.getValue().getAsJsonObject());
        }
        return out;
    }

    private static boolean startsObject(String body) {
        return body.strip().startsWith("{");
    }

    /** The imageinfo of one page as a candidate, or null when it is not PNG/WebP or under 200 px. */
    private static JsonObject imageCandidate(JsonObject pg, String src, String origin) {
        JsonElement iis = pg.get("imageinfo");
        JsonObject ii = iis != null && iis.isJsonArray() && iis.getAsJsonArray().size() > 0
                ? iis.getAsJsonArray().get(0).getAsJsonObject() : new JsonObject();
        String mime = MeshPictureEmber.str(ii.get("mime"));
        double w = num(ii.get("width"), 0);
        double h = num(ii.get("height"), 0);
        if (mime == null || !ALPHA.contains(mime) || w < MIN_EDGE || h < MIN_EDGE) {
            return null;
        }
        JsonObject c = new JsonObject();
        String title = MeshPictureEmber.str(pg.get("title"));
        c.addProperty("title", title == null ? "" : title);
        String u = MeshPictureEmber.str(ii.get("thumburl"));
        if (u == null || u.isEmpty()) {
            u = MeshPictureEmber.str(ii.get("url"));
        }
        c.add("url", u == null ? JsonNull.INSTANCE : new JsonPrimitive(u));
        c.add("w", ii.get("width"));
        c.add("h", ii.get("height"));
        c.addProperty("src", src);
        c.addProperty("origin", origin);
        return c;
    }

    private static double num(JsonElement e, double dflt) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isNumber() ? e.getAsDouble() : dflt;
    }

    private static String url(JsonObject c) {
        return MeshPictureEmber.str(c.get("url"));
    }

    private static final Pattern PARENS = Pattern.compile("\\(.*?\\)");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final Pattern ARTY = Pattern.compile("render|artwork|official", UNI);
    private static final Set<String> STOP = Set.of("the", "of", "and");

    private static List<String> words(String s) {
        List<String> out = new ArrayList<>();
        for (String w : NON_ALNUM.split(s, -1)) {
            if (!w.isEmpty() && !STOP.contains(w)) {
                out.add(w);
            }
        }
        return out;
    }

    /** images_full: ALL the article's file names (3 pages of them at most), PNG/WebP kept, ranked by name, sizes for
     *  the top 50. null: this address is not the wiki's API. A disambiguation page: no artwork ([]). */
    static List<JsonObject> imagesFull(Http http, String api, String t, String src) throws IOException {
        String q0 = api + "?action=query&redirects=1&prop=images%7Cpageprops&ppprop=disambiguation&imlimit=max&format=json"
                + "&titles=" + quote(t, "/");
        List<String> names = new ArrayList<>();
        String cont = "";
        for (int i = 0; i < 3; i++) {
            String body = getText(http, q0 + cont);
            if (!startsObject(body)) {
                return null;
            }
            JsonElement d = JsonParser.parseString(body);
            for (JsonObject pg : pages(d)) {
                if (obj(pg, "pageprops").has("disambiguation")) {
                    return new ArrayList<>();
                }
                JsonElement im = pg.get("images");
                if (im != null && im.isJsonArray()) {
                    for (JsonElement x : im.getAsJsonArray()) {
                        names.add(x.getAsJsonObject().get("title").getAsString());
                    }
                }
            }
            String c = MeshPictureEmber.str(obj(d, "continue").get("imcontinue"));
            if (c == null || c.isEmpty()) {
                break;
            }
            cont = "&imcontinue=" + quote(c, "/");
        }
        Pattern ext = Pattern.compile("\\.(png|webp)$", UNI);
        names.removeIf(n -> !ext.matcher(n).find());
        List<String> ws = words(PARENS.matcher(t.toLowerCase(Locale.ROOT)).replaceAll(" "));
        List<String> ranked = new ArrayList<>(names);
        ranked.sort(Comparator.comparingInt((String n) -> {
            String low = NON_ALNUM.matcher(n.toLowerCase(Locale.ROOT)).replaceAll(" ");
            int s = 0;
            for (String w : ws) {
                s += low.contains(w) ? 1 : 0;
            }
            return -s;
        }).thenComparingInt(n -> ARTY.matcher(n).find() ? -1 : 0));
        List<JsonObject> out = new ArrayList<>();
        if (!ranked.isEmpty()) {
            List<String> batch = ranked.subList(0, Math.min(50, ranked.size()));
            String q = api + "?action=query&prop=imageinfo&iiprop=url%7Csize%7Cmime&iiurlwidth=" + THUMB
                    + "&format=json&titles=" + quote(String.join("|", batch), "/");
            JsonElement d = JsonParser.parseString(getText(http, q));
            for (JsonObject pg : pages(d)) {
                JsonObject c = imageCandidate(pg, src, "page");
                if (c != null) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    /** files: the wiki's own FILE search (namespace 6) for "NAME render" then "NAME", deduplicated by address. */
    static List<JsonObject> files(Http http, String api, String t, String src) throws IOException {
        String name = Pattern.compile("\\s*\\(.*?\\)\\s*").matcher(t.replace("_", " ")).replaceAll(" ").strip();
        List<JsonObject> out = new ArrayList<>();
        Set<String> have = new HashSet<>();
        for (String term : List.of(name + " render", name)) {
            String q = api + "?action=query&generator=search&gsrnamespace=6&gsrlimit=30&gsrsearch=" + quote(term, "/")
                    + "&prop=imageinfo&iiprop=url%7Csize%7Cmime&iiurlwidth=" + THUMB + "&format=json";
            String body = getText(http, q);
            if (!startsObject(body)) {
                continue;
            }
            for (JsonObject pg : pages(JsonParser.parseString(body))) {
                JsonObject c = imageCandidate(pg, src, "files");
                if (c != null && have.add(String.valueOf(url(c)))) {
                    out.add(c);
                }
            }
        }
        return out;
    }

    private interface Lister {
        List<JsonObject> list() throws Exception;
    }

    /** {@code safe(fn, ...)}: any failure is None. */
    private static Callable<List<JsonObject>> safe(Lister l) {
        return () -> {
            try {
                return l.list();
            } catch (Exception | Error e) {
                return null;
            }
        };
    }

    /** refpics22.candidates(src): both API addresses at once (a wiki answers one), on each the article's file list
     *  and the file search; the first address to answer as an API is used; the page search only when the article
     *  itself gave no artwork. */
    static List<JsonObject> candidates(Http http, String src) throws InterruptedException {
        Url u = Url.parse(src);
        String title = unquote(u.path().contains("/wiki/") ? u.path().substring(u.path().indexOf("/wiki/") + 6)
                : u.path().replaceFirst("^/+", ""));
        if (title.isEmpty()) {
            return new ArrayList<>();
        }
        String root = u.scheme() + "://" + u.netloc();
        List<String> apis = List.of(root + "/w/api.php", root + "/api.php");
        ExecutorService ex = pool(8, "mesh-picture-list");
        try {
            CompletionService<List<JsonObject>> firsts = new ExecutorCompletionService<>(ex);
            java.util.Map<Future<List<JsonObject>>, String> apiOf = new java.util.HashMap<>();
            java.util.Map<String, Future<List<JsonObject>>> filesOf = new java.util.HashMap<>();
            for (String api : apis) {
                apiOf.put(firsts.submit(safe(() -> imagesFull(http, api, title, src))), api);
                filesOf.put(api, ex.submit(safe(() -> files(http, api, title, src))));
            }
            for (int i = 0; i < apis.size(); i++) {
                Future<List<JsonObject>> lj = firsts.take();
                String api = apiOf.get(lj);
                List<JsonObject> out = result(lj);
                if (out == null) {
                    continue;
                }
                out = new ArrayList<>(out);
                boolean pageArt = !out.isEmpty();
                Set<String> have = new HashSet<>();
                for (JsonObject c : out) {
                    have.add(String.valueOf(url(c)));
                }
                List<JsonObject> fs = result(filesOf.get(api));
                for (JsonObject c : fs == null ? List.<JsonObject>of() : fs) {
                    if (!have.contains(String.valueOf(url(c)))) {
                        out.add(c);
                    }
                }
                if (!pageArt) {
                    try {
                        JsonElement sr = JsonParser.parseString(getText(http, api
                                + "?action=query&list=search&srlimit=3&format=json&srsearch="
                                + quote(title.replace("_", " "), "/")));
                        List<String> hits = new ArrayList<>();
                        JsonElement search = obj(sr, "query").get("search");
                        if (search != null && !search.isJsonNull()) {
                            for (JsonElement h : search.getAsJsonArray()) {
                                String ht = MeshPictureEmber.str(h.getAsJsonObject().get("title"));
                                if (ht != null && !ht.isEmpty()
                                        && !ht.replace(" ", "_").equals(title.replace(" ", "_"))) {
                                    hits.add(ht);
                                }
                            }
                        }
                        List<Future<List<JsonObject>>> got = new ArrayList<>();
                        for (String ht : hits) {
                            got.add(ex.submit(safe(() -> imagesFull(http, api, ht, src))));
                        }
                        for (Future<List<JsonObject>> g : got) {
                            List<JsonObject> r = result(g);
                            if (r != null) {
                                out.addAll(r);
                            }
                        }
                    } catch (IOException | RuntimeException ignored) {
                        // no search: the page's own candidates stand
                    }
                }
                return out;
            }
            return new ArrayList<>();
        } finally {
            ex.shutdownNow();
        }
    }

    private static List<JsonObject> result(Future<List<JsonObject>> f) throws InterruptedException {
        try {
            return f.get();
        } catch (ExecutionException e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ the lane (refpics22.main)

    private static final Pattern FILE_PAGE = Pattern.compile("(https?://[^/]+)(/wiki)?/(?:File|Image):(.+)$");
    private static final Pattern IMAGE_URL = Pattern.compile(
            "\\.(png|webp)(\\b|$)|static\\.wikia\\.nocookie\\.net/.+/images/|upload\\.wikimedia\\.org/",
            UNI | Pattern.UNICODE_CHARACTER_CLASS);

    private static JsonObject direct(String s) {
        JsonObject c = new JsonObject();
        c.addProperty("title", head(s.substring(s.lastIndexOf('/') + 1), 80));
        c.addProperty("url", s);
        c.addProperty("w", 1);
        c.addProperty("h", 1);
        c.addProperty("src", s);
        c.addProperty("direct", true);
        return c;
    }

    /** The lane's candidates from its addresses, in source order, deduplicated (refpics22.main's listing). */
    static List<JsonObject> listAll(Http http, List<String> srcs) throws InterruptedException {
        List<JsonObject> cands = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        List<String> pending = new ArrayList<>();
        for (String s0 : srcs) {
            String s = s0;
            Matcher fm = FILE_PAGE.matcher(s);
            if (fm.matches()) {
                s = fm.group(1) + (fm.group(2) == null ? "" : fm.group(2)) + "/Special:FilePath/" + fm.group(3);
            }
            if (s.contains("Special:FilePath/")) {
                if (seen.add(s)) {
                    cands.add(direct(s));
                }
                continue;
            }
            pending.add(s);
        }
        ExecutorService ex = pool(Math.max(1, Math.min(8, pending.size())), "mesh-picture-pages");
        try {
            List<Future<List<JsonObject>>> found = new ArrayList<>();
            for (String s : pending) {
                found.add(ex.submit(() -> {
                    if (IMAGE_URL.matcher(s).find() && !s.contains("/wiki/")) {
                        return List.of(direct(s));
                    }
                    try {
                        return candidates(http, s);
                    } catch (RuntimeException e) {
                        return List.of();
                    }
                }));
            }
            for (Future<List<JsonObject>> f : found) {
                List<JsonObject> got = result(f);
                for (JsonObject c : got == null ? List.<JsonObject>of() : got) {
                    if (seen.add(String.valueOf(url(c)))) {
                        cands.add(c);
                    }
                }
            }
        } finally {
            ex.shutdownNow();
        }
        return cands;
    }

    /** Which candidates reach the picker: named for the character first, then render/artwork, then taller than wide
     *  and big (only boosts; a stable sort, as Python's). */
    static void rank(List<JsonObject> cands, String cid) {
        List<String> ws = words(cid.toLowerCase(Locale.ROOT));
        List<Pattern> wp = new ArrayList<>();
        for (String w : ws) {
            wp.add(Pattern.compile("\\b" + Pattern.quote(w) + "\\b", Pattern.UNICODE_CHARACTER_CLASS));
        }
        cands.sort(Comparator.comparingInt((JsonObject c) -> {
            String t = NON_ALNUM.matcher(title(c).toLowerCase(Locale.ROOT)).replaceAll(" ");
            if (wp.isEmpty()) {
                return 0;
            }
            for (Pattern p : wp) {
                if (!p.matcher(t).find()) {
                    return 0;
                }
            }
            return -1;
        }).thenComparingInt(c -> ARTY.matcher(title(c)).find() ? -1 : 0)
                .thenComparingInt(c -> num(c.get("h"), 0) >= num(c.get("w"), 0) * 0.8 ? -1 : 0)
                .thenComparingDouble(c -> -(num(c.get("w"), 0) * num(c.get("h"), 0))));
    }

    private static String title(JsonObject c) {
        String t = MeshPictureEmber.str(c.get("title"));
        return t == null ? "" : t;
    }

    private static boolean isDirect(JsonObject c) {
        return c.has("direct") && c.get("direct").getAsBoolean();
    }

    /** A candidate's picture on white, or null: a web picture that is not a cut-out (alpha) of 200 px or more. */
    private static int[][] load(Http http, JsonObject c) throws IOException {
        String u = url(c);
        if (u == null) {
            throw new IOException("no address");
        }
        MeshPictureImage.Rgba raw = MeshPictureImage.decode(get(http, u, GET_TIMEOUT_S));
        if (isDirect(c) && (!raw.cutoutMode() || Math.min(raw.width(), raw.height()) < MIN_EDGE)) {
            return null;
        }
        return new int[][] {{raw.width(), raw.height()}, MeshPictureImage.onWhite(raw)};
    }

    /** What refpics22.main does for one lane: candidates -> downloads -> contact sheet -> Ember's pick. Writes
     *  {@code out/{cand_NN.png, contact.png, pick.json, ref.png}} and returns pick.json's contents. */
    public static JsonObject lane(Http http, MeshPictureEmber.Muse muse, MeshPictureRace.Procs procs, String cid,
                                  List<String> srcs, Path out) throws IOException, InterruptedException {
        Files.createDirectories(out);
        long t0 = System.nanoTime();
        List<JsonObject> cands = listAll(http, srcs);
        double listS = round1((System.nanoTime() - t0) / 1e9);
        rank(cands, cid);
        List<JsonObject> top = cands.subList(0, Math.min(cands.size(), KEEP * 2));
        ExecutorService pool = pool(8, "mesh-picture-fetch");
        List<int[][]> loaded = new ArrayList<>();
        List<JsonObject> loadedC = new ArrayList<>();
        try {
            List<Future<int[][]>> futs = new ArrayList<>();
            for (JsonObject c : top) {
                futs.add(pool.submit(() -> load(http, c)));
            }
            // wait(futures, timeout=max(1, budget - elapsed)): what is done by then is what was loaded
            long now = System.nanoTime();
            long deadline = now + (long) (Math.max(1.0, FETCH_BUDGET_S - (now - t0) / 1e9) * 1e9);
            for (Future<int[][]> f : futs) {
                long left = deadline - System.nanoTime();
                try {
                    f.get(Math.max(0, left), TimeUnit.NANOSECONDS);
                } catch (TimeoutException | ExecutionException e) {
                    // not done in the budget, or it failed: left out
                }
            }
            for (int i = 0; i < futs.size(); i++) {
                Future<int[][]> f = futs.get(i);
                if (f.isDone() && !f.isCancelled()) {
                    try {
                        int[][] r = f.get();
                        if (r != null) {
                            loaded.add(r);
                            loadedC.add(top.get(i));
                        }
                    } catch (ExecutionException ignored) {
                        // failed
                    }
                }
            }
        } finally {
            pool.shutdownNow();
        }
        procs.check();
        List<JsonObject> got = new ArrayList<>();
        List<MeshPictureImage.Rgb> pics = new ArrayList<>();
        for (int i = 0; i < loaded.size() && got.size() < KEEP; i++) {
            JsonObject c = loadedC.get(i);
            int[][] r = loaded.get(i);
            if (isDirect(c)) {
                c.addProperty("w", r[0][0]);
                c.addProperty("h", r[0][1]);
            }
            String file = String.format("cand_%02d.png", got.size() + 1);
            MeshPictureImage.writePng(r[1], r[0][0], r[0][1], out.resolve(file));
            c.addProperty("file", file);
            got.add(c);
            pics.add(new MeshPictureImage.Rgb(r[0][0], r[0][1], r[1]));
        }
        double fetchS = round1((System.nanoTime() - t0) / 1e9);
        JsonArray sources = new JsonArray();
        srcs.forEach(sources::add);
        if (got.isEmpty()) {
            JsonObject res = new JsonObject();
            res.addProperty("error", "no pictures");
            res.add("sources", sources);
            write(res, out.resolve("pick.json"));
            return res;
        }
        MeshPictureImage.Rgb sheet = MeshPictureImage.contactSheet(pics);
        Path contact = out.resolve("contact.png");
        MeshPictureImage.writePng(sheet.rgb(), sheet.width(), sheet.height(), contact);
        JsonObject res = pick(muse, procs, cid, out, got, sources, cands.size(), fetchS, contact);
        res.addProperty("list_s", listS);
        write(res, out.resolve("pick.json"));
        return res;
    }

    private static JsonArray arr(List<JsonObject> l) {
        JsonArray a = new JsonArray();
        l.forEach(a::add);
        return a;
    }

    /** refpics22.pick with the default picker: the answer read, a picture it calls unsuitable never used. */
    static JsonObject pick(MeshPictureEmber.Muse muse, MeshPictureRace.Procs procs, String cid, Path out,
                           List<JsonObject> got, JsonArray sources, int nCands, double fetchS, Path contact)
            throws IOException, InterruptedException {
        List<String> titles = new ArrayList<>();
        got.forEach(c -> titles.add(title(c)));
        MeshPictureEmber.Pick p = MeshPictureEmber.pick(procs, muse, cid, titles, contact, PICK_TIMEOUT_S);
        JsonObject res = new JsonObject();
        res.addProperty("char", cid);
        res.add("arm", JsonNull.INSTANCE);
        if (p.timedOut()) {
            res.addProperty("error", "pick timed out");
            res.add("kept", arr(got));
            res.add("sources", sources);
            res.addProperty("fetch_s", fetchS);
            res.addProperty("pick_s", PICK_TIMEOUT_S);
            res.addProperty("n_candidates", nCands);
            res.addProperty("retried", p.retried());
            return res;
        }
        JsonObject ans = p.answer();
        if (ans == null) {
            ans = new JsonObject();
            ans.addProperty("pick", 0);
            ans.addProperty("why", "no answer: " + tail(p.stderr(), 300));
        }
        int pick = integer(ans.get("pick"), 0);
        List<Integer> bad = new ArrayList<>();
        JsonElement un = ans.get("unsuitable");
        if (un != null && un.isJsonArray()) {
            for (JsonElement x : un.getAsJsonArray()) {
                Integer v = intOrNull(x);
                if (v != null) {
                    bad.add(v);
                }
            }
        }
        res.add("sources", sources);
        res.addProperty("n_candidates", nCands);
        res.add("kept", arr(got));
        res.addProperty("pick", pick);
        JsonElement why = ans.get("why");
        res.add("why", why == null ? JsonNull.INSTANCE : why);
        JsonArray ba = new JsonArray();
        bad.forEach(ba::add);
        res.add("unsuitable", ba);
        res.addProperty("fetch_s", fetchS);
        res.addProperty("pick_s", round1(p.seconds()));
        res.addProperty("retried", p.retried());
        if (bad.contains(pick)) {
            res.addProperty("pick_refused", pick);
            pick = 0;
            res.addProperty("pick", 0);
        }
        if (pick >= 1 && pick <= got.size()) {
            procs.check();
            Files.copy(out.resolve(MeshPictureEmber.str(got.get(pick - 1).get("file"))), out.resolve("ref.png"),
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            res.add("ref", got.get(pick - 1));
        }
        return res;
    }

    /** Python's {@code isinstance(x, int)} (a bool is one) as an int, else null. */
    private static Integer intOrNull(JsonElement x) {
        if (x == null || !x.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive p = x.getAsJsonPrimitive();
        if (p.isBoolean()) {
            return p.getAsBoolean() ? 1 : 0;
        }
        if (p.isNumber() && p.getAsString().matches("-?\\d+")) {
            return p.getAsInt();
        }
        return null;
    }

    private static int integer(JsonElement x, int dflt) {
        Integer v = intOrNull(x);
        return v == null ? dflt : v;
    }

    static void write(JsonObject o, Path to) throws IOException {
        Files.createDirectories(to.toAbsolutePath().getParent());
        Files.writeString(to, new GsonBuilder().setPrettyPrinting().serializeNulls().disableHtmlEscaping().create()
                .toJson(o));
    }

    /** The candidate addresses as a set (tests). */
    static Set<String> urls(List<JsonObject> cands) {
        Set<String> s = new LinkedHashSet<>();
        cands.forEach(c -> s.add(url(c)));
        return s;
    }
}
