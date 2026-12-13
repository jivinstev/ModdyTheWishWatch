package com.moddingfromamod.agent;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

/**
 * <b>A redirected wish worker gets its OWN Claude CLI config directory</b>, so nothing of this machine's own
 * Claude sign-in or settings reaches a worker pointed at another endpoint (#1679).
 *
 * <p>Found under {@code claude --bg}, which went through one daemon per config directory with the DAEMON's
 * environment: when any other background session was already alive on the machine, a Spark worker launched after it
 * silently ran on the Claude API with that session's sign-in, and the API refused {@code muse-spark-1.2-contributor}
 * ("There's an issue with the selected model"). Since #353 a worker is a {@code -p} child that runs with the
 * environment its launcher set, so that daemon is gone; the folder stays because the default one still holds this
 * machine's sign-in and the player's own settings (an {@code env} block among them), which a redirected worker must
 * not read.
 *
 * <p>Only a REDIRECT is moved (a worker pointed at a non-default endpoint, {@link
 * WishModel.Resolved#redirects()}); a worker on this machine's own sign-in keeps the default
 * directory, where its credentials are. The directory's {@code projects/} is a link to the default
 * one, so the transcripts land exactly where {@code wish-cost.py}, the harvest and every other
 * reader already look.
 */
public final class WorkerCliConfig {

    /** The CLI's own variable. */
    public static final String VAR = "CLAUDE_CONFIG_DIR";

    private WorkerCliConfig() {
    }

    /**
     * Where a redirected provider's CLI config lives: {@code <modHome>/cli/<provider>}, or null for
     * a worker that is not redirected (it keeps the CLI's default directory).
     */
    public static Path dirFor(Path modHome, WishModel.Resolved endpoint) {
        if (endpoint == null || !endpoint.redirects()) {
            return null;
        }
        String p = endpoint.provider() == null ? "" : endpoint.provider().toLowerCase(Locale.ROOT);
        String safe = p.replaceAll("[^a-z0-9_-]", "");
        return modHome.resolve("cli").resolve(safe.isEmpty() ? "redirect" : safe);
    }

    /**
     * Create {@code dir} and link its {@code projects/} to {@code defaultDir/projects}, so the
     * transcripts stay where every reader looks. Idempotent; an existing real {@code projects/}
     * directory is left alone rather than replaced (its transcripts would be lost).
     */
    public static void prepare(Path dir, Path defaultDir) throws IOException {
        Files.createDirectories(dir);
        Path shared = defaultDir.resolve("projects");
        Files.createDirectories(shared);
        Path link = dir.resolve("projects");
        if (Files.isSymbolicLink(link) || Files.exists(link)) {
            return;
        }
        Files.createSymbolicLink(link, shared.toAbsolutePath());
    }

    /** The directory this JVM's own CLI calls use: {@code $CLAUDE_CONFIG_DIR}, else {@code ~/.claude}. */
    public static Path defaultDir() {
        String set = System.getenv(VAR);
        if (set != null && !set.isBlank()) {
            return Path.of(set);
        }
        return Path.of(System.getProperty("user.home")).resolve(".claude");
    }

    /** Point a CLI subprocess at {@code dir}. A null dir leaves the environment alone. */
    public static void applyTo(Map<String, String> env, Path dir) {
        if (dir != null) {
            env.put(VAR, dir.toString());
        }
    }
}
