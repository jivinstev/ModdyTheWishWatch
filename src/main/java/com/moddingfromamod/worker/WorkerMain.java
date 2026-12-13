package com.moddingfromamod.worker;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The wish worker container's runner — <b>Minecraft-free, and deliberately stupid</b>.
 *
 * <p>HO-6. The server keeps DECIDING: {@code PoolPlan}, {@code WishSlots} and {@code IdlePolicy}
 * do not move, and this process never forms an opinion about how many workers there should be. It
 * reads one number the server publishes and converges on it.
 *
 * <p>⚠ <b>The number is a LEVEL, never a delta, and that is what makes this safe to write at all.</b>
 * A runner that reads "spawn one more" twice — a retry, a duplicated poll, a stale read — launches
 * two. A runner that reads "you should have two" twice still has two. Every failure mode of this
 * loop therefore converges instead of accumulating, which matters because the accumulating
 * direction costs money: a parked worker bills ~$0.033 a loop at ~65 loops an hour, so three of
 * them are ~$6.40/h doing nothing.
 *
 * <p>⚠ <b>Reaping travels on that same number.</b> {@code desired < running} IS the stop
 * instruction, so there is no arrangement in which this process can be told to start workers and
 * never be told to stop them.
 *
 * <p><b>What it does NOT have</b>, and each absence is a requirement rather than an oversight: no
 * Docker socket (A4 forbids it), no world, no server environment file, no RCON, no shared filesystem with
 * the server. Everything the agent legitimately needs is an MCP tool, which is why a worker needs
 * nothing but the MCP URL, a token, and the CLI.
 */
public final class WorkerMain {

    /** How often to ask. Short enough that a child does not wait, long enough to be free. */
    private static final long POLL_MS = Long.getLong("moddy.worker.pollMs", 5_000L);

    /** Prometheus gauge published by the server (HO-2/HO-6). */
    private static final Pattern DESIRED =
            Pattern.compile("(?m)^moddy_agent_desired_workers(?:\\{[^}]*})?\\s+([0-9]+(?:\\.[0-9]+)?)\\s*$");

    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();

    /**
     * Each running worker: this process's own child ({@code claude -p}, see {@link WorkerArgv#build}), so it is counted
     * by its {@link Process}, stopped by destroying its process tree, and a worker that exits on its own (its turn
     * ended, an error, a refused sign-in) is dropped and replaced on the next poll.
     *
     * <p>Until #353 these were {@code claude --bg} sessions, which detach: the launcher printed an id and exited, so
     * the runner had to scrape the id and stop each session through {@code claude stop <id>}.
     */
    private final List<Process> sessions = new ArrayList<>();

    private WorkerMain() {
    }

    private static String env(String key, String fallback) {
        String v = System.getenv(key);
        return v == null || v.isBlank() ? fallback : v.trim();
    }

    private static String require(String key) {
        String v = System.getenv(key);
        if (v == null || v.isBlank()) {
            // Named, and fatal. A worker that starts with no server to talk to produces wishes
            // that time out, which reads as a dead agent rather than as a missing variable —
            // this chunk's own headline risk.
            throw new IllegalStateException(key + " is not set. A worker with no " + key
                    + " cannot reach the wish server, and a wish that times out looks like a "
                    + "broken agent rather than a missing setting.");
        }
        return v.trim();
    }

    public static void main(String[] args) throws Exception {
        String mcpUrl = require("MODDY_MCP_URL");
        String metricsUrl = require("MODDY_METRICS_URL");
        String claudeCli = env("MODDY_CLAUDE_CLI", "claude");
        Path tokenFile = Path.of(env("MODDY_TOKEN_FILE", "/run/secrets/moddy-token"));
        Path workDir = Path.of(env("MODDY_WORKER_DIR", "/srv/worker"));

        String token = Files.readString(tokenFile, StandardCharsets.UTF_8).trim();
        if (token.isEmpty()) {
            throw new IllegalStateException(tokenFile + " is empty. The MCP endpoint requires a "
                    + "bearer token on every request; an empty one is rejected by the server and "
                    + "every wish would fail authentication rather than time out.");
        }
        Files.createDirectories(workDir);
        Path mcpConfig = writeMcpConfig(workDir, mcpUrl, token);

        String allowedTools = WorkerArgv.allowedToolsFromResource();
        String model = env("MODDY_MODEL", "");
        String effort = env("MODDY_EFFORT", "");

        say("runner up — mcp=" + mcpUrl + " metrics=" + metricsUrl
                + " tools=" + allowedTools.split(",").length + " model="
                + (model.isEmpty() ? "<cli default>" : model)
                + " effort=" + (effort.isEmpty() ? "<cli default>" : effort));

        WorkerMain runner = new WorkerMain();
        Runtime.getRuntime().addShutdownHook(new Thread(() -> runner.stopAll("shutdown")));
        runner.loop(metricsUrl, claudeCli, mcpConfig, allowedTools, model, effort);
    }

    private void loop(String metricsUrl, String claudeCli, Path mcpConfig,
                      String allowedTools, String model, String effort) throws InterruptedException {
        while (true) {
            Integer desired = readDesired(metricsUrl);
            if (desired == null) {
                // ⚠ DO NOTHING on an unreadable answer, rather than assuming zero or one. The
                // server being briefly unreachable — a restart, a slow scrape — must not stop a
                // worker that is mid-wish, and must not start one either. Holding is the only
                // action that is wrong in neither direction.
                say("could not read desiredWorkers; holding at " + sessions.size());
            } else {
                converge(desired, claudeCli, mcpConfig, allowedTools, model, effort);
            }
            Thread.sleep(POLL_MS);
        }
    }

