package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The named-character picture step of the detailed-creature job, in Java: {@code hqmesh.named_picture} ->
 * {@code e2epic23.one(1, name, first=True)}, the same race with the same timings and the same {@code picture.json}.
 * <pre>
 *   t=0   the wish ("make me NAME"): the open WEB search starts (MeshPictureEmber.harvest), and the classifier
 *   -&gt;    the classifier answers (wiki pages guessed)  -&gt; the WIKI lane: list candidates, download, pick
 *   -&gt;    the web search answers (image addresses)     -&gt; the WEB lane: download, pick
 * </pre>
 * The first clean picture wins and the other lane is ended (its Muse call killed); a lane with no picture is recorded
 * and the race waits for the other, at most 225 s. Timeouts as the Python's: the web search 70 s (its own stop at
 * 20 s), the web lane's wait for it 75 s, each lane 120 s (refpics22's process), each download 8 s, all downloads
 * 12 s from the lane's start, the pick 20 s; {@code in_time} is the 25 s deadline. With no clean picture the caller
 * makes the creature from the wish's words ({@link #failure} is the job's message for that). Minecraft-free.
 *
 * <p>One addition: the classifier call, which had no timeout in the Python (the server killed the whole job at 225
 * s), is bounded at the race's 225 s here, since an in-process step cannot be killed from outside.
 */
public final class MeshPictureRace {

    private MeshPictureRace() {}

    public static final double DEADLINE_S = 25;
    public static final double RACE_S = 225;
    public static final double WEB_SEARCH_S = 70;
    public static final double WEB_JOIN_S = 75;
    public static final double LANE_S = 120;

    // ------------------------------------------------------------------ the server's HTTP and muse

