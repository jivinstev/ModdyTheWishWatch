package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.species.DetailedCreatures;
import net.minecraft.server.MinecraftServer;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Moddy's own maker of detailed creatures</b> (the {@link DetailedCreatures} hook; docs/MESH_CREATURES.md). It is
 * what {@link DetailedCreatures#provider()} gives when no plug-in registered a maker and detailed creatures are on here
 * ({@link MeshJob#enabled()}: the Magician on with a Muse Code subscription, or a server's explicit switch).
 *
 * <ol>
 *   <li>Takes its place in this server's line ({@link MeshQueue}): at most {@link MeshJob#maxJobs()} jobs run at
 *       once, and a job that must wait says so on the wish's bar, leaves the line when the wish stops, and answers
 *       "not handled" after {@link MeshJob#queueWaitMs()} in line. Each wait is logged with the wish's short id.</li>
 *   <li>Runs the generation job ({@link MeshPipeline}: picture, Ember + Nano mesh, fit, parts, game steps, rig) in
 *       this process, on a thread of its own (in Java: a server needs no Python); then the motion check, triangles, J3 and J4
 *       data here.</li>
 *   <li>Tails its progress file and forwards each step's words and fraction to the wish's bar; ends the job (its Muse
 *       processes killed, the job stopped at its next step) when the core says the wish stopped, or at
 *       {@link MeshJob#timeoutMs()}.</li>
 *   <li>On success makes the skeleton ({@link MeshSkeleton}, one box per moving part), keeps everything in the {@link MeshStore}
 *       (learned at once: the creature's rig gets the mesh by its species) and answers the SKELETON as the parts and
 *       the full fit as {@code full_shape} (the carrier and its size come from the whole creature).</li>
 * </ol>
 * Any failure answers "not handled", and the core makes the fast creature.
 *
 * <p><b>Reuse</b> (docs/MESH_CREATURES.md, "Reuse and forget"): a wish for a NAMED character whose finished mesh this
 * world already holds ({@link com.moddingfromamod.reference.CharacterLinks#meshFor}) gets that mesh at once, with no job
 * and no place in line: the new creature's species is added to the mesh ({@link MeshStore#addSpecies}). A character's
 * reference picture is kept too ({@link MeshKeptPicture}). Forgetting the character ({@code /moddy forget}) drops both,
 * so the next wish runs every step again.
 */
public final class MeshMaker implements DetailedCreatures {

    private static final Logger LOGGER = LoggerFactory.getLogger("moddy-detailed-maker");
    /** The answer's key for the whole fitted shape (the core's {@code DetailedSculpt.FULL_SHAPE}). */
    static final String FULL_SHAPE = "full_shape";

    /** The one maker (its line is per server). */
    public static final MeshMaker SHARED = new MeshMaker();

    /** True if this server can make detailed creatures. */
    public static boolean available() {
        return MeshJob.enabled();
    }

    /** This server's line for jobs: at most {@link MeshJob#maxJobs()} run at once, the rest wait in order. */
    static final MeshQueue QUEUE = new MeshQueue(MeshJob.maxJobs(), System::currentTimeMillis);

    /** How often a job in line looks again (and how quickly a stopped wish leaves the line). */
    private static final long LOOK_MS = 250;

    @Override
    public Answer make(Ask ask, Progress progress) {
        MinecraftServer server = ServerLifecycleHooks.getCurrentServer();
        if (!MeshJob.enabled() || server == null || ask.id().isBlank()) {
            return Answer.notHandled();
        }
        if (!MeshLive.published() && !MeshJob.forcedOn()) {
            // detailed creatures were turned on after this world started: its players have no shader pack to see one
            LOGGER.info("detailed {}: not this run (the shader pack is pushed when the world starts)", ask.id());
            return Answer.notHandled();
        }
        // named by the wish's short id, so a trace of the server log shows the line with the wish
        String wish = "wish " + (ask.wish() == null ? "none" : ask.wish().toString().substring(0, 8));
        Answer reused = reuse(ask, progress, server, wish);
        if (reused != null) {
            return reused;
        }
        String who = MeshJob.who(MeshJob.subject(ask.words(), ask.name()), ask.character());
        MeshQueue.Ticket ticket = QUEUE.enter(ask.id());
        try {
            if (!QUEUE.runs(ticket)) {
                LOGGER.info("{}: detailed {}: in line, {} ahead ({})", wish, ask.id(), QUEUE.ahead(ticket),
                        QUEUE.depth());
            }
            MeshQueue.Wait w = QUEUE.await(ticket, progress::stopped, MeshJob.queueWaitMs(), LOOK_MS,
                    ahead -> progress.step(MeshQueue.waitingWords(who, ahead), 0), Thread::sleep);
            switch (w.outcome()) {
                case STOPPED -> {
                    LOGGER.info("{}: detailed {}: the wish stopped after {} ms in line ({})", wish, ask.id(),
                            w.waitedMs(), QUEUE.depth());
                    return Answer.notHandled();
                }
                case TOO_LONG -> {
                    LOGGER.warn("{}: detailed {}: waited {} ms in line, longer than {} ms: the fast creature instead "
                            + "({})", wish, ask.id(), w.waitedMs(), MeshJob.queueWaitMs(), QUEUE.depth());
                    return Answer.notHandled();
                }
                default -> LOGGER.info("{}: detailed {}: job starts after {} ms in line ({})", wish, ask.id(),
                        w.waitedMs(), QUEUE.depth());
            }
            return run(ask, progress, server);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Answer.notHandled();
        } finally {
            QUEUE.leave(ticket);   // a job that made, failed, threw or was stopped frees its slot for the next in line
        }
    }

    /**
     * The character's finished mesh in this world, reused for this creature, or null to make one: only for a named
     * character, only when its link names a mesh this store still holds.
     */
    private Answer reuse(Ask ask, Progress progress, MinecraftServer server, String wish) {
        if (ask.character().isBlank()) {
            return null;
        }
        try {
            Optional<Reused> r = reuseFrom(MeshLive.store(server), ask.character(), ask.id());
            if (r.isEmpty()) {
                return null;
            }
            MeshLive.added(server, r.get().entry());
            progress.step("", 1.0);
            int bones = r.get().answer().getAsJsonArray("parts").size();
            LOGGER.info("{}: detailed {}: REUSED mesh {} made for {} before (no job; forget the character to make it "
                    + "again)", wish, ask.id(), r.get().entry().mesh(), ask.character());
            return Answer.made(r.get().answer(), "It is drawn as the detailed 3D model already made for "
                    + ask.character() + "; its " + bones + " parts move it.");
        } catch (Exception ex) {
            LOGGER.warn("{}: detailed {}: the kept mesh could not be reused, making a new one: {}", wish, ask.id(),
                    ex.toString());
            return null;
        }
    }

    /** A reused mesh: the answer a fresh job would give, and the store's new row for the new species. */
    record Reused(JsonObject answer, MeshStore.Entry entry) {
    }

    /**
     * The mesh {@code character}'s link names in {@code store}, added for {@code species} (no job), or empty when there
     * is none to reuse: no link (never made here, or forgotten) or the store no longer holds it.
     */
    static Optional<Reused> reuseFrom(MeshStore store, String character, String species) throws IOException {
        Optional<com.moddingfromamod.reference.CharacterLinks.Mesh> link =
                com.moddingfromamod.reference.CharacterLinks.meshFor(character, store.root());
        if (link.isEmpty() || !store.has(link.get().mesh())) {
            return Optional.empty();
        }
        JsonObject answer = reusedShape(store, link.get().mesh());
        return Optional.of(new Reused(answer, store.addSpecies(link.get().mesh(), species)));
    }

    /** A stored mesh's answer, as a fresh job's: its skeleton as the parts, its whole fit as {@code full_shape}. */
    static JsonObject reusedShape(MeshStore store, String mesh) throws IOException {
        Path d = store.dir(mesh);
        JsonArray bones = JsonParser.parseString(Files.readString(d.resolve("skeleton.json"))).getAsJsonObject()
                .getAsJsonArray("parts");
        JsonArray shape = JsonParser.parseString(Files.readString(d.resolve("sculpt.json"))).getAsJsonObject()
                .getAsJsonArray("parts");
        JsonObject answer = new JsonObject();
        answer.add("parts", bones);
        answer.add(FULL_SHAPE, shape);
        return answer;
    }

    /** One job, once it holds a slot: its {@link MeshJob#timeoutMs()} counts from here. */
    private Answer run(Ask ask, Progress progress, MinecraftServer server) {
        MeshStore store = MeshLive.store(server);
        String mesh = MeshStore.newMeshId(ask.id(), ThreadLocalRandom.current().nextLong());
        long t0 = System.currentTimeMillis();
        JobThread job = null;
        Path jobs = jobsDir(store);
        Path sessions = sessionsDir();
        boolean ok = false;
        try {
            Files.createDirectories(jobs);
            Path prog = jobs.resolve(mesh + ".progress.jsonl");
            Path log = jobs.resolve(mesh + ".log");
            Files.deleteIfExists(prog);
            String words = MeshJob.subject(ask.words(), ask.name());
            Files.writeString(log, "");
            job = JobThread.start(words, ask.character(), mesh, prog, jobs, sessions, log);
            LOGGER.info("detailed {} ({}): job started", ask.id(), mesh);
            long deadline = t0 + MeshJob.timeoutMs();
            long offset = 0;
            double shown = 0;
            String step = "none";
            while (true) {
                boolean ended = job.waitFor(250);
                long[] off = {offset};
                for (String line : newLines(prog, off)) {
                    Optional<MeshJob.Step> s = MeshJob.parse(line);
                    if (s.isPresent()) {
                        shown = MeshJob.barFraction(s.get(), shown);
                        progress.step(s.get().words(), shown);
                        step = s.get().step();
                    }
                }
                offset = off[0];
                if (ended) {
                    break;
                }
                if (progress.stopped()) {
                    job.end();
                    LOGGER.info("detailed {} ({}): the wish stopped, job ended at step {}", ask.id(), mesh, step);
                    return Answer.notHandled();
                }
                if (System.currentTimeMillis() > deadline) {
                    job.end();
                    LOGGER.warn("detailed {} ({}): no mesh in {} ms, job ended at step {}", ask.id(), mesh,
                            MeshJob.timeoutMs(), step);
                    return Answer.notHandled();
                }
            }
            Path out = jobs.resolve(mesh);
            // named by the wish's short id, so a trace of the server log shows it with the wish
            LOGGER.info("wish {}: detailed {} ({}): job steps: {}", ask.wish() == null ? "none"
                    : ask.wish().toString().substring(0, 8), ask.id(), mesh, stepTimes(out.resolve("times.json")));
            if (!job.ok()) {
                LOGGER.warn("detailed {} ({}): job failed: {}", ask.id(), mesh, error(out.resolve("times.json")));
                return Answer.notHandled();
            }
            // the skeleton: one box per moving part (what the rig spawns and poses), in Java
            Path full = out.resolve(mesh + "_sculpt.json");
            Path skel = out.resolve(mesh + "_skeleton.json");
            Files.writeString(skel, MeshSkeleton.skeleton(JsonParser.parseString(Files.readString(full))
                    .getAsJsonObject()).toString());
            // the triangles, limb weights and clips, and the J3 and J4 data: in Java (the job ends after
            // its motion step; this was trimesh24 V9, j3pack.creature and j3pack/j4pack.build)
            Path work = out.resolve("work").resolve("HQ-" + mesh);
            // the motion check: the game's own load, anatomy, gait and clips of the sent sculpt, in this process (#3224;
            // was rig23/run.sh, a second JVM with a swapped-in CreatureSculpt)
            progress.step(MeshJob.motionWords(words, ask.character()), Math.max(shown, MeshJob.MOTION_FRACTION));
            Path rigDir = out.resolve("rig");
            Files.createDirectories(rigDir);
            Path manifest = rigDir.resolve("manifest.json");
            Files.writeString(manifest, MeshJob.motionManifest(mesh, work.resolve("sent4.json")).toString());
            long tm = System.currentTimeMillis();
            java.util.Map<String, Object> summary = com.moddingfromamod.species.mesh.rig.RigEval.run(manifest, rigDir);
            Path frames = rigDir.resolve("out").resolve("ingame__mesh__" + mesh + ".json");
            if (!Files.isRegularFile(frames)) {
                LOGGER.warn("detailed {} ({}): the motion check made no frames: {}", ask.id(), mesh, summary.get("report"));
                return Answer.notHandled();
            }
            LOGGER.info("detailed {} ({}): motion {} ms: {}", ask.id(), mesh, System.currentTimeMillis() - tm,
                    MeshJob.verdict(summary));
            if (progress.stopped()) {
                return Answer.notHandled();
            }
            progress.step(MeshJob.serverStepWords(words, ask.character()), Math.max(shown, MeshJob.SERVER_STEP_FRACTION));
            long tt = System.currentTimeMillis();
            MeshTriangles.Result tri = MeshTriangles.v9(work.resolve("mesh_main.glb"), 1000);
            long tc = System.currentTimeMillis();
            MeshPacks.Creature creature = MeshCreature.build("HQ-" + mesh, tri.tris(), tri.cols(), work, frames);
            long tp = System.currentTimeMillis();
            MeshPacks.Result packs = MeshPacks.build(creature, out, MeshLive.mapColours());
            long te = System.currentTimeMillis();
            LOGGER.info("detailed {} ({}): triangles {} ms ({} triangles, {} plane(s), {} feature faces), weights {} ms, "
                    + "packs {} ms ({} J4 maps {})", ask.id(), mesh, tc - tt, tri.tris().length, tri.planes().planes(),
                    tri.featureFaces(), tp - tc, te - tp, packs.maps(), packs.segments());
            if (progress.stopped()) {
                return Answer.notHandled();
            }
            JsonObject prov = new JsonObject();
            prov.addProperty("words", ask.words());
            prov.addProperty("character", ask.character());
            prov.addProperty("name", ask.name());
            prov.addProperty("species", ask.id());
            prov.addProperty("player", ask.player() == null ? "" : ask.player().toString());
            prov.addProperty("wish", ask.wish() == null ? "" : ask.wish().toString());
            prov.addProperty("started", t0);
            prov.addProperty("stored", System.currentTimeMillis());
            if (!MeshLive.ensureShaders(server, true)) {
                LOGGER.warn("detailed {} ({}): no mesh shader pack, so no player could see it", ask.id(), mesh);
                return Answer.notHandled();
            }
            MeshStore.Entry e = store.add(mesh, ask.id(), out, prov);
            // the reuse link: the next wish for this character gets this mesh, until the character is forgotten
            com.moddingfromamod.reference.CharacterLinks.recordMesh(ask.character(), store.root(), mesh, ask.id());
            MeshLive.added(server, e);
            progress.step("", 1.0);
            JsonArray bones = JsonParser.parseString(Files.readString(skel)).getAsJsonObject().getAsJsonArray("parts");
            JsonArray shape = JsonParser.parseString(Files.readString(full)).getAsJsonObject().getAsJsonArray("parts");
            JsonObject answer = new JsonObject();
            answer.add("parts", bones);
            answer.add(FULL_SHAPE, shape);
            LOGGER.info("detailed {} ({}): made in {} ms, {} bones, {} shape boxes", ask.id(), mesh,
                    System.currentTimeMillis() - t0, bones.size(), shape.size());
            ok = true;
            return Answer.made(answer, "It is drawn as a detailed 3D model; its " + bones.size()
                    + " parts move it.");
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return Answer.notHandled();
        } catch (Exception ex) {
            LOGGER.warn("detailed {} ({}): failed", ask.id(), mesh, ex);
            return Answer.notHandled();
        } finally {
            if (job != null && job.running()) {
                job.end();
            }
            if (job != null) {
                MeshJob.cleanUp(jobs, sessions, mesh, ok);   // the store holds what it needs; no residue
            }
        }
    }

    /** Where jobs write: {@code moddingfromamod.hqmesh.work}, else {@code <world>/moddy-meshes/.jobs}. */
    static Path jobsDir(MeshStore store) {
        String work = System.getProperty("moddingfromamod.hqmesh.work", "");
        return work.isBlank() ? store.root().resolve(".jobs") : Path.of(work).toAbsolutePath();
    }

    /** The jobs' Muse Code workspaces: {@code moddingfromamod.hqmesh.sessions}, else {@code <tmp>/moddy-hqmesh-sessions}. */
    static Path sessionsDir() {
        return MeshJob.sessionsDefault();
    }

    /** The whole lines appended to {@code f} since {@code off[0]} (a half-written last line waits for the next read). */
    static List<String> newLines(Path f, long[] off) throws IOException {
        if (!Files.exists(f)) {
            return List.of();
        }
        try (RandomAccessFile r = new RandomAccessFile(f.toFile(), "r")) {
            long len = r.length();
            if (len <= off[0]) {
                return List.of();
            }
            byte[] b = new byte[(int) (len - off[0])];
            r.seek(off[0]);
            r.readFully(b);
            int last = -1;
            for (int i = b.length - 1; i >= 0; i--) {
                if (b[i] == '\n') {
                    last = i;
                    break;
                }
            }
            if (last < 0) {
                return List.of();
            }
            off[0] += last + 1;
            return List.of(new String(b, 0, last, StandardCharsets.UTF_8).split("\n"));
        }
    }

    private static String stepTimes(Path times) {
        try {
            String s = MeshJob.stepTimes(Files.readString(times));
            return s.isEmpty() ? "none recorded" : s;
        } catch (IOException e) {
            return "no times.json";
        }
    }

    private static String error(Path times) {
        try {
            JsonObject t = JsonParser.parseString(Files.readString(times)).getAsJsonObject();
            return t.has("error") ? t.get("error").getAsString() : "?";
        } catch (Exception e) {
            return "no times.json";
        }
    }

    /**
     * One generation job on a thread of its own ({@link MeshPipeline#job}), its log lines in {@code <mesh>.log}. Ending
     * it kills its Muse processes and waits (at most {@link #END_WAIT_MS}) for it to stop at its next step, so its
     * folders can be removed.
     */
    static final class JobThread {
        static final long END_WAIT_MS = 30_000;

        private final MeshPipeline.Cancel cancel = new MeshPipeline.Cancel();
        private final Thread thread;
        private volatile boolean ok;

        private JobThread(String words, String character, String mesh, Path prog, Path jobs, Path sessions, Path log) {
            MeshPipeline.Options opt = new MeshPipeline.Options(MeshJob.ember(), sessions, MeshJob.quotaStop(),
                    MeshJob.meshTimeoutMs(), false);
            MeshPipeline.Tools real = MeshPipeline.real(MeshJob.muse(), opt.ember(), sessions, cancel);
            // a character's reference picture is found once and kept, until the character is forgotten
            MeshPipeline.Tools tools = new MeshPipeline.Tools(real.session(), real.describer(),
                    new MeshKeptPicture(real.picture()), real.quota());
            thread = new Thread(() -> {
                try {
                    JsonObject t = MeshPipeline.job(words, character, jobs, mesh, prog, tools, opt, cancel,
                            line -> append(log, line));
                    ok = t.get("ok").getAsBoolean();
                } catch (Exception | Error e) {
                    append(log, "job: " + MeshPipeline.where(e));
                }
            }, "moddy-detailed-" + mesh);
            thread.setDaemon(true);
        }

        static JobThread start(String words, String character, String mesh, Path prog, Path jobs, Path sessions,
                               Path log) {
            JobThread j = new JobThread(words, character, mesh, prog, jobs, sessions, log);
            j.thread.start();
            return j;
        }

        /** True once the job has ended (within {@code ms}). */
        boolean waitFor(long ms) throws InterruptedException {
            thread.join(ms);
            return !thread.isAlive();
        }

        boolean running() {
            return thread.isAlive();
        }

        boolean ok() {
            return ok;
        }

        void end() {
            cancel.cancel();
            try {
                thread.join(END_WAIT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private static void append(Path log, String line) {
            try {
                Files.writeString(log, line + "\n", StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (IOException ignored) {
                // the log is for diagnosis only
            }
        }
    }
}