    private void converge(int desired, String claudeCli, Path mcpConfig,
                          String allowedTools, String model, String effort) {
        // one that ended on its own is no longer a worker: the shortfall below replaces it.
        sessions.removeIf(p -> {
            if (!p.isAlive()) {
                say("a worker exited on its own (rc=" + p.exitValue() + ")");
                return true;
            }
            return false;
        });
        while (sessions.size() > desired) {
            stopOne("the pool wants " + desired);
        }
        while (sessions.size() < desired) {
            // ONE AT A TIME, and the loop re-reads the level next tick. Starting the whole
            // shortfall at once is how a momentary spike becomes a bill.
            if (!startOne(claudeCli, mcpConfig, allowedTools, model, effort)) {
                break;
            }
        }
    }

    private boolean startOne(String claudeCli, Path mcpConfig, String allowedTools,
                             String model, String effort) {
        String name = "wish-worker-" + (sessions.size() + 1);
        // The CLI refuses an untrusted working directory and a fresh container has no trust
        // record at all — the same launch-and-die AgentSession's pool hit (WorkspaceTrust).
        try {
            WorkspaceTrust.ensure(WorkspaceTrust.configPath(), Path.of("").toAbsolutePath());
        } catch (java.io.IOException e) {
            say("could not record the working directory as trusted for the CLI: " + e);
        }
        String id = java.util.UUID.randomUUID().toString();
        List<String> cmd = WorkerArgv.build(claudeCli, name, id,
                mcpConfig.toString(), allowedTools, model, effort, List.of());
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd);
            // The same scrub as AgentSession's pool: one rule, both launchers.
            WorkerEnv.scrub(pb.environment());
            // Every wish tool up front, on every model.
            ToolExposure.applyTo(pb.environment());
            pb.redirectErrorStream(true);
            pb.redirectOutput(ProcessBuilder.Redirect.INHERIT);   // its words in the container's log
            Process p = pb.start();
            // the prompt on stdin, then stdin closed: `-p` reads it to the end and starts.
            try (var in = p.getOutputStream()) {
                in.write(WorkerPrompt.text().getBytes(StandardCharsets.UTF_8));
            } catch (IOException e) {
                destroyTree(p);
                throw e;
            }
            sessions.add(p);
            say("started " + name + " as session " + id + " (" + sessions.size() + " running)");
            return true;
        } catch (IOException e) {
            say("could not start " + name + ": " + e);
            return false;
        }
    }

    private void stopOne(String why) {
        Process p = sessions.remove(sessions.size() - 1);
        destroyTree(p);
        say("stopped a worker — " + why + " (" + sessions.size() + " running)");
    }

    /** The worker and everything it started: {@code destroy()}, then forcibly whatever is alive after 2 s. */
    private static void destroyTree(Process p) {
        List<ProcessHandle> all = new ArrayList<>(p.toHandle().descendants().toList());
        all.add(p.toHandle());
        all.forEach(ProcessHandle::destroy);
        long until = System.currentTimeMillis() + 2_000L;
        for (ProcessHandle h : all) {
            try {
                h.onExit().get(Math.max(1, until - System.currentTimeMillis()),
                        java.util.concurrent.TimeUnit.MILLISECONDS);
            } catch (Exception ignored) {
                // forced below
            }
            if (h.isAlive()) {
                h.destroyForcibly();
            }
        }
    }

    private void stopAll(String why) {
        while (!sessions.isEmpty()) {
            stopOne(why);
        }
    }

    private static Integer readDesired(String metricsUrl) {
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(metricsUrl))
                    .timeout(Duration.ofSeconds(5)).GET().build();
            HttpResponse<String> res = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                return null;
            }
            Matcher m = DESIRED.matcher(res.body());
            // ⚠ ABSENT IS ABSENT, NEVER ZERO — the rule MetricsExposition is built on. A server
            // that publishes no gauge has not said "stop all workers"; it has said nothing, and
            // reading it as zero would reap a healthy pool every time the field is missing.
            return m.find() ? (int) Double.parseDouble(m.group(1)) : null;
        } catch (IOException | InterruptedException | RuntimeException e) {
            return null;
        }
    }

    private static Path writeMcpConfig(Path dir, String url, String token) throws IOException {
        // ⚠ The 900 s timeout is what lets a worker PARK on await_wish instead of polling, and it
        // is measured rather than guessed: without it the CLI aborts any tool call at 60 s, so
        // await_wish could never hold longer than that however the server configured itself.
        // 900 s here against AwaitWishTool's 540 s hold, so the SERVER always returns first and
        // the client never aborts.
        String json = "{\"mcpServers\":{\"wishwatch\":{\"type\":\"http\","
                + "\"url\":\"" + url + "\","
                + "\"timeout\":900000,"
                + "\"headers\":{\"Authorization\":\"Bearer " + token + "\"}}}}";
        Path file = dir.resolve("mcp.json");
        Files.writeString(file, json, StandardCharsets.UTF_8);
        return file;
    }

    private static void say(String msg) {
        System.out.println("[wish-worker] " + msg);
        System.out.flush();
    }
}
