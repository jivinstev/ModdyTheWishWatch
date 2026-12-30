package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

/**
 * <b>The detailed-creature generation job, in this process</b> (in Java: a server needs no Python). The port of
 * the prototype's {@code hqmesh.py}'s {@code job()}: the locked chain for ONE new creature, each step the Java port
 * of the prototype's own ({@link MeshClean}, {@link MeshFit}, {@link MeshParts}, {@link MeshGameSteps},
 * {@link MeshRig}), with the same outputs:
 *
 * <pre>
 * OUT/&lt;id&gt;/
 *   &lt;id&gt;_sculpt.json   the rigged, sent box sculpt (sent4.json)
 *   times.json         seconds per step ("steps"), the job's own notes ("detail"), ok / error, total_s and the
 *                      5-hour window before and after (dev runs only: null on a server)
 *   work/HQ-&lt;id&gt;/      every intermediate (mesh.glb, reference.png, mesh_main.glb, clean.json, main.sculpt.json,
 *                      main.json, describe.json, seg.*, seg2.*, final4/rest4/sculpt4/rig_sent4/sent4.json)
 * </pre>
 *
 * and one line per step, as it starts, appended to the progress file: {@code {"step","words","fraction","at"}} (the
 * player's bar, {@link #PROGRESS_WORDS}). What the server reads afterwards ({@link MeshTriangles}, {@link MeshCreature},
 * {@link MeshPacks}, {@code rig/RigEval}) is unchanged.
 *
 * <p>The chain: {@code picture} (a named character only: the picture race; no clean picture = made from the wish's
 * words), {@code mesh_session} (ONE {@code muse exec} on the server's Muse Code subscription, Ember + Nano, mesh24's
 * prompts, in a workspace outside any repository), {@code one_character}, {@code fit}, {@code parts} (one Ember
 * describe call), {@code game_steps}, {@code rig}. Every Muse call runs with no API key in its environment. Quota checks
 * are for dev runs only ({@code quotaStop} set): before each Muse step the 5-hour window is read and the job stops at
 * that %; a server never sets it, so production makes no extra Muse calls.
 *
 * <p>A failure never throws: {@code times.json} says {@code "ok": false} and an {@code "error"} as the prototype wrote it
 * ({@code "mesh: no GLB: ..."}, or {@code "Type: message (at File.java:line, method)"}), and the server makes the fast
 * creature. The job can be ended at any time ({@link Cancel}): its Muse processes are killed and it stops at the next
 * step.
 */
public final class MeshPipeline {

    /** The Ember model of the mesh session and the describe call ({@code EMBER_MODEL}). */
    public static final String EMBER = "muse-ember-1.0";

    private MeshPipeline() {
    }

    // ============================================================================================ options and seams

    /**
     * How a job runs. {@code sessions}: where the Muse Code workspaces go (each {@code sessions/<id>}, outside any
     * repository); {@code quotaStop}: DEV ONLY, stop at this % of the 5-hour window (null on a server: no quota calls);
     * {@code meshTimeoutMs}: the longest the mesh session may take; {@code keep}: reuse a finished step's files
     * ({@code mesh.glb}, {@code describe.json}) when they are there.
     */
    public record Options(String ember, Path sessions, Integer quotaStop, long meshTimeoutMs, boolean keep) {
    }

    /** One {@code muse exec}: run {@code argv} in {@code dir}, stdout to {@code out}, stderr to {@code err}. */
    public interface Session {
        /** @return false if it did not finish in {@code timeoutMs} (it is then ended) */
        boolean run(List<String> argv, Path dir, Map<String, String> env, Path out, Path err, long timeoutMs,
                    Cancel cancel) throws IOException, InterruptedException;
    }

    /** The named-character picture race: the record ({@code ref}: the picture's path, absent when there is none). */
    public interface Picture {
        JsonObject find(String name, Path job, Cancel cancel) throws IOException, InterruptedException;

        /** The job's message when the record has no clean picture, or null when it has one. */
        String failure(JsonObject rec, String name);
    }

    /** The 5-hour window's % used (null: unknown). Asked only in dev runs. */
    public interface Quota {
        Integer windowPct();
    }

    /** What the job calls out to: everything else is this process's own code. */
    public record Tools(Session session, MeshDescribe describer, Picture picture, Quota quota) {
    }

