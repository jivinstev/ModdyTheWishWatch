package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import javax.imageio.ImageIO;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The named-character picture race in Java ({@link MeshPictureRace}, {@link MeshPictureFetch}, {@link MeshPictureEmber},
 * {@link MeshPictureImage}) is the Python's ({@code hqmesh.named_picture} -> {@code e2epic23.one}), held to what
 * the Python decided on the SAME recorded inputs. The fixture ({@code hqmesh/picture/}, made by
 * {@code tools/hqmesh-dev/picture_fixture.py}) is a synthetic world, no real character and no picture from the web: a
 * fable fox, "Reynard the Fox", on two made-up wikis and an image host, every HTTP answer a file ({@code http.json}),
 * every Ember answer a recorded {@code muse exec} event stream ({@code muse.json}). The Python ran on it with its
 * urlopen answered from the recording and a fake {@code muse} on PATH; {@code python_both/} (both lanes to the end)
 * and {@code python_first/} (first clean picture wins) hold what it decided, the URLs it asked for and every muse call's
 * arguments.
 *
 * <p>Exact: the record (lanes, winner, file, pages), each lane's {@code pick.json} (candidates kept and their order,
 * sizes, sources, the pick, a refused pick), every URL fetched, and every muse call's arguments (so the prompts,
 * schemas and flags are the Python's word for word). Close, not exact, for the pictures: the Java lays a picture on
 * white and shrinks it for the contact sheet with its own arithmetic (no image library's code is
 * ported, and the sheet only feeds Ember's pick), so a candidate on white may differ from the Python's by one level
 * of rounding where it is partly transparent, and the sheet is held to the Python's layout (its size, where each
 * picture sits) and to its look within a level on average. Timings are not compared (they are wall-clock).
 */
class MeshPictureTest {

