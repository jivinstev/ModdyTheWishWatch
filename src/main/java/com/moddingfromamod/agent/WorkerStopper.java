package com.moddingfromamod.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Stopping a wish worker with what STARTED it, never with what is chosen now</b>.
 *
 * <p>A worker is stopped later than it is started, and between the two the host can change everything a stop could
 * ask about: switch the Magician from Claude to Muse picks (which also turns the Magician off), so
 * {@code ClaudeCli.resolve()} answers null and {@code AgentSession.workerCliDir()} names the folder of the NEW wish
 * model. So every launch keeps the {@link Process} it started, and every stop ends exactly that.
 *
 * <p>Every wish worker, Claude Code ({@code claude -p}) and Muse Code alike, is <b>this JVM's own child</b>
 * (#353: a {@code claude --bg} session ignored an API key, and detached, so it had to be stopped through the CLI by
 * a scraped id and its daemon hunted down). A worker is stopped by {@link #killTree}: every descendant and the
 * process itself get {@code destroy()}, and whatever is alive after a short grace gets {@code destroyForcibly()}. A
 * plain {@code destroy()} of the parent alone left its children (a hook's shell) running.
 *
 * <p>No Minecraft here, so the process mechanics are Gate A tested with stand-in programs ({@code WorkerStopTest}).
 */
public final class WorkerStopper {

    private static final Logger LOGGER = LoggerFactory.getLogger(com.moddingfromamod.ModdingFromAModMod.MODID);

    /** How long a destroyed process gets to exit before it is force-killed. */
    static volatile long graceMs = 2_000L;

    private WorkerStopper() {
    }

    /**
     * Stop the worker {@code id}, the process {@code launched} that this JVM started for it. Never asks which CLI is
     * chosen now.
     *
     * @return true when the stop was carried out (the process tree is gone)
     */
    public static boolean stop(String id, Process launched) {
        if (launched == null) {
            LOGGER.warn("wish agent {} has no record of how it was started, so it cannot be stopped (#2589)", id);
            return false;
        }
        killTree(launched.toHandle());
        return true;
    }

    /**
     * Destroy {@code root} and every descendant: {@code destroy()} first, {@code destroyForcibly()} on whatever is
     * still alive after {@link #graceMs}. The descendants are listed BEFORE anything is destroyed, since a child whose
     * parent died is re-parented and no longer a descendant.
     */
    public static void killTree(ProcessHandle root) {
        if (root == null) {
            return;
        }
        List<ProcessHandle> all = new ArrayList<>();
        try {
            all.addAll(root.descendants().toList());
        } catch (RuntimeException ignored) {
            // a process that just exited has no descendants to list
        }
        all.add(root);
        killAll(all);
    }

    /** {@link #killTree}'s second half, for a list already taken. */
    static void killAll(List<ProcessHandle> handles) {
        List<ProcessHandle> alive = new ArrayList<>();
        for (ProcessHandle h : handles) {
            if (h != null && h.isAlive() && h.pid() != ProcessHandle.current().pid()) {
                h.destroy();
                alive.add(h);
            }
        }
        long until = System.currentTimeMillis() + graceMs;
        for (ProcessHandle h : alive) {
            long left = until - System.currentTimeMillis();
            if (left > 0) {
                try {
                    h.onExit().get(left, TimeUnit.MILLISECONDS);
                } catch (Exception ignored) {
                    // timed out, or interrupted: forced below
                }
            }
            if (h.isAlive()) {
                h.destroyForcibly();
            }
        }
    }
}