    /** The server's tools: {@code muse} on this machine, Ember for the describe call, the picture race, the quota. */
    public static Tools real(String muse, String ember, Path sessions, Cancel cancel) {
        return new Tools(processSession(), new MeshDescribe(muse, ember, cancel::track), MeshPictures.race(muse, cancel),
                new MeshQuota(muse, sessions));
    }

    /** Runs a {@code muse exec} as a process, with the job's environment (never an API key). */
    public static Session processSession() {
        return (argv, dir, env, out, err, timeoutMs, cancel) -> {
            ProcessBuilder pb = new ProcessBuilder(argv).directory(dir.toFile());
            pb.environment().putAll(env);
            noKeys(pb.environment());
            pb.redirectOutput(out.toFile()).redirectError(err.toFile());
            Process p = pb.start();
            cancel.track(p);
            try {
                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    Cancel.kill(p);
                    return false;
                }
                return true;
            } finally {
                if (p.isAlive()) {
                    Cancel.kill(p);
                }
            }
        };
    }

    /** The Muse Code subscription only: {@code muse exec} must not find a key (the prototype popped them too). */
    static void noKeys(Map<String, String> env) {
        env.remove("MUSE_API_KEY");
        env.remove("META_API_KEY");
    }

    /**
     * Ends a job: the Muse processes it started are killed, the thread running it is interrupted, and it stops at its
     * next step. Shared by the job and whoever runs it.
     */
    public static final class Cancel {
        private volatile boolean cancelled;
        private volatile Thread worker;
        private final List<Process> procs = new CopyOnWriteArrayList<>();

        /** Count {@code p} as the job's (it is killed if the job is ended). */
        public void track(Process p) {
            procs.add(p);
            if (cancelled) {
                kill(p);
            }
        }

        void runsOn(Thread t) {
            worker = t;
        }

        public boolean cancelled() {
            return cancelled;
        }

        public void cancel() {
            cancelled = true;
            for (Process p : procs) {
                kill(p);
            }
            Thread t = worker;
            if (t != null) {
                t.interrupt();
            }
        }

        void check() {
            if (cancelled) {
                throw new Fail("stopped: the wish ended");
            }
        }

        static void kill(Process p) {
            p.descendants().forEach(ProcessHandle::destroyForcibly);
            p.destroyForcibly();
        }
    }

    /** A step's failure, said as the prototype's {@code Fail} said it. */
    static final class Fail extends RuntimeException {
        Fail(String m) {
            super(m);
        }
    }

    // ============================================================================================ words

    /** The resource id from the words or the name, as {@code make_id} makes it ({@code [a-z0-9_]}, at most 32). */
    public static String makeId(String words, String named) {
        String s = (named != null && !named.isEmpty() ? named : words).toLowerCase(Locale.ROOT);
        s = s.replaceFirst("^(please\\s+)?(make|give|build|create)\\s+(me\\s+)?", "");
        s = s.replaceAll("\\b(a|an|the|of|with)\\b", " ");
        s = s.replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        s = s.isEmpty() ? "creature" : s;
        s = s.substring(0, Math.min(32, s.length()));
        return s.replaceAll("^_+|_+$", "");
    }

    /** The player's bar: each step's words ({x} is the creature) and where on the bar it starts. */
    static final Map<String, Object[]> PROGRESS_WORDS = new LinkedHashMap<>();

    static {
        PROGRESS_WORDS.put("picture", new Object[] {"Imagining your {x}...", 0.00});
        PROGRESS_WORDS.put("mesh_session", new Object[] {"Sculpting your {x} in 3D...", 0.12});
        PROGRESS_WORDS.put("one_character", new Object[] {"Shaping your {x}'s body...", 0.60});
        PROGRESS_WORDS.put("fit", new Object[] {"Shaping your {x}'s body...", 0.61});
        PROGRESS_WORDS.put("parts", new Object[] {"Finding your {x}'s head, arms and legs...", 0.64});
        PROGRESS_WORDS.put("game_steps", new Object[] {"Teaching your {x} to walk...", 0.77});
        PROGRESS_WORDS.put("rig", new Object[] {"Teaching your {x} to walk...", 0.79});
    }

    /** mesh24's prompt for a named character, drawn from its reference picture {@code ref.png}. */
    static final String POSE = "standing in a neutral pose with every leg, arm, wing, fin and tail clearly apart from the "
            + "body and from each other, nothing touching, mouth closed, the whole body centred and fully visible, "
            + "three-quarter view showing the front, one side and the top, plain white background, soft even lighting";
    static final String NAMED = "Use the image generation tool ONCE, giving it the attached image ref.png (in this "
            + "folder) as the reference: it shows one character. Make one reference image for building a 3D model of "
            + "THIS SAME character in a smooth, detailed 3D-render style (not blocky, not pixel art), keeping everything "
            + "that makes it recognisable: its body shape and proportions, its colours, and every signature part in the "
            + "same place. Leave out anything the character is only holding in this picture and draw its hands empty, "
            + "but keep a signature item it always carries. The character is " + POSE + ".\n\nThen from that reference "
            + "image generate the 3D model ONCE, at the Nano quality level. Keep the default GLB format.\n\nDo not create "
            + "any other image or asset, do not import the model anywhere, and do not write code. When done, reply with: "
            + "the reference image path, the model's path and the 3D job ID.";
    /** mesh24's prompt for a creature from the wish's words ({@code %s}). */
    static final String WORDS = "Create a textured 3D model of a creature for my game: %s. Smooth, detailed 3D-render "
            + "style (not blocky). Neutral pose with every leg, arm, wing, fin and tail clearly apart from the body and "
            + "from each other, nothing touching, mouth closed. One single object.\n\nMake one reference image first: the "
            + "whole creature centred and fully visible, three-quarter view showing the front, one side and the top, "
            + "plain white background, soft even lighting.\n\nThen from that reference image generate the 3D model ONCE, "
            + "at the Nano quality level. Keep the default GLB format.\n\nDo not create any other image or asset, do not "
            + "import the model anywhere, and do not write code. When done, reply with: the reference image path, the "
            + "model's path and the 3D job ID.";

    // ============================================================================================ the job

    /** A running job's own state: its times record, its progress file and its log. */
    private static final class Run {
        final JsonObject times = new JsonObject();
        final JsonObject steps = new JsonObject();
        final JsonObject detail = new JsonObject();
        final Path progress;
        final String who;
        final java.util.function.Consumer<String> log;

        Run(Path progress, String who, java.util.function.Consumer<String> log) {
            this.progress = progress;
            this.who = who;
            this.log = log;
        }

        void say(String name) {
            if (progress == null) {
                return;
            }
            Object[] w = PROGRESS_WORDS.getOrDefault(name, new Object[] {"Working on your {x}...", null});
            JsonObject o = new JsonObject();
            o.addProperty("step", name);
            o.addProperty("words", ((String) w[0]).replace("{x}", who));
            o.add("fraction", w[1] == null ? JsonNull.INSTANCE : new JsonPrimitive((Double) w[1]));
            o.addProperty("at", PyJson.round(System.currentTimeMillis() / 1000.0, 2));
            try {
                Files.writeString(progress, PyJson.dumps(o, -1) + "\n", StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                log.accept("progress: " + e);
            }
        }

        /** Runs one step: says it on the bar, times it into {@code steps}. */
        <T> T step(String name, Cancel cancel, StepBody<T> body) throws Exception {
            cancel.check();
            say(name);
            log.accept("step " + name);
            long t0 = System.nanoTime();
            try {
                return body.run();
            } finally {
                steps.addProperty(name, PyJson.round((System.nanoTime() - t0) / 1e9, 1));
            }
        }
    }

    @FunctionalInterface
    private interface StepBody<T> {
        T run() throws Exception;
    }

    /**
     * {@code hqmesh.job}: make one creature into {@code outdir/<id>/} and write its {@code times.json}. Returns the times
     * record ({@code ok}, {@code error}, ...). Never throws for a failed step; an interrupted job (ended by
     * {@link Cancel}) records {@code "stopped: the wish ended"}.
     *
     * @param words    the wish's words (what the creature is)
     * @param named    a named character, or null: its reference picture is found first
     * @param id       the resource id ({@code [a-z0-9_]}), or null for {@link #makeId}
     * @param progress the progress file (one line per step), or null
     * @param log      the job's log lines (the server keeps them for a failed job)
     */
    public static JsonObject job(String words, String named, Path outdir, String id, Path progress, Tools tools,
                                 Options opt, Cancel cancel, java.util.function.Consumer<String> log) throws IOException {
        String rid = id == null || id.isBlank() ? makeId(words, named) : id;
        if (!rid.matches("[a-z0-9_]+")) {
            throw new IllegalArgumentException("bad id '" + rid + "': [a-z0-9_] only");
        }
        boolean isNamed = named != null && !named.isBlank();
        String label = "HQ-" + rid;
        Path out = outdir.resolve(rid).toAbsolutePath();
        Path d = out.resolve("work").resolve(label);
        Files.createDirectories(d);
        Run run = new Run(progress, MeshJob.who(words, named), log);
        JsonObject times = run.times;
        times.addProperty("id", rid);
        times.addProperty("label", label);
        times.addProperty("wish", words);
        times.add("named", isNamed ? new JsonPrimitive(named) : JsonNull.INSTANCE);
        times.add("steps", run.steps);
        times.add("detail", run.detail);
        times.addProperty("ok", false);
        times.addProperty("ember_model", opt.ember());
        times.addProperty("core", "");
        cancel.runsOn(Thread.currentThread());
        long t0 = System.nanoTime();
        try {
            times.add("window_pct_before", pct(quota(tools, opt)));
            Path ref = null;
            if (isNamed) {
                guard(tools, opt, times);
                try {
                    JsonObject rec = run.step("picture", cancel, () -> tools.picture().find(named, out, cancel));
                    String why = tools.picture().failure(rec, named);
                    if (why != null) {
                        throw new Fail(why);
                    }
                    ref = Path.of(rec.get("ref").getAsString());
                    run.detail.add("picture_lane", rec.has("won") ? rec.get("won") : JsonNull.INSTANCE);
                    run.detail.add("picture_ready_s", rec.has("picture_s") ? rec.get("picture_s") : JsonNull.INSTANCE);
                } catch (Fail e) {
                    if (cancel.cancelled()) {
                        throw e;
                    }
                    // no clean picture (the lookup also calls a plain "wolf" a character, and the web lanes can come
                    // back empty): make it from the wish's words, as for an unnamed creature, rather than fail the wish
                    run.detail.addProperty("picture_fallback", head(e.getMessage(), 300));
                    ref = null;
                }
            }
            if (!(opt.keep() && Files.exists(d.resolve("mesh.glb")))) {
                guard(tools, opt, times);
                Path pic = ref;
                Path[] made = run.step("mesh_session", cancel, () -> meshSession(words, pic,
                        opt.sessions().resolve(rid), run.detail, tools.session(), opt, cancel));
                Files.copy(made[0], d.resolve("mesh.glb"), StandardCopyOption.REPLACE_EXISTING);
                if (made[1] != null) {
                    Files.copy(made[1], d.resolve("reference.png"), StandardCopyOption.REPLACE_EXISTING);
                }
                if (ref != null) {
                    Files.copy(ref, d.resolve("picture.png"), StandardCopyOption.REPLACE_EXISTING);
                }
            }
            MeshClean.Result cl = run.step("one_character", cancel, () -> {
                MeshClean.Result r = MeshClean.clean(d.resolve("mesh.glb"), d.resolve("mesh_main.glb"));
                Files.writeString(d.resolve("clean.json"), r.json(), StandardCharsets.UTF_8);
                return r;
            });
            JsonArray pieces = new JsonArray();
            pieces.add(cl.pieces());
            pieces.add(cl.kept());
            pieces.add(cl.droppedShare());
            run.detail.add("pieces", pieces);
            run.step("fit", cancel, () -> {
                MeshFit.fit(d.resolve("mesh_main.glb")).write(d.resolve("main"));
                return null;
            });
            if (!(opt.keep() && Files.exists(d.resolve("describe.json")))) {
                guard(tools, opt, times);
            }
            String who = isNamed ? named : words;
            JsonObject info = run.step("parts", cancel, () -> MeshParts.run(d, who, tools.describer()).info());
            run.detail.add("parts_describe_s", orNull(info, "t_describe_s"));
            run.detail.add("parts_geometry_s", orNull(info, "t_geometry_s"));
            run.detail.add("plan", orNull(info, "plan"));
            run.detail.add("parts", orNull(info, "parts"));
            run.detail.add("describe", orNull(info, "describe"));
            MeshGameSteps.Result g = run.step("game_steps", cancel, () -> {
                JsonObject seg = read(d.resolve("seg.sculpt.json"));
                write(d.resolve("seg2.json"), PyJson.dumps(read(d.resolve("main.json")), 1));
                MeshGameSteps.Result r = MeshGameSteps.run(seg);
                write(d.resolve("seg2.sculpt.json"), PyJson.dumps(r.seg2(), 1));
                write(d.resolve("final4.json"), PyJson.dumps(r.final4(), 1));
                write(d.resolve("rest4.json"), PyJson.dumps(r.final4(), 1));
                write(d.resolve("sculpt4.json"), PyJson.dumps(r.sculpt4(), -1));
                return r;
            });
            MeshRig.Result rr = run.step("rig", cancel, () -> {
                MeshRig.Result r = MeshRig.rigAndSend(g.sculpt4(), g.seg2());
                write(d.resolve("rig_sent4.json"), PyJson.dumps(r.rigSent(), 1));
                write(d.resolve("sent4.json"), PyJson.dumps(r.sent(), 1));
                return r;
            });
            JsonObject rigLog = new JsonObject();
            rigLog.addProperty("sticks_turned", rr.sticksTurned());
            rigLog.addProperty("reassigned", rr.reassigned());
            run.detail.add("rig_log", rigLog);
            JsonArray dropped = new JsonArray();
            rr.dropped().forEach(dropped::add);
            run.detail.add("dropped_sticks", dropped);
            run.detail.addProperty("boxes", rr.sent().getAsJsonArray("parts").size());
            Files.copy(d.resolve("sent4.json"), out.resolve(rid + "_sculpt.json"), StandardCopyOption.REPLACE_EXISTING);
            cancel.check();
            times.addProperty("ok", true);
        } catch (Fail e) {
            times.addProperty("error", e.getMessage());
        } catch (InterruptedException | java.nio.channels.ClosedByInterruptException e) {
            times.addProperty("error", "stopped: the wish ended");
        } catch (Exception | LinkageError | StackOverflowError e) {
            times.addProperty("error", where(e));
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String tb = sw.toString();
            times.addProperty("traceback", tb.substring(Math.max(0, tb.length() - 2000)));
        } finally {
            Thread.interrupted();                        // a cancel's interrupt must not break the writes below
            cancel.runsOn(null);
        }
        times.addProperty("total_s", PyJson.round((System.nanoTime() - t0) / 1e9, 1));
        times.add("window_pct_after", pct(quota(tools, opt)));
        Files.writeString(out.resolve("times.json"), PyJson.dumps(times, 1), StandardCharsets.UTF_8);
        log.accept(summary(times));
        if (times.has("traceback")) {
            log.accept(times.get("traceback").getAsString());
        }
        return times;
    }

    /** The prototype's last line: the record's headline fields as one JSON line. */
    static String summary(JsonObject t) {
        JsonObject s = new JsonObject();
        for (String k : List.of("id", "ok", "error", "total_s", "steps", "window_pct_before", "window_pct_after")) {
            s.add(k, t.has(k) ? t.get(k) : JsonNull.INSTANCE);
        }
        return PyJson.dumps(s, -1);
    }

    /** A failure no step named, said as the prototype said it: {@code "Type: message (at File:line, method)"}. */
    static String where(Throwable e) {
        String m = e.getMessage() == null ? "" : e.getMessage();
        StackTraceElement[] st = e.getStackTrace();
        String at = "";
        if (st.length > 0) {
            at = " (at " + st[0].getFileName() + ":" + st[0].getLineNumber() + ", " + st[0].getMethodName() + ")";
        }
        return e.getClass().getSimpleName() + ": " + m + at;
    }

    private static JsonElement pct(Integer q) {
        return q == null ? JsonNull.INSTANCE : new JsonPrimitive(q);
    }

    private static JsonElement orNull(JsonObject o, String k) {
        return o.has(k) ? o.get(k) : JsonNull.INSTANCE;
    }

    /** Dev runs only ({@code quotaStop} set); null otherwise, with no Muse call. */
    static Integer quota(Tools tools, Options opt) {
        if (opt.quotaStop() == null) {
            return null;
        }
        try {
            return tools.quota().windowPct();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Before a Muse step: the window as read (null on a server), and in a dev run a stop at its limit. */
    static void guard(Tools tools, Options opt, JsonObject times) {
        Integer q = quota(tools, opt);
        if (!times.has("window_pct_checks")) {
            times.add("window_pct_checks", new JsonArray());
        }
        times.getAsJsonArray("window_pct_checks").add(pct(q));
        if (q != null && q >= opt.quotaStop()) {
            throw new Fail("5-hour window " + q + "% >= " + opt.quotaStop() + "%: not started");
        }
    }

    // ============================================================================================ the mesh session

    /**
     * True if no folder at or above {@code p} holds a {@code CLAUDE.md} or a {@code .git}: a Muse workspace there would
     * load it as rules.
     */
    static boolean outsideRepo(Path p) {
        Path d = p.toAbsolutePath().normalize();
        try {
            d = d.toRealPath();
        } catch (IOException e) {
            // not made yet: judge the path as written (its parents are what matter)
        }
        for (Path q = d; q != null; q = q.getParent()) {
            if (Files.exists(q.resolve("CLAUDE.md")) || Files.exists(q.resolve(".git"))) {
                return false;
            }
        }
        return true;
    }

    /** The {@code muse exec} of the mesh session (mesh24's settings), run in its workspace. */
    static List<String> meshCommand(String muse, String ember, Path w) {
        return List.of(muse, "exec", "--json", "--trust-workspace", "--workspace", w.toString(), "--model", ember,
                "--reasoning-effort", "low", "--disable-reminders", "--prompt-file", "prompt.txt");
    }

    /**
     * ONE Muse Code session, Ember + Nano (mesh24's prompts): a reference redraw and a GLB, in workspace {@code w}.
     * Returns the GLB and the reference image (null when it made none).
     */
    static Path[] meshSession(String words, Path ref, Path w, JsonObject detail, Session session, Options opt,
                              Cancel cancel) throws IOException, InterruptedException {
        if (!outsideRepo(w)) {
            throw new Fail("mesh: workspace " + w + " is inside the repository (it would load CLAUDE.md as rules)");
        }
        MeshJob.deleteTree(w);
        Files.createDirectories(w);
        if (ref != null) {
            Files.copy(ref, w.resolve("ref.png"), StandardCopyOption.REPLACE_EXISTING);
        }
        Files.writeString(w.resolve("prompt.txt"), ref != null ? NAMED : String.format(WORDS, words),
                StandardCharsets.UTF_8);
        long t0 = System.currentTimeMillis() / 1000;
        Files.writeString(w.resolve("t_start"), Long.toString(t0));
        Map<String, String> env = new LinkedHashMap<>();
        env.put("MUSE_EXPERIMENTAL_META_3D_GENERATION_PLUGIN", "1");
        boolean done = session.run(meshCommand(MeshJob.muse(), opt.ember(), w), w, env, w.resolve("events.jsonl"),
                w.resolve("stderr.txt"), opt.meshTimeoutMs(), cancel);
        cancel.check();
        if (!done) {
            throw new Fail("mesh: the Muse Code session timed out");
        }
        Files.writeString(w.resolve("t_end"), Long.toString(System.currentTimeMillis() / 1000));
        List<String> events = Files.exists(w.resolve("events.jsonl"))
                ? Files.readAllLines(w.resolve("events.jsonl"), StandardCharsets.UTF_8) : List.of();
        sessionDetail(events, t0, detail);
        Path glb = first(w.resolve("generated_models"), "mesh.glb", true);
        if (glb == null) {
            String err = Files.exists(w.resolve("stderr.txt")) ? Files.readString(w.resolve("stderr.txt")) : "";
            throw new Fail("mesh: no GLB: " + err.substring(Math.max(0, err.length() - 300)));
        }
        return new Path[] {glb, first(w.resolve("generated_images"), ".png", false)};
    }

    /**
     * {@code generated_models/*}{@code /mesh.glb} (the first, in no particular order, as glob returns it) or the first
     * {@code generated_images/*.png} by name.
     */
    private static Path first(Path dir, String name, boolean inSub) throws IOException {
        if (!Files.isDirectory(dir)) {
            return null;
        }
        try (Stream<Path> s = Files.list(dir)) {
            List<Path> l = s.sorted().toList();
            for (Path p : l) {
                if (inSub && Files.isRegularFile(p.resolve(name))) {
                    return p.resolve(name);
                }
                if (!inSub && Files.isRegularFile(p) && p.getFileName().toString().endsWith(name)) {
                    return p;
                }
            }
        }
        return null;
    }

    /**
     * The session's timing notes, as {@code summarise.py} and the job read them from {@code events.jsonl}: for the image
     * and the 3D tool calls, their seconds and when they ended (s after the session started), and the 5-hour window as
     * the session's own usage records saw it.
     */
    static void sessionDetail(List<String> events, long t0, JsonObject detail) {
        Map<String, double[]> span = new LinkedHashMap<>();
        Map<String, String> tool = new LinkedHashMap<>();
        for (String line : events) {
            JsonObject e;
            try {
                JsonElement el = JsonParser.parseString(line);
                if (!el.isJsonObject()) {
                    continue;
                }
                e = el.getAsJsonObject();
            } catch (RuntimeException ex) {
                continue;
            }
            String pt = str(e, "payload_type");
            JsonObject p = obj(e, "payload");
            if ("run.usage".equals(pt)) {
                JsonObject a = obj(p, "allowance");
                JsonObject win = obj(a, "window");
                detail.add("mesh_session_window_pct", win.has("used_percent") ? win.get("used_percent")
                        : JsonNull.INSTANCE);
            }
            double at = e.has("recorded_at") && e.get("recorded_at").isJsonPrimitive()
                    ? e.get("recorded_at").getAsDouble() / 1e6 : 0;
            String cid = str(p, "call_id");
            if (cid == null) {
                cid = str(obj(p, "tool_call"), "call_id");
            }
            String name = str(obj(p, "correlation_facts"), "tool_name");
            if (name == null) {
                name = str(p, "tool_name");
            }
            if (name == null) {
                name = str(p, "name");
            }
            if (cid != null) {
                double[] s = span.computeIfAbsent(cid, k -> new double[] {at, at});
                s[0] = Math.min(s[0], at);
                s[1] = Math.max(s[1], at);
                if (name != null) {
                    tool.put(cid, name);
                }
            }
        }
        List<Map.Entry<String, double[]>> calls = new ArrayList<>(span.entrySet());
        calls.sort((a, b) -> Double.compare(a.getValue()[0], b.getValue()[0]));
        for (Map.Entry<String, double[]> c : calls) {
            String t = tool.get(c.getKey());
            if ("image_generation".equals(t) || "asset_generation".equals(t)) {
                double secs = PyJson.round(c.getValue()[1] - c.getValue()[0], 1);
                double atS = PyJson.round(c.getValue()[0] - t0, 1);
                detail.addProperty(t + "_s", secs);
                detail.addProperty(t + "_done_at", PyJson.round(atS + secs, 1));
            }
        }
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e != null && e.isJsonPrimitive() && !e.getAsString().isEmpty() ? e.getAsString() : null;
    }

    private static JsonObject obj(JsonObject o, String k) {
        JsonElement e = o == null ? null : o.get(k);
        return e != null && e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
    }

    static String head(String s, int n) {
        return s == null ? "" : s.substring(0, Math.min(n, s.length()));
    }

    private static JsonObject read(Path p) throws IOException {
        return JsonParser.parseString(Files.readString(p, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private static void write(Path p, String s) throws IOException {
        Files.writeString(p, s, StandardCharsets.UTF_8);
    }

    // ============================================================================================ dev CLI

    /**
     * DEV: one job from the command line, as {@code hqmesh.py} ran:
     * {@code MeshPipeline --wish WORDS [--named NAME] [--id ID] [--keep] [--progress FILE] [--quota-stop N] OUTDIR}.
     * Prints the record's headline and exits 0 when the creature was made, 1 otherwise.
     */
    public static void main(String[] args) throws IOException {
        String wish = null;
        String named = null;
        String id = null;
        Path progress = null;
        Integer stop = null;
        boolean keep = false;
        Path outdir = null;
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--wish" -> wish = args[++i];
                case "--named" -> named = args[++i];
                case "--id" -> id = args[++i];
                case "--progress" -> progress = Path.of(args[++i]);
                case "--quota-stop" -> stop = Integer.parseInt(args[++i]);
                case "--keep" -> keep = true;
                default -> outdir = Path.of(args[i]);
            }
        }
        if (wish == null || outdir == null) {
            System.err.println("usage: MeshPipeline --wish WORDS [--named NAME] [--id ID] [--keep] [--progress FILE] "
                    + "[--quota-stop N] OUTDIR");
            System.exit(2);
        }
        Path sessions = MeshJob.sessionsDefault();
        Cancel cancel = new Cancel();
        Options opt = new Options(MeshJob.ember(), sessions, stop, MeshJob.meshTimeoutMs(), keep);
        JsonObject t = job(wish, named, outdir, id, progress, real(MeshJob.muse(), opt.ember(), sessions, cancel), opt,
                cancel, System.err::println);
        System.out.println(summary(t));
        System.exit(t.get("ok").getAsBoolean() ? 0 : 1);
    }
}