    private static Path fix() {
        try {
            return Path.of(MeshPictureTest.class.getResource("/mesh/picture/http.json").toURI()).getParent();
        } catch (java.net.URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }

    private static JsonElement json(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p));
    }

    // ------------------------------------------------------------------ recorded HTTP and muse

    static final class FakeHttp implements MeshPictureFetch.Http {
        final JsonObject map;
        final Set<String> asked = Collections.newSetFromMap(new ConcurrentHashMap<>());

        FakeHttp() throws IOException {
            map = json(fix().resolve("http.json")).getAsJsonObject();
        }

        @Override
        public byte[] get(String url, double timeoutS) throws IOException {
            asked.add(url);
            JsonObject e = map.has(url) ? map.getAsJsonObject(url) : null;
            if (e == null || e.get("status").getAsInt() >= 400) {
                throw new IOException("HTTP Error 404: " + url);
            }
            return Files.readAllBytes(fix().resolve("files").resolve(e.get("file").getAsString()));
        }
    }

    /** A muse process that answers a recorded stream after a delay, and can be killed before it does. */
    static final class FakeProcess extends Process {
        final byte[] out;
        final long readyAt;
        final CountDownLatch exited = new CountDownLatch(1);
        volatile boolean killed;

        FakeProcess(byte[] out, long delayMs) {
            this.out = out;
            this.readyAt = System.nanoTime() + delayMs * 1_000_000L;
            Thread t = new Thread(() -> {
                try {
                    long left = readyAt - System.nanoTime();
                    if (left > 0) {
                        TimeUnit.NANOSECONDS.sleep(left);
                    }
                } catch (InterruptedException ignored) {
                    // ended
                }
                exited.countDown();
            });
            t.setDaemon(true);
            t.start();
        }

        @Override
        public OutputStream getOutputStream() {
            return OutputStream.nullOutputStream();
        }

        @Override
        public InputStream getInputStream() {
            return new InputStream() {
                InputStream in;

                @Override
                public int read() throws IOException {
                    byte[] b = new byte[1];
                    return read(b, 0, 1) < 0 ? -1 : b[0] & 0xff;
                }

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    try {
                        exited.await();
                    } catch (InterruptedException e) {
                        return -1;
                    }
                    if (killed) {
                        return -1;
                    }
                    if (in == null) {
                        in = new ByteArrayInputStream(out);
                    }
                    return in.read(b, off, len);
                }
            };
        }

        @Override
        public InputStream getErrorStream() {
            return InputStream.nullInputStream();
        }

        @Override
        public int waitFor() throws InterruptedException {
            exited.await();
            return exitValue();
        }

        @Override
        public boolean waitFor(long timeout, TimeUnit unit) throws InterruptedException {
            return exited.await(timeout, unit);
        }

        @Override
        public int exitValue() {
            if (exited.getCount() > 0) {
                throw new IllegalThreadStateException();
            }
            return killed ? 137 : 0;
        }

        @Override
        public boolean isAlive() {
            return exited.getCount() > 0;
        }

        @Override
        public void destroy() {
            killed = true;
            exited.countDown();
        }

        @Override
        public Process destroyForcibly() {
            destroy();
            return this;
        }

        @Override
        public Stream<ProcessHandle> descendants() {
            return Stream.empty();
        }
    }

    static final class FakeMuse implements MeshPictureEmber.Muse {
        final JsonArray rules;
        final List<List<String>> calls = new CopyOnWriteArrayList<>();
        final List<FakeProcess> started = new CopyOnWriteArrayList<>();
        final Map<String, FakeProcess> byOut = new ConcurrentHashMap<>();

        FakeMuse(String run) throws IOException {
            rules = json(fix().resolve("muse.json")).getAsJsonObject().getAsJsonArray(run);
        }

        @Override
        public Process start(List<String> args, Path cwd) throws IOException {
            calls.add(List.copyOf(args));
            String joined = String.join(" ", args);
            for (JsonElement r : rules) {
                JsonObject o = r.getAsJsonObject();
                if (joined.contains(o.get("match").getAsString())) {
                    long delay = o.has("delay_ms") ? o.get("delay_ms").getAsLong() : 0;
                    FakeProcess p = new FakeProcess(Files.readAllBytes(fix().resolve("files").resolve(
                            o.get("out").getAsString())), delay);
                    started.add(p);
                    byOut.put(o.get("out").getAsString(), p);
                    return p;
                }
            }
            throw new IOException("no rule");
        }
    }

    // ------------------------------------------------------------------ the comparisons

    /** The arguments with the temporary paths replaced by their flag's name, as the fixture recorded them. */
    private static List<String> normal(List<String> a) {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) {
            String prev = i > 0 ? a.get(i - 1) : "";
            out.add(Set.of("--workspace", "--output-schema", "--image").contains(prev) ? prev : a.get(i));
        }
        return out;
    }

    private static List<String> pythonCalls(String run) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(fix().resolve("python_" + run).resolve("muse_calls.jsonl"))) {
            if (!line.isBlank()) {
                out.add(JsonParser.parseString(line).toString());
            }
        }
        Collections.sort(out);
        return out;
    }

    private static List<String> javaCalls(FakeMuse m) {
        List<String> out = new ArrayList<>();
        for (List<String> c : m.calls) {
            JsonArray a = new JsonArray();
            normal(c).forEach(a::add);
            out.add(a.toString());
        }
        Collections.sort(out);
        return out;
    }

    private static final Set<String> TIMES = Set.of("start_s", "done_s", "list_s", "fetch_s", "pick_s", "classify_s",
            "web_search_s", "picture_s");

    /** Same keys and values, timings left out; {@code ref} paths compared from the run's folder down. */
    private static void same(JsonElement want, JsonElement got, String at) {
        if (want.isJsonObject()) {
            JsonObject w = want.getAsJsonObject();
            JsonObject g = got.getAsJsonObject();
            assertEquals(new TreeSet<>(w.keySet()), new TreeSet<>(g.keySet()), at);
            for (String k : w.keySet()) {
                if (TIMES.contains(k)) {
                    continue;
                }
                if (k.equals("ref") && w.get(k).isJsonPrimitive()) {
                    assertTrue(g.get(k).getAsString().endsWith("/" + w.get(k).getAsString()), at + ".ref " + g.get(k));
                    continue;
                }
                same(w.get(k), g.get(k), at + "." + k);
            }
        } else if (want.isJsonArray()) {
            assertEquals(want.getAsJsonArray().size(), got.getAsJsonArray().size(), at);
            for (int i = 0; i < want.getAsJsonArray().size(); i++) {
                same(want.getAsJsonArray().get(i), got.getAsJsonArray().get(i), at + "[" + i + "]");
            }
        } else if (want.isJsonPrimitive() && want.getAsJsonPrimitive().isNumber()) {
            assertEquals(want.getAsDouble(), got.getAsDouble(), 0.0, at);
        } else {
            assertEquals(want, got, at);
        }
    }

    private static int[] rgb(Path p) throws IOException {
        BufferedImage im = ImageIO.read(p.toFile());
        int[] px = new int[im.getWidth() * im.getHeight() + 2];
        int[] body = im.getRGB(0, 0, im.getWidth(), im.getHeight(), null, 0, im.getWidth());
        System.arraycopy(body, 0, px, 2, body.length);
        px[0] = im.getWidth();
        px[1] = im.getHeight();
        for (int i = 2; i < px.length; i++) {
            px[i] &= 0xffffff;
        }
        return px;
    }

    /** The largest per-channel difference between two 0xRRGGBB pixels. */
    private static int channelGap(int a, int b) {
        int m = 0;
        for (int sh = 16; sh >= 0; sh -= 8) {
            m = Math.max(m, Math.abs((a >>> sh & 0xff) - (b >>> sh & 0xff)));
        }
        return m;
    }

    /** The bounding box of the non-white pixels inside one cell's picture area (below the number band). */
    private static int[] inked(int[] px, int w, int cx, int cy) {
        int x0 = Integer.MAX_VALUE;
        int y0 = Integer.MAX_VALUE;
        int x1 = -1;
        int y1 = -1;
        int cell = MeshPictureImage.CELL;
        for (int y = cy + 20; y < cy + cell && 2 + y * w < px.length; y++) {
            for (int x = cx; x < cx + cell; x++) {
                if (channelGap(px[2 + y * w + x], 0xffffff) > 24) {
                    x0 = Math.min(x0, x);
                    y0 = Math.min(y0, y);
                    x1 = Math.max(x1, x);
                    y1 = Math.max(y1, y);
                }
            }
        }
        return new int[] {x0, y0, x1, y1};
    }

    /**
     * Every candidate picture on white within one level of the Python's (each rounds a partly transparent pixel's
     * blend its own way; measured 0 on this fixture); the contact sheet the same size, each cell's picture in the same
     * place (its inked box within 2 px; measured 0-1), and the same picture to the eye (a mean difference under 1 level
     * outside the number boxes, which are drawn from a built-in font; measured 0.07 and 0.09). The shrink is our own
     * area average where the Python's library resamples bicubically, so the sheet is NOT pixel for pixel, on purpose.
     */
    private static void samePictures(Path py, Path java, int n) throws IOException {
        for (int i = 1; i <= n; i++) {
            String f = String.format("cand_%02d.png", i);
            int[] a = rgb(py.resolve(f));
            int[] b = rgb(java.resolve(f));
            assertEquals(a.length, b.length, f + " size");
            assertEquals(a[0], b[0], f + " width");
            int worst = 0;
            for (int k = 2; k < a.length; k++) {
                worst = Math.max(worst, channelGap(a[k], b[k]));
            }
            assertTrue(worst <= 1, f + ": a pixel differs from the Python's by " + worst + " levels");
        }
        int[] a = rgb(py.resolve("contact.png"));
        int[] b = rgb(java.resolve("contact.png"));
        assertEquals(a[0], b[0], "contact sheet width");
        assertEquals(a[1], b[1], "contact sheet height");
        int w = a[0];
        long sum = 0;
        long count = 0;
        for (int k = 2; k < a.length; k++) {
            int x = (k - 2) % w;
            int y = (k - 2) / w;
            boolean label = x % MeshPictureImage.CELL <= 26 && y % MeshPictureImage.CELL <= 18;
            if (!label) {
                for (int sh = 16; sh >= 0; sh -= 8) {
                    sum += Math.abs((a[k] >>> sh & 0xff) - (b[k] >>> sh & 0xff));
                }
                count += 3;
            }
        }
        double mean = (double) sum / count;
        assertTrue(mean < 1.0, "contact sheet: mean difference from the Python's " + mean + " levels");
        for (int i = 0; i < n; i++) {
            int cx = (i % MeshPictureImage.COLS) * MeshPictureImage.CELL;
            int cy = (i / MeshPictureImage.COLS) * MeshPictureImage.CELL;
            int[] pa = inked(a, w, cx, cy);
            int[] pb = inked(b, w, cx, cy);
            for (int c = 0; c < 4; c++) {
                assertTrue(Math.abs(pa[c] - pb[c]) <= 2, "contact sheet cell " + (i + 1) + ": picture at "
                        + Arrays.toString(pb) + ", the Python's at " + Arrays.toString(pa));
            }
        }
    }

    @Test
    void aThumbnailFitsItsCellWithItsShapeKept() {
        int[] px = new int[900 * 1200];
        Arrays.fill(px, 0x808080);
        MeshPictureImage.Rgb t = MeshPictureImage.thumbnail(new MeshPictureImage.Rgb(900, 1200, px), 196, 196);
        assertEquals(147, t.width());
        assertEquals(196, t.height());
        for (int p : t.rgb()) {
            assertEquals(0x808080, p, "a flat picture stays flat");
        }
        // a two-tone picture keeps its halves: the left column black, the right white, a grey seam at most
        int[] two = new int[400 * 100];
        for (int k = 0; k < two.length; k++) {
            two[k] = k % 400 < 200 ? 0 : 0xffffff;
        }
        MeshPictureImage.Rgb s = MeshPictureImage.thumbnail(new MeshPictureImage.Rgb(400, 100, two), 196, 196);
        assertEquals(196, s.width());
        assertEquals(49, s.height());
        assertEquals(0, s.rgb()[0]);
        assertEquals(0xffffff, s.rgb()[195]);
        MeshPictureImage.Rgb small = new MeshPictureImage.Rgb(10, 10, new int[100]);
        assertTrue(small == MeshPictureImage.thumbnail(small, 196, 196), "a small picture is left as it is");
    }

    // ------------------------------------------------------------------ the tests

    @Test
    void bothLanesDecideWhatThePythonDecided(@TempDir Path tmp) throws Exception {
        FakeHttp http = new FakeHttp();
        FakeMuse muse = new FakeMuse("both");
        long t0 = System.nanoTime();
        JsonObject rec = MeshPictureRace.race("Reynard the Fox", tmp, false, http, muse);
        double secs = (System.nanoTime() - t0) / 1e9;
        Path py = fix().resolve("python_both");
        same(json(py.resolve("picture.json")), rec, "picture");
        assertEquals("wiki", rec.get("won").getAsString());
        Path base = tmp.resolve("r1/reynard_the_fox");
        for (String lane : List.of("wiki", "web")) {
            Path jl = base.resolve("refs_" + lane).resolve("reynard_the_fox");
            same(json(py.resolve(lane).resolve("pick.json")), json(jl.resolve("pick.json")), lane + ".pick");
            int kept = json(jl.resolve("pick.json")).getAsJsonObject().getAsJsonArray("kept").size();
            samePictures(py.resolve(lane), jl, kept);
        }
        // the wiki lane's picked picture is the candidate it named; the web lane's pick was one it called unsuitable
        assertEquals(Files.mismatch(base.resolve("refs_wiki/reynard_the_fox/ref.png"),
                base.resolve("refs_wiki/reynard_the_fox/cand_02.png")), -1L);
        assertFalse(Files.exists(base.resolve("refs_web/reynard_the_fox/ref.png")));
        assertEquals(new TreeSet<>(Files.readAllLines(py.resolve("http_asked.txt"))), new TreeSet<>(http.asked),
                "the URLs fetched");
        assertEquals(pythonCalls("both"), javaCalls(muse), "every muse call's arguments (prompts, schemas, flags)");
        assertTrue(secs < 10, "the whole recorded race in " + secs + " s");
    }

    @Test
    void theFirstCleanPictureWinsAndTheOtherLaneIsEnded(@TempDir Path tmp) throws Exception {
        FakeHttp http = new FakeHttp();
        FakeMuse muse = new FakeMuse("first");
        long t0 = System.nanoTime();
        JsonObject rec = MeshPictureRace.namedPicture("Reynard the Fox", tmp, http, muse);
        double secs = (System.nanoTime() - t0) / 1e9;
        Path py = fix().resolve("python_first");
        same(json(py.resolve("picture.json")), rec, "picture");
        same(json(py.resolve("picture.json")), json(tmp.resolve("picture.json")), "picture.json");
        assertEquals("web", rec.get("won").getAsString());
        assertNull(MeshPictureRace.failure(rec, "Reynard the Fox"));
        Path web = tmp.resolve("picture/r1/reynard_the_fox/refs_web/reynard_the_fox");
        same(json(py.resolve("web/pick.json")), json(web.resolve("pick.json")), "web.pick");
        samePictures(fix().resolve("python_both/web"), web, 5);   // the same pictures as the both-lanes run
        // the wiki lane's pick (held 6 s) is never waited for: ended if it had started
        assertTrue(secs < 5, "the race ended at the first clean picture, in " + secs + " s");
        FakeProcess wikiPick = muse.byOut.get("muse_pick_wiki.jsonl");
        assertTrue(wikiPick == null || wikiPick.killed, "the losing lane's Ember call was ended");
        // whether the losing lane reached its pick before it was ended is timing (the Python's own runs differ: 3 or
        // 4 calls), so its pick call is left out on both sides
        List<String> pyCalls = pythonCalls("first");
        List<String> java = javaCalls(muse);
        pyCalls.removeIf(c -> c.contains("File:Reynard render.png"));
        java.removeIf(c -> c.contains("File:Reynard render.png"));
        assertEquals(pyCalls, java, "every muse call's arguments");
    }

    @Test
    void noCleanPictureIsTheJobsMessage() {
        JsonObject rec = JsonParser.parseString("{\"name\":\"Reynard\",\"lanes\":{\"web\":{\"why\":\"1 is fan art\"},"
                + "\"wiki\":{\"why\":\"no addresses\"}},\"won\":null}").getAsJsonObject();
        assertEquals("picture: no clean picture of 'Reynard' (lanes: {\"web\": \"1 is fan art\", \"wiki\": "
                + "\"no addresses\"})", MeshPictureRace.failure(rec, "Reynard"));
        assertEquals("\"it's\"", MeshPictureRace.pyRepr("it's"));
    }

    @Test
    void urlsAreQuotedAndReadAsPythonDoes() {
        // urllib.parse.quote / unquote / urlparse, values from Python 3.12
        assertEquals("https://x.org/Ratty_Caf%C3%A9.png",
                MeshPictureFetch.quote("https://x.org/Ratty_Café.png", ":/?&=%#+,;@!$'()*~"));
        assertEquals("File%3AA%20%28b%29.png%7CFile%3AC.png", MeshPictureFetch.quote("File:A (b).png|File:C.png", "/"));
        assertEquals("Café 100%", MeshPictureFetch.unquote("Caf%C3%A9 100%"));
        assertEquals("/w/index.php", MeshPictureFetch.Url.parse("https://A.org/w/index.php?title=x#y").path());
        assertEquals("A.org", MeshPictureFetch.Url.parse("https://A.org/w/index.php?title=x#y").netloc());
        assertEquals("/a/b", MeshPictureFetch.Url.parse("HTTPS://h/a/b;p?q").path());
        assertEquals("\"make me Ren\\u00e9e \\\"R\\\"\\n\"", MeshPictureEmber.pyJson("make me Renée \"R\"\n"));
        assertEquals("reynard_the_fox", MeshPictureRace.slug("  Reynard the Fox! "));
    }

    @Test
    void harvestKeepsWhatThePythonKept() {
        List<String> pages = new ArrayList<>();
        assertNull(MeshPictureEmber.addressOf("https://Fables.Fandom.com/wiki/Reynard/Gallery", pages));
        assertEquals(List.of("https://fables.fandom.com/wiki/Reynard/Gallery"), pages);
        assertEquals("https://w.org/w/index.php?title=Special:FilePath/A_b%C3%A9.png",
                MeshPictureEmber.addressOf("https://w.org/w/index.php?title=File:A%20b%C3%A9.png&oldid=1", pages));
        assertEquals("https://img.net/a.webp", MeshPictureEmber.addressOf("https://IMG.net/a.webp?x=1", pages));
        assertNull(MeshPictureEmber.addressOf("http://img.net/a.png", pages));
        assertNull(MeshPictureEmber.addressOf("https://www.deviantart.com/a.png", pages));
        assertNull(MeshPictureEmber.addressOf("https://en.wikipedia.org/wiki/Reynard", pages));
        assertEquals(1, pages.size());
    }

    @Test
    void aWebPictureMustBeACutout() throws IOException {
        byte[] photo = Files.readAllBytes(fix().resolve("files/img_photo.png"));
        byte[] pal = Files.readAllBytes(fix().resolve("files/img_pose.png"));
        byte[] la = Files.readAllBytes(fix().resolve("files/img_plate.png"));
        byte[] grey = Files.readAllBytes(fix().resolve("files/img_woodcut.png"));
        assertFalse(MeshPictureImage.decode(photo).cutoutMode(), "RGB");
        assertTrue(MeshPictureImage.decode(pal).cutoutMode(), "P");
        assertTrue(MeshPictureImage.decode(la).cutoutMode(), "LA");
        assertFalse(MeshPictureImage.decode(grey).cutoutMode(), "L");
        assertTrue(MeshPictureImage.WEBP, "the core's WebP reader is reachable");
        assertTrue(MeshPictureImage.decode(Files.readAllBytes(fix().resolve("files/img_cut.webp"))).cutoutMode(), "WebP with alpha");
    }
}
