package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.config.ModdySettings;
import com.moddingfromamod.config.PlayerSettings;
import com.moddingfromamod.config.SettingsCatalog;
import com.moddingfromamod.config.SupportedModels;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * <b>every worker Moddy started is stopped, on a provider switch and on quit, with what STARTED it.</b>
 *
 * <p>Stand-in workers throughout: a worker process that has a child of its own, as a {@code claude -p} worker has a
 * hook's shell. Every worker is this JVM's child (#353), so a stop is its whole process tree ending. The Magician is
 * off in a unit test, so {@code ClaudeCli.resolve()} is null here — exactly the state the switch leaves a real game
 * in, and the one an old stop path gave up on ("could not find the CLI to stop it").
 */
class WorkerStopTest {

    @TempDir
    Path dir;

    private java.util.function.Supplier<String> providerWas;
    private long graceWas;

    @BeforeEach
    void emptyPool() {
        providerWas = AgentSession.currentProvider;
        graceWas = WorkerStopper.graceMs;
        WorkerStopper.graceMs = 1_000L;
        AgentSession.stop();
    }

    @AfterEach
    void restore() {
        AgentSession.currentProvider = providerWas;
        AgentSession.stop();
        WorkerStopper.graceMs = graceWas;
        ModdySettings.overridesForTest(null);
        PlayerSettings.shared().clearForTest();
    }

    /** A process with a child: {@code sh} that starts a {@code sleep} and waits on it. */
    private static Process workerWithAChild() throws Exception {
        Process p = new ProcessBuilder("sh", "-c", "sleep 300 & wait").start();
        long until = System.currentTimeMillis() + 5_000;
        while (p.toHandle().descendants().findAny().isEmpty() && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }
        assertTrue(p.toHandle().descendants().findAny().isPresent(), "the stand-in worker never started its child");
        return p;
    }

    /**
     * Has it exited? Waits a moment: a killed process is a zombie until its parent (or init) reaps it, and the OS
     * reports a zombie as alive.
     */
    private static boolean gone(ProcessHandle h) {
        try {
            h.onExit().get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception ignored) {
            // still alive: reported below
        }
        return !h.isAlive();
    }

    private static List<ProcessHandle> tree(Process p) {
        List<ProcessHandle> out = new java.util.ArrayList<>(p.toHandle().descendants().toList());
        out.add(p.toHandle());
        return out;
    }

    @Test
    void aSwitchToMuseStopsTheClaudeWorkerAndEverythingItStarted() throws Exception {
        assertEquals(null, ClaudeCli.resolve(), "precondition: the CLI cannot be resolved (Magician off)");
        Process launcher = workerWithAChild();
        List<ProcessHandle> tree = tree(launcher);
        AgentSession.currentProvider = () -> AgentSession.PROVIDER_CLAUDE;
        AgentSession.adoptForTest("wish-granter", "0b9c6f2e-6a1d-4a43-9d2e-2f8d1c7e5a10", launcher,
                AgentSession.PROVIDER_CLAUDE);

        assertFalse(AgentSession.stopIfProviderChangedNow(), "same provider: the pool stays");
        assertEquals(1, AgentSession.workerCount());

        AgentSession.currentProvider = () -> AgentSession.PROVIDER_MUSE;
        assertTrue(AgentSession.stopIfProviderChangedNow(), "the picks moved to Muse: the Claude pool is stopped");
        assertEquals(0, AgentSession.workerCount());
        assertTrue(AgentSession.sessionIds().isEmpty());
        tree.forEach(h -> assertTrue(gone(h), "the worker's process " + h.pid() + " outlived the switch"));
    }

    @Test
    void aWorkerThatExitedByItselfIsStillOnRecordForTheStopThatForgetsIt() throws Exception {
        // A `claude -p` worker whose model ends its turn exits 0, and the deaf rule stops its slot minutes later. When
        // the exit dropped the launch record, that stop warned "has no record of how it was started" (#2589) for a
        // worker that was simply finished (seen three times in a seven-hour soak).
        Process done = new ProcessBuilder("sh", "-c", "exit 0").start();
        AgentSession.adoptForTest("wish-granter", "cccc3333", done, AgentSession.PROVIDER_CLAUDE);
        assertTrue(gone(done.toHandle()));
        long until = System.currentTimeMillis() + 5_000;
        while (!AgentSession.sessionIds().isEmpty() && System.currentTimeMillis() < until) {
            Thread.sleep(20);
        }
        assertTrue(AgentSession.sessionIds().isEmpty(), "an exited worker no longer counts as a session");
        assertTrue(AgentSession.launchRecordedForTest("cccc3333"),
                "an exited worker's launch is kept until the stop that forgets its slot");
        AgentSession.stop();
        assertFalse(AgentSession.launchRecordedForTest("cccc3333"), "and that stop drops it");
    }

    @Test
    void startReplacesAPoolStartedForTheOtherProvider() throws Exception {
        Process launcher = workerWithAChild();
        List<ProcessHandle> tree = tree(launcher);
        AgentSession.adoptForTest("wish-granter", "def67890", launcher, AgentSession.PROVIDER_CLAUDE);
        AgentSession.currentProvider = () -> AgentSession.PROVIDER_MUSE;
        AgentSession.start("/not/used");   // used to return early while any worker existed
        tree.forEach(h -> assertTrue(gone(h), "start() kept the Claude pool's process " + h.pid()));
        assertEquals(0, AgentSession.workerCount());
    }

    @Test
    void quittingKillsEveryWorkerAndItsChildrenMuseIncluded() throws Exception {
        Process muse = workerWithAChild();
        List<ProcessHandle> museTree = tree(muse);
        Process claude = workerWithAChild();
        List<ProcessHandle> claudeTree = tree(claude);
        AgentSession.adoptForTest("wish-granter", "musew-1", muse, AgentSession.PROVIDER_MUSE);
        AgentSession.adoptForTest("wish-granter-2", "aaaa1111", claude, AgentSession.PROVIDER_MUSE);

        long t0 = System.currentTimeMillis();
        AgentSession.stop();   // what the shutdown hook and the server stop call

        museTree.forEach(h -> assertTrue(gone(h), "the Muse worker's process " + h.pid() + " outlived quit"));
        claudeTree.forEach(h -> assertTrue(gone(h), "the Claude worker's process " + h.pid() + " outlived quit"));
        assertTrue(System.currentTimeMillis() - t0 < 5_000, "one grace for the whole pool, not one per worker");
        assertEquals(0, AgentSession.workerCount());
    }

    @Test
    void aWorkerThatIgnoresTermIsForceKilled() throws Exception {
        Process stubborn = new ProcessBuilder("sh", "-c", "trap '' TERM; sleep 300 & wait; sleep 300").start();
        Thread.sleep(200);
        long t0 = System.currentTimeMillis();
        WorkerStopper.killTree(stubborn.toHandle());
        assertTrue(gone(stubborn.toHandle()), "destroy() alone did not end it, destroyForcibly() must");
        assertTrue(System.currentTimeMillis() - t0 < 5_000, "the grace is short");
    }

    /** A pick change through the settings reaches the pool, off the calling thread. */
    @Test
    void aPickChangeThroughTheSettingsStopsTheOldProvidersPool() throws Exception {
        ModdySettings.overridesForTest(List.of());
        PlayerSettings.shared().clearForTest();
        PlayerSettings p = PlayerSettings.shared();
        p.set(SettingsCatalog.MAIN_MODEL, SupportedModels.OPUS);
        p.set(SettingsCatalog.MAIN_MODE, "api");
        p.set(SettingsCatalog.CHEAP_MODEL, SupportedModels.HAIKU);
        p.set(SettingsCatalog.CHEAP_MODE, "api");
        assertEquals(AgentSession.PROVIDER_CLAUDE, providerWas.get(), "Opus picks run Claude Code");
        AgentSession.currentProvider = providerWas;   // the real one, read from the settings
        Process launcher = workerWithAChild();
        List<ProcessHandle> tree = tree(launcher);
        AgentSession.adoptForTest("wish-granter", "bbbb2222", launcher, AgentSession.PROVIDER_CLAUDE);

        ModdySettings.Change c = ModdySettings.shared().change(SettingsCatalog.MAIN_MODEL, SupportedModels.WONDER,
                new ModdySettings.Who("host", true, false));
        assertTrue(c.done(), c.line());
        long until = System.currentTimeMillis() + 15_000;
        while (AgentSession.workerCount() > 0 && System.currentTimeMillis() < until) {
            Thread.sleep(50);
        }
        assertEquals(0, AgentSession.workerCount(), "the Claude pool outlived a switch to Muse picks");
        tree.forEach(h -> assertTrue(gone(h), "the Claude worker's process " + h.pid() + " outlived the switch"));
    }

    @Test
    void aPickChangeRunsTheHookAndNothingElseDoes(@TempDir Path settings) {
        AtomicInteger ran = new AtomicInteger();
        PlayerSettings player = new PlayerSettings(settings.resolve("s.json"));
        ModdySettings s = new ModdySettings(List::of, k -> java.util.Optional.empty(), () -> false, player)
                .afterPickChange(ran::incrementAndGet);
        ModdySettings.Who host = new ModdySettings.Who("host", true, false);
        assertTrue(s.change(SettingsCatalog.MAIN_MODEL, SupportedModels.OPUS, host).done());
        assertEquals(1, ran.get());
        s.change(SettingsCatalog.MAIN_MODEL, SupportedModels.OPUS, host);
        assertEquals(1, ran.get(), "the same value is not a change");
        s.change(SettingsCatalog.MAIN_MODE, "api", host);
        assertEquals(2, ran.get(), "how it is paid is a pick too");
    }
}
