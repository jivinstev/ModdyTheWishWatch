package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * <b>The Muse Code 5-hour window, for DEV runs only</b> (the port of the prototype's {@code quota21.py}; a server never
 * asks). The window's % used as the newest usage record saw it: from the {@code run.usage} events of
 * the jobs' own Muse workspaces when one is under {@link #MAX_AGE_S} old, else from one tiny Ember call.
 */
public final class MeshQuota implements MeshPipeline.Quota {

    static final long MAX_AGE_S = 900;

    private final String muse;
    private final Path sessions;

    public MeshQuota(String muse, Path sessions) {
        this.muse = muse;
        this.sessions = sessions;
    }

    /** One allowance: the window's and the week's % used, and when it was read (epoch seconds). */
    record Allowance(Integer window, Integer weekly, double at) {
    }

    @Override
    public Integer windowPct() {
        Allowance a = newest(sessions);
        if (a == null || System.currentTimeMillis() / 1000.0 - a.at() > MAX_AGE_S) {
            Allowance asked = ask();
            a = asked != null ? asked : a;
        }
        return a == null ? null : a.window();
    }

    /** The newest allowance in the last dozen {@code events.jsonl} under {@code root} (by file time). */
    static Allowance newest(Path root) {
        if (root == null || !Files.isDirectory(root)) {
            return null;
        }
        List<Path> files;
        try (Stream<Path> s = Files.walk(root, 3)) {
            files = s.filter(p -> p.getFileName().toString().equals("events.jsonl"))
                    .sorted(Comparator.comparingLong(MeshQuota::mtime)).toList();
        } catch (IOException | java.io.UncheckedIOException e) {
            return null;
        }
        Allowance best = null;
        for (Path f : files.subList(Math.max(0, files.size() - 12), files.size())) {
            try {
                for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                    Allowance a = fromEvent(line);
                    if (a != null && a.weekly() != null && (best == null || a.at() > best.at())) {
                        best = a;
                    }
                }
            } catch (IOException | java.io.UncheckedIOException e) {
                // a half-written or unreadable file: the next one
            }
        }
        return best;
    }

    private static long mtime(Path p) {
        try {
            return Files.getLastModifiedTime(p).toMillis();
        } catch (IOException e) {
            return 0;
        }
    }

    /** The allowance of one {@code run.usage} event line, or null. Its time is {@code as_of_ms}, else now. */
    static Allowance fromEvent(String line) {
        if (line == null || !line.contains("\"allowance\"")) {
            return null;
        }
        try {
            JsonElement el = JsonParser.parseString(line);
            if (!el.isJsonObject()) {
                return null;
            }
            JsonObject p = el.getAsJsonObject().has("payload") && el.getAsJsonObject().get("payload").isJsonObject()
                    ? el.getAsJsonObject().getAsJsonObject("payload") : new JsonObject();
            if (!p.has("allowance") || !p.get("allowance").isJsonObject()) {
                return null;
            }
            JsonObject a = p.getAsJsonObject("allowance");
            double at = a.has("as_of_ms") && a.get("as_of_ms").isJsonPrimitive() ? a.get("as_of_ms").getAsDouble() / 1000
                    : System.currentTimeMillis() / 1000.0;
            return new Allowance(used(a, "window"), used(a, "weekly"), at);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Integer used(JsonObject a, String k) {
        if (!a.has(k) || !a.get(k).isJsonObject()) {
            return null;
        }
        JsonElement u = a.getAsJsonObject(k).get("used_percent");
        return u != null && u.isJsonPrimitive() ? (int) Math.floor(u.getAsDouble()) : null;
    }

    /** One tiny Ember call (quota21's), read for its usage record. */
    Allowance ask() {
        Path work = null;
        try {
            work = Files.createTempDirectory("quota21-");
            ProcessBuilder pb = new ProcessBuilder(muse, "exec", "--json", "--model", "muse-ember-1.0",
                    "--reasoning-effort", "low", "--preset", "empty", "--no-foreign-personal-context",
                    "--disable-reminders", "--workspace", work.toString(), "--trust-workspace", "Reply with the word ok.")
                    .directory(work.toFile());
            MeshPipeline.noKeys(pb.environment());
            Path out = work.resolve("out.jsonl");
            pb.redirectOutput(out.toFile()).redirectError(ProcessBuilder.Redirect.DISCARD);
            Process p = pb.start();
            if (!p.waitFor(120, TimeUnit.SECONDS)) {
                MeshPipeline.Cancel.kill(p);
                return null;
            }
            Allowance got = null;
            for (String line : Files.readAllLines(out, StandardCharsets.UTF_8)) {
                if (line.contains("\"run.usage\"")) {
                    Allowance a = fromEvent(line);
                    got = a != null ? new Allowance(a.window(), a.weekly(), System.currentTimeMillis() / 1000.0) : got;
                }
            }
            return got;
        } catch (IOException e) {
            return null;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } finally {
            if (work != null) {
                MeshJob.deleteTree(work);
            }
        }
    }
}
