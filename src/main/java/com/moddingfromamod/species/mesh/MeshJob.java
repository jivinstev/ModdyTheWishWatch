package com.moddingfromamod.species.mesh;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * <b>How the server runs the detailed-creature generation job</b> ({@link MeshPipeline}, in this process: no
 * Python on a server), decided without Minecraft: whether it is on, the Muse Code command, its settings, and how one line
 * of its progress file reads. Nothing here names a machine: every path is a system property.
 *
 * <ul>
 *   <li>{@code moddingfromamod.hqmesh}: {@code auto} (the default) makes detailed creatures when the Magician is on
 *       and one of its models runs on the player's Muse Code subscription ({@link #decide}); {@code on} always (a
 *       server operator who set Muse Code up for it), {@code off} never. Off, every creature is the fast one, and the
 *       tool says so.</li>
 *   <li>{@code moddingfromamod.hqmesh.muse}: the Muse Code command (default {@code muse} on the PATH, else
 *       {@code ~/.local/bin/muse}).</li>
 *   <li>{@code moddingfromamod.hqmesh.ember}: the Ember model of the mesh session and the describe call (default
 *       {@link MeshPipeline#EMBER}).</li>
 *   <li>{@code moddingfromamod.hqmesh.work}: where jobs write (default {@code <world>/moddy-meshes/.jobs}).</li>
 *   <li>{@code moddingfromamod.hqmesh.sessions}: the Muse Code workspaces, which must be outside any repository
 *       (default {@code <tmp>/moddy-hqmesh-sessions}).</li>
 *   <li>{@code moddingfromamod.hqmesh.timeoutS}: the most the server waits for a RUNNING job (default 225, inside the
 *       core's 240), counted from when it got its slot, not from when it joined the line.</li>
 *   <li>{@code moddingfromamod.hqmesh.meshTimeoutS}: the longest the mesh session may take (default 600; the job's
 *       own timeout above ends it first on a server).</li>
 *   <li>{@code moddingfromamod.hqmesh.maxJobs}: how many jobs run at once (default 2; the rest wait in line,
 *       {@link MeshQueue}).</li>
 *   <li>{@code moddingfromamod.hqmesh.queueWaitS}: the longest a job waits in line before the core makes the fast
 *       creature (default 150).</li>
 *   <li>{@code moddingfromamod.hqmesh.quotaStop}: DEV RUNS ONLY. Stop at this % of the 5-hour window. Unset, the
 *       default and always on a server: no quota checks at all, so the job makes no extra Muse calls in a child's wait
 *       (quota checks are for tuning sessions, not production).</li>
 * </ul>
 */
public final class MeshJob {

    private MeshJob() {
    }

    /** True if this server makes detailed creatures now ({@link #decide} on the property and the Magician's picks). */
    public static boolean enabled() {
        return decide(System.getProperty("moddingfromamod.hqmesh", ""), com.moddingfromamod.config.Magician.enabled(),
                com.moddingfromamod.config.MagicianPicks.current());
    }

    /** True when the switch says {@code on} (an operator's explicit choice, not the Magician's picks). */
    public static boolean forcedOn() {
        return "on".equals(System.getProperty("moddingfromamod.hqmesh", "").strip());
    }

    /**
     * Whether detailed creatures are made: {@code on} yes, {@code off} no; {@code auto} (or unset) only when the
     * Magician is on and its wish model or its helper model is a Muse model paid by subscription, because the job runs
     * on the player's own Muse Code sign-in (Ember and its 3D tool) and never on a key. Pure.
     */
    public static boolean decide(String property, boolean magicianOn, com.moddingfromamod.config.MagicianPicks picks) {
        String p = property == null ? "" : property.strip();
        if (p.equals("on")) {
            return true;
        }
        if (p.equals("off") || !magicianOn || picks == null) {
            return false;
        }
        boolean mainMuse = picks.main().map(m -> m.provider() == com.moddingfromamod.config.SupportedModels.Provider.MUSE)
                .orElse(false) && picks.mainPay().map(m -> m == com.moddingfromamod.config.SupportedModels.Mode.SUBSCRIPTION)
                .orElse(false);
        boolean cheapMuse = picks.cheap().map(m -> m.provider() == com.moddingfromamod.config.SupportedModels.Provider.MUSE)
                .orElse(false) && picks.cheapPay().map(m -> m == com.moddingfromamod.config.SupportedModels.Mode.SUBSCRIPTION)
                .orElse(false);
        return mainMuse || cheapMuse;
    }

    /** The Muse Code command: the property, else {@code muse} on the PATH, else {@code ~/.local/bin/muse}. */
    public static String muse() {
        String m = System.getProperty("moddingfromamod.hqmesh.muse", "").strip();
        if (!m.isEmpty()) {
            return m;
        }
        for (String dir : System.getenv().getOrDefault("PATH", "").split(java.io.File.pathSeparator)) {
            if (!dir.isEmpty() && Files.isExecutable(Path.of(dir, "muse"))) {
                return "muse";
            }
        }
        Path local = Path.of(System.getProperty("user.home"), ".local", "bin", "muse");
        return Files.isExecutable(local) ? local.toString() : "muse";
    }

    /** The Ember model ({@code hqmesh.ember}, default {@link MeshPipeline#EMBER}). */
    public static String ember() {
        String e = System.getProperty("moddingfromamod.hqmesh.ember", "").strip();
        return e.isEmpty() ? MeshPipeline.EMBER : e;
    }

    /** The longest the mesh session may take ({@code hqmesh.meshTimeoutS}, default 600). */
    public static long meshTimeoutMs() {
        try {
            return Long.parseLong(System.getProperty("moddingfromamod.hqmesh.meshTimeoutS", "600").strip()) * 1000L;
        } catch (NumberFormatException e) {
            return 600_000L;
        }
    }

    /** DEV ONLY: the quota stop ({@code hqmesh.quotaStop}), or null (always on a server: no quota calls). */
    public static Integer quotaStop() {
        String s = System.getProperty("moddingfromamod.hqmesh.quotaStop", "").strip();
        try {
            return s.isEmpty() ? null : Integer.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** The jobs' Muse Code workspaces: {@code moddingfromamod.hqmesh.sessions}, else {@code <tmp>/moddy-hqmesh-sessions}. */
    public static Path sessionsDefault() {
        return Path.of(System.getProperty("moddingfromamod.hqmesh.sessions",
                Path.of(System.getProperty("java.io.tmpdir"), "moddy-hqmesh-sessions").toString()));
    }

    public static long timeoutMs() {
        try {
            return Long.parseLong(System.getProperty("moddingfromamod.hqmesh.timeoutS", "225")) * 1000L;
        } catch (NumberFormatException e) {
            return 225_000L;
        }
    }

    /** How many jobs run at once on this server ({@code hqmesh.maxJobs}, default 2: what the 3D service takes). */
    public static int maxJobs() {
        try {
            return Math.max(1, Integer.parseInt(System.getProperty("moddingfromamod.hqmesh.maxJobs", "2").strip()));
        } catch (NumberFormatException e) {
            return 2;
        }
    }

    /**
     * The longest a job waits in line for a slot ({@code hqmesh.queueWaitS}, default 150) before the server says "not
     * handled" and the core makes the fast creature. Below the core's whole wait for a maker (4 minutes,
     * {@code DetailedSculpt.MAX_WAIT_MS}, counted from the ask, the line included) by about one job (~90 s), so a job
     * that starts at the limit can still finish before the core gives up.
     */
    public static long queueWaitMs() {
        try {
            return Math.max(0, Long.parseLong(System.getProperty("moddingfromamod.hqmesh.queueWaitS", "150").strip()))
                    * 1000L;
        } catch (NumberFormatException e) {
            return 150_000L;
        }
    }

    /**
     * What the job is asked to make. The model sees only these words, so they must say WHO it is: a wish that changes a
     * creature ("turn him into a detailed one") does not, and is given the creature's name in front.
     */
    public static String subject(String words, String name) {
        String w = words == null ? "" : words.strip();
        String n = name == null ? "" : name.strip();
        if (w.isEmpty() || n.isEmpty()) {
            return w.isEmpty() ? n : w;
        }
        return w.toLowerCase(java.util.Locale.ROOT).contains(n.toLowerCase(java.util.Locale.ROOT)) ? w
                : n + " (" + w + ")";
    }

    /**
     * What the bar calls the creature, as the job's {@code who_of} does: the character's name, or the wish's words
     * without a leading request ("make me", "please", ...) and article.
     */
    public static String who(String jobWords, String character) {
        if (character != null && !character.isBlank()) {
            return character;
        }
        String w = jobWords == null ? "" : jobWords.strip().toLowerCase(java.util.Locale.ROOT);
        w = w.replaceFirst("^(?:(?:please |can i (?:have|get) |i want |make me |give me |spawn ))+", "");
        return w.replaceFirst("^(?:a|an|the|some) ", "");
    }

    /** The bar while the server runs the motion check (the job's own words and place for that step). */
    public static String motionWords(String jobWords, String character) {
        return "Teaching your " + who(jobWords, character) + " to move...";
    }

    static final double MOTION_FRACTION = 0.80 * 0.97;

    /** The motion check's manifest for one job: its sent sculpt, as the job's {@code motion()} wrote it. */
    public static com.google.gson.JsonArray motionManifest(String mesh, Path sent) {
        com.google.gson.JsonObject r = new com.google.gson.JsonObject();
        r.addProperty("set", "ingame");
        r.addProperty("arm", "mesh");
        r.addProperty("creature", mesh);
        r.addProperty("path", sent.toAbsolutePath().toString());
        r.addProperty("stored_by", "hqmesh");
        r.addProperty("label", "HQ-" + mesh);
        r.addProperty("pass", "n");
        r.addProperty("drawn_by_ember", false);
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        a.add(r);
        return a;
    }

    /**
     * The motion check's verdict as the job recorded it: does the game keep the sculpt, does it move right, and the
     * top problem kinds (at most 8).
     */
    @SuppressWarnings("unchecked")
    public static java.util.Map<String, Object> verdict(java.util.Map<String, Object> summary) {
        java.util.Map<String, Object> v = new java.util.LinkedHashMap<>();
        Object rep = summary == null ? null : summary.get("report");
        if (!(rep instanceof java.util.Map<?, ?> r)) {
            return v;
        }
        Object valid = r.get("game_valid_by_set_arm");
        Object moves = r.get("animation_ok_by_set_arm");
        v.put("game_keeps_it", valid instanceof java.util.Map<?, ?> m ? m.get("ingame/mesh") : null);
        v.put("moves_right", moves instanceof java.util.Map<?, ?> m ? m.get("ingame/mesh") : null);
        List<Object> problems = new ArrayList<>();
        if (r.get("top_problem_kinds") instanceof List<?> l) {
            for (Object p : l) {
                if (problems.size() < 8 && p instanceof java.util.Map<?, ?> pm) {
                    problems.add(pm.get("kind"));
                }
            }
        }
        v.put("problems", problems);
        return v;
    }

    /** The bar while the server builds the triangles and packs (the job's own words and place for that step). */
    public static String serverStepWords(String jobWords, String character) {
        return "Bringing your " + who(jobWords, character) + " into Minecraft...";
    }

    static final double SERVER_STEP_FRACTION = 0.83 * 0.97;      // the job's "triangles" place on the bar (JOB_SHARE)

    /** How long a FAILED job's log and times are kept for diagnosis; a finished job's files go at once. */
    static final java.time.Duration KEEP_FAILED = java.time.Duration.ofDays(7);

    /**
     * Remove what one job left behind once the store has what it needs (no residue on a server).
     * The job's Muse workspace and output folder always go. A finished job's log and progress go too; a failed job
     * keeps its log, progress and {@code times.json} (as {@code <mesh>.times.json}) until {@link #sweep}.
     */
    public static void cleanUp(Path jobs, Path sessions, String mesh, boolean ok) {
        Path out = jobs.resolve(mesh);
        if (ok) {
            for (String f : List.of(".progress.jsonl", ".log")) {
                deleteTree(jobs.resolve(mesh + f));
            }
        } else {
            try {
                Path t = out.resolve("times.json");
                if (Files.isRegularFile(t)) {
                    Files.copy(t, jobs.resolve(mesh + ".times.json"),
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } catch (java.io.IOException ignored) {
                // diagnosis only
            }
        }
        deleteTree(out);
        deleteTree(sessions.resolve(mesh));
    }

    /**
     * At server start, when no job can be running: every job output folder and Muse workspace (a killed job's, or one
     * from before the server cleaned up after itself), and a failed job's small log files once older than
     * {@link #KEEP_FAILED}. Returns how many went.
     */
    public static int sweep(Path jobs, Path sessions, long nowMs) {
        int n = 0;
        for (Path d : List.of(jobs, sessions)) {
            if (!Files.isDirectory(d)) {
                continue;
            }
            try (java.util.stream.Stream<Path> s = Files.list(d)) {
                for (Path p : s.toList()) {
                    if (Files.isDirectory(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)
                            || nowMs - Files.getLastModifiedTime(p).toMillis() > KEEP_FAILED.toMillis()) {
                        deleteTree(p);
                        n++;
                    }
                }
            } catch (java.io.IOException ignored) {
                // best effort
            }
        }
        return n;
    }

    static void deleteTree(Path p) {
        if (!Files.exists(p, java.nio.file.LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (java.util.stream.Stream<Path> s = Files.walk(p)) {
            for (Path f : s.sorted(java.util.Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(f);
            }
        } catch (java.io.IOException ignored) {
            // best effort: the next start's sweep tries again
        }
    }

    /** One step from the progress file: the words for the bar and how far through the job (NaN: not said). */
    public record Step(String step, String words, double fraction) {
    }

    /** One line of the job's progress file, or empty if it is not one (a half-written line included). */
    public static Optional<Step> parse(String line) {
        if (line == null || line.isBlank()) {
            return Optional.empty();
        }
        try {
            JsonObject o = JsonParser.parseString(line).getAsJsonObject();
            String words = o.has("words") && o.get("words").isJsonPrimitive() ? o.get("words").getAsString() : "";
            double f = o.has("fraction") && o.get("fraction").isJsonPrimitive() ? o.get("fraction").getAsDouble()
                    : Double.NaN;
            String step = o.has("step") && o.get("step").isJsonPrimitive() ? o.get("step").getAsString() : "";
            return Optional.of(new Step(step, words, f));
        } catch (RuntimeException e) {
            return Optional.empty();
        }
    }

    /** The job's own numbers worth a line in the log, beside its steps ({@code times.json}'s {@code detail}). */
    static final List<String> DETAIL_TIMES = List.of("picture_ready_s", "image_generation_s", "asset_generation_s",
            "parts_describe_s", "parts_geometry_s");

    /**
     * Where a finished job's time went, as one log line: every step's seconds in the order they ran, the job's total,
     * then the parts of a step it timed itself. The server log is shipped off the server every minute (logship.sh);
     * {@code times.json} is not. Only numbers and step names: never the wish's words. "" if there is nothing to say.
     */
    public static String stepTimes(String timesJson) {
        try {
            JsonObject t = JsonParser.parseString(timesJson).getAsJsonObject();
            List<String> steps = seconds(t, "steps", null);
            if (t.has("total_s") && t.get("total_s").isJsonPrimitive()) {
                steps.add("total " + t.get("total_s").getAsDouble() + " s");
            }
            List<String> within = seconds(t, "detail", DETAIL_TIMES);
            return String.join(", ", steps) + (within.isEmpty() ? "" : " (within: " + String.join(", ", within) + ")");
        } catch (RuntimeException e) {
            return "";
        }
    }

    /** {@code "name 1.5 s"} for each number of {@code t}'s object {@code key} ({@code only} these names, or all). */
    private static List<String> seconds(JsonObject t, String key, List<String> only) {
        List<String> out = new ArrayList<>();
        if (t.has(key) && t.get(key).isJsonObject()) {
            t.getAsJsonObject(key).entrySet().forEach(e -> {
                if ((only == null || only.contains(e.getKey())) && e.getValue().isJsonPrimitive()
                        && e.getValue().getAsJsonPrimitive().isNumber()) {
                    out.add(e.getKey() + " " + e.getValue().getAsDouble() + " s");
                }
            });
        }
        return out;
    }

    /**
     * The bar's fraction for a step: the job runs to {@link #JOB_SHARE} of the whole (the skeleton and the store are
     * the rest); a step that said no fraction keeps the last one.
     */
    public static double barFraction(Step s, double last) {
        if (Double.isNaN(s.fraction())) {
            return last;
        }
        return Math.max(last, Math.max(0, Math.min(1, s.fraction())) * JOB_SHARE);
    }

    static final double JOB_SHARE = 0.97;
}