    /** urllib's fetch: redirects followed (https to http too), an HTTP error status is an IOException, only the
     *  User-Agent header. */
    public static MeshPictureFetch.Http http() {
        HttpClient c = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.ALWAYS)
                .version(HttpClient.Version.HTTP_1_1).connectTimeout(Duration.ofSeconds(8)).build();
        return (url, timeoutS) -> {
            HttpRequest rq = HttpRequest.newBuilder(URI.create(url)).header("User-Agent", MeshPictureFetch.UA)
                    .timeout(Duration.ofMillis((long) (timeoutS * 1000))).GET().build();
            try {
                HttpResponse<byte[]> r = c.send(rq, HttpResponse.BodyHandlers.ofByteArray());
                if (r.statusCode() >= 400) {
                    throw new IOException("HTTP Error " + r.statusCode() + ": " + url);
                }
                return r.body();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException("interrupted", e);
            }
        };
    }

    /** {@code muse} on PATH, on the server's subscription: the API keys are removed from its environment. */
    public static MeshPictureEmber.Muse muse() {
        return (args, cwd) -> {
            List<String> cmd = new ArrayList<>();
            cmd.add("muse");
            cmd.addAll(args);
            ProcessBuilder pb = new ProcessBuilder(cmd).directory(cwd.toFile());
            pb.environment().remove("MUSE_API_KEY");
            pb.environment().remove("META_API_KEY");
            Process p = pb.start();
            p.getOutputStream().close();
            return p;
        };
    }

    // ------------------------------------------------------------------ the race's processes

    /** The race's muse processes, in groups (the race, each lane), so a losing lane's can be ended
     *  (e2epic23.Procs). Once a group is over, starting another process in it is refused. */
    public static final class Procs {
        private final Procs parent;
        private final Set<Process> live = new HashSet<>();
        private final List<Procs> children = new ArrayList<>();
        private boolean over;

        public Procs() {
            this(null);
        }

        private Procs(Procs parent) {
            this.parent = parent;
        }

        synchronized Procs child() {
            Procs c = new Procs(this);
            children.add(c);
            if (over) {
                c.end();
            }
            return c;
        }

        synchronized boolean isOver() {
            return over || parent != null && parent.isOver();
        }

        /** Throws when the race (or this lane) is over. */
        void check() {
            if (isOver()) {
                throw new IllegalStateException("the race is over");
            }
        }

        Process start(MeshPictureEmber.Muse muse, List<String> args, Path cwd) throws IOException {
            synchronized (this) {
                check();
                Process p = muse.start(args, cwd);
                live.add(p);
                return p;
            }
        }

        synchronized void done(Process p) {
            live.remove(p);
        }

        static void kill(Process p) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        }

        /** Ends this group: every live process killed, and every lane under it. */
        public void end() {
            List<Process> ps;
            List<Procs> cs;
            synchronized (this) {
                over = true;
                ps = new ArrayList<>(live);
                cs = new ArrayList<>(children);
            }
            ps.forEach(Procs::kill);
            cs.forEach(Procs::end);
        }
    }

    // ------------------------------------------------------------------ the race

    /** kick23.slug. */
    static String slug(String s) {
        return s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
    }

    private static double since(long t0) {
        return (System.nanoTime() - t0) / 1e9;
    }

    private static Thread daemon(String name, Runnable r) {
        Thread t = new Thread(r, name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Runs {@code c} on its own daemon thread, at most {@code seconds}. */
    private static <T> T bounded(String name, Callable<T> c, double seconds)
            throws InterruptedException, ExecutionException, TimeoutException {
        FutureTask<T> f = new FutureTask<>(c);
        daemon(name, f);
        return f.get((long) (seconds * 1000), TimeUnit.MILLISECONDS);
    }

    /** e2epic23.one(1, name, first): the race for one character, its files under {@code out/r1/<cid>/}. */
    public static JsonObject race(String name, Path out, boolean first, MeshPictureFetch.Http http,
                                  MeshPictureEmber.Muse muse) throws IOException, InterruptedException {
        String cid = slug(name);
        Path d = out.resolve("r1").resolve(cid);
        Files.createDirectories(d);
        String text = "make me " + name;
        long t0 = System.nanoTime();
        JsonObject rec = new JsonObject();
        rec.addProperty("name", name);
        rec.addProperty("run", 1);
        JsonObject lanes = new JsonObject();
        rec.add("lanes", lanes);
        Procs procs = new Procs();
        Object lock = new Object();
        boolean[] over = {false};

        // the web search starts at the wish
        Procs webProcs = procs.child();
        List<String> webUrls = new ArrayList<>();
        double[] webT = {-1};
        Thread wt = daemon("mesh-picture-web-search", () -> {
            try {
                webUrls.addAll(bounded("mesh-picture-harvest",
                        () -> MeshPictureEmber.harvest(webProcs, muse, text), WEB_SEARCH_S));
            } catch (TimeoutException e) {
                webProcs.end();
            } catch (Exception e) {
                // a search that fails is a lane with no addresses
            }
            webT[0] = since(t0);
        });

        JsonObject c;
        try {
            long left = (long) (RACE_S * 1000);
            c = MeshPictureEmber.classify(procs, muse, text, left);
            if (c == null) {
                c = MeshPictureEmber.classify(procs, muse, text, left);
            }
        } catch (IOException | RuntimeException | InterruptedException e) {
            procs.end();
            throw e;
        }
        rec.addProperty("classify_s", MeshPictureFetch.round1(since(t0)));
        List<String> pages = new ArrayList<>();
        JsonElement wp = c == null ? null : c.get("wiki_pages");
        if (wp != null && wp.isJsonArray()) {
            for (JsonElement u : wp.getAsJsonArray()) {
                String s = u.isJsonPrimitive() ? u.getAsString() : u.toString();
                if (s.startsWith("http") && pages.size() < 3) {
                    pages.add(s);
                }
            }
        }
        JsonArray pa = new JsonArray();
        pages.forEach(pa::add);
        rec.add("pages", pa);

        class Lane {
            void run(String lane, List<String> urls, double tStart) {
                JsonObject pj;
                String ref = null;
                if (urls.isEmpty()) {
                    pj = new JsonObject();
                    pj.addProperty("error", "no addresses");
                } else {
                    Procs lp = procs.child();
                    Path lout = d.resolve("refs_" + lane).resolve(cid);
                    try {
                        pj = bounded("mesh-picture-lane-" + lane,
                                () -> MeshPictureFetch.lane(http, muse, lp, cid, urls, lout), LANE_S);
                        Path r = lout.resolve("ref.png");
                        ref = Files.exists(r) ? r.toAbsolutePath().toString() : null;
                    } catch (TimeoutException e) {
                        lp.end();
                        pj = error("TimeoutExpired: the lane took over " + (int) LANE_S + " s");
                    } catch (ExecutionException e) {
                        pj = error(String.valueOf(e.getCause()));
                    } catch (InterruptedException e) {
                        pj = error(e.toString());
                    }
                }
                double tEnd = since(t0);
                synchronized (lock) {
                    if (over[0]) {
                        return;
                    }
                    JsonObject l = new JsonObject();
                    l.addProperty("start_s", MeshPictureFetch.round1(tStart));
                    l.addProperty("done_s", MeshPictureFetch.round1(tEnd));
                    l.addProperty("picture", ref != null);
                    l.add("ref", ref == null ? JsonNull.INSTANCE : new JsonPrimitive(ref));
                    JsonElement rj = pj.get("ref");
                    String file = rj != null && rj.isJsonObject() ? MeshPictureEmber.str(rj.getAsJsonObject().get("title")) : null;
                    l.add("file", file == null ? JsonNull.INSTANCE : new JsonPrimitive(file));
                    l.addProperty("n_urls", urls.size());
                    for (String k : List.of("n_candidates", "list_s", "fetch_s", "pick_s")) {
                        JsonElement v = pj.get(k);
                        l.add(k, v == null ? JsonNull.INSTANCE : v);
                    }
                    String why = MeshPictureEmber.str(pj.get("why"));
                    if (why == null || why.isEmpty()) {
                        why = MeshPictureEmber.str(pj.get("error"));
                    }
                    l.addProperty("why", MeshPictureFetch.head(why == null ? "" : why, 300));
                    lanes.add(lane, l);
                    lock.notifyAll();
                }
            }
        }
        Lane lane = new Lane();
        double wikiStart = since(t0);
        daemon("mesh-picture-wiki", () -> lane.run("wiki", pages, wikiStart));
        daemon("mesh-picture-web", () -> {
            try {
                wt.join((long) (WEB_JOIN_S * 1000));
            } catch (InterruptedException e) {
                return;
            }
            List<String> urls;
            synchronized (lock) {
                if (over[0]) {
                    return;
                }
                rec.addProperty("web_search_s", MeshPictureFetch.round1(webT[0] >= 0 ? webT[0] : since(t0)));
                rec.add("web_named", JsonNull.INSTANCE);       // the harvest names no character
                urls = webT[0] >= 0 ? new ArrayList<>(webUrls) : List.of();
            }
            lane.run("web", urls, since(t0));
        });

        long end = System.nanoTime() + (long) (RACE_S * 1e9);
        synchronized (lock) {
            while (!(lanes.size() == 2 || first && anyPicture(lanes))) {
                long left = end - System.nanoTime();
                if (left <= 0) {
                    break;
                }
                TimeUnit.NANOSECONDS.timedWait(lock, left);
            }
            over[0] = true;
        }
        procs.end();
        String won = null;
        double best = 0;
        for (String k : lanes.keySet()) {
            JsonObject l = lanes.getAsJsonObject(k);
            if (l.get("picture").getAsBoolean()) {
                double t = l.get("done_s").getAsDouble();
                if (won == null || t < best || t == best && k.compareTo(won) < 0) {
                    won = k;
                    best = t;
                }
            }
        }
        if (won != null) {
            rec.addProperty("won", won);
            rec.addProperty("picture_s", best);
            rec.addProperty("in_time", best <= DEADLINE_S);
            rec.add("ref", lanes.getAsJsonObject(won).get("ref"));
            rec.add("file", lanes.getAsJsonObject(won).get("file"));
        } else {
            rec.add("won", JsonNull.INSTANCE);
            rec.add("picture_s", JsonNull.INSTANCE);
            rec.addProperty("in_time", false);
        }
        return rec;
    }

    private static boolean anyPicture(JsonObject lanes) {
        for (String k : lanes.keySet()) {
            if (lanes.getAsJsonObject(k).get("picture").getAsBoolean()) {
                return true;
            }
        }
        return false;
    }

    private static JsonObject error(String e) {
        JsonObject o = new JsonObject();
        o.addProperty("error", e);
        return o;
    }

    /** hqmesh.named_picture: the race (first clean picture wins) into {@code job/picture/}, its record written to
     *  {@code job/picture.json}. The record's {@code ref} is the picture, absent when there is none
     *  ({@link #failure}). */
    public static JsonObject namedPicture(String name, Path job, MeshPictureFetch.Http http, MeshPictureEmber.Muse muse)
            throws IOException, InterruptedException {
        JsonObject rec = race(name, job.resolve("picture"), true, http, muse);
        MeshPictureFetch.write(rec, job.resolve("picture.json"));
        return rec;
    }

    /** The job's message when there is no clean picture (hqmesh's Fail), or null when there is one. */
    public static String failure(JsonObject rec, String name) {
        JsonElement ref = rec.get("ref");
        if (ref != null && !ref.isJsonNull() && !ref.getAsString().isEmpty()) {
            return null;
        }
        StringBuilder whys = new StringBuilder("{");
        JsonObject lanes = rec.has("lanes") ? rec.getAsJsonObject("lanes") : new JsonObject();
        for (String k : lanes.keySet()) {
            if (whys.length() > 1) {
                whys.append(", ");
            }
            String why = MeshPictureEmber.str(lanes.getAsJsonObject(k).get("why"));
            whys.append(MeshPictureEmber.pyJson(k)).append(": ").append(why == null ? "null" : MeshPictureEmber.pyJson(why));
        }
        whys.append('}');
        return "picture: no clean picture of " + pyRepr(name) + " (lanes: " + MeshPictureFetch.head(whys.toString(), 300) + ")";
    }

    /** Python's repr of a string (the common cases: quotes and backslashes). */
    static String pyRepr(String s) {
        char q = s.contains("'") && !s.contains("\"") ? '"' : '\'';
        StringBuilder b = new StringBuilder().append(q);
        for (char ch : s.toCharArray()) {
            if (ch == '\\' || ch == q) {
                b.append('\\');
            }
            b.append(ch);
        }
        return b.append(q).toString();
    }
}
