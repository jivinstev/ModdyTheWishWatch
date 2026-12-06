package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.config.CliHarnessProbe;
import com.moddingfromamod.config.HarnessProbe;
import com.moddingfromamod.config.SupportedModels;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * A PAID smoke on a real Windows machine, Haiku only (a fraction of a cent on {@code ANTHROPIC_API_KEY}), off unless
 * {@code MODDY_CLAUDE_WINDOWS_SMOKE=1}: Claude Code installed by its Windows installer
 * ({@code irm https://claude.ai/install.ps1 | iex}) is FOUND by {@link ClaudeCli#locate()} with nothing pointing at it,
 * the Magician setup's program check ({@link CliHarnessProbe}, a Haiku call) says it works on the key, and a one-shot
 * Haiku call launched the way the mod's helpers launch it ({@link WindowsArgs}, stdin on {@code NUL}) gets back words
 * {@code cmd.exe} would have re-read, unchanged. Run by {@code .github/workflows/claude-windows.yml}.
 */
@EnabledOnOs(OS.WINDOWS)
@EnabledIfEnvironmentVariable(named = "MODDY_CLAUDE_WINDOWS_SMOKE", matches = "1")
@org.junit.jupiter.api.extension.ExtendWith(com.moddingfromamod.config.MagicianOn.class)
class ClaudeWindowsLiveSmokeTest {

    private static final String CLI_PROP = "moddingfromamod.cli";
    private String saved;

    @BeforeEach
    void unpinTheCli() {
        // Gate A pins moddingfromamod.cli=none so no test reaches a real CLI; this one must find it unaided.
        saved = System.getProperty(CLI_PROP);
        System.clearProperty(CLI_PROP);
    }

    @AfterEach
    void repin() {
        if (saved != null) {
            System.setProperty(CLI_PROP, saved);
        }
    }

    @Test
    void theInstalledClaudeCodeIsFoundAndAnswersOnTheKey() throws Exception {
        String key = System.getenv("ANTHROPIC_API_KEY");
        assertTrue(key != null && !key.isBlank(), "the smoke needs ANTHROPIC_API_KEY");
        assertTrue(System.getenv("CLAUDE_CLI") == null, "CLAUDE_CLI must be unset: the point is finding it unaided");

        // 1. found where the installer put it: the .exe
        String bin = ClaudeCli.locate();
        System.out.println("SMOKE locate=" + bin);
        assertNotNull(bin, "ClaudeCli.locate() found no Claude Code on Windows");
        assertTrue(bin.toLowerCase(java.util.Locale.ROOT).endsWith("claude.exe"), "runs the .exe: " + bin);
        assertEquals(Path.of(System.getProperty("user.home"), ".local", "bin").toAbsolutePath().normalize(),
                Path.of(bin).getParent().toAbsolutePath().normalize());

        // 2. the Magician setup's own program check (a Haiku call), as the "Use API keys" button runs it
        HarnessProbe.Result probe = new CliHarnessProbe().probe(SupportedModels.Harness.CLAUDE_CODE, System::getenv);
        System.out.println("SMOKE probe=" + probe.line() + " version=" + probe.version());
        assertTrue(probe.installed(), "the program check says Claude Code is not installed");
        assertTrue(probe.works(SupportedModels.Mode.API), "the program check's call on the key failed: " + probe.line());

        // 3. a helper-shaped one-shot on Haiku: quoted by WindowsArgs, stdin on NUL, words cmd.exe would re-read
        String words = "a & b | c %PATH% \"d\" ^e <f>";
        String haiku = SupportedModels.find(SupportedModels.HAIKU).orElseThrow().workerSpec();
        List<String> argv = new ArrayList<>(List.of(bin, "-p",
                "Repeat the following text exactly, with nothing before or after it: " + words,
                "--model", haiku, "--tools", "", "--allowed-tools", "", "--strict-mcp-config",
                "--max-turns", "1", "--output-format", "text"));
        ProcessBuilder pb = new ProcessBuilder(WindowsArgs.forProcess(argv));
        com.moddingfromamod.worker.WorkerEnv.scrub(pb.environment());
        pb.environment().put("ANTHROPIC_API_KEY", key);
        pb.redirectInput(WindowsArgs.nullFile()).redirectErrorStream(true);
        long t0 = System.currentTimeMillis();
        Process p = pb.start();
        byte[] out = p.getInputStream().readAllBytes();
        assertTrue(p.waitFor(120, TimeUnit.SECONDS), "the Haiku call did not finish");
        String text = new String(out, StandardCharsets.UTF_8).strip();
        System.out.println("SMOKE answer=" + text + " exit=" + p.exitValue() + " model=" + haiku
                + " wallMs=" + (System.currentTimeMillis() - t0));
        assertEquals(0, p.exitValue(), "claude -p failed: " + text);
        assertTrue(text.contains("%PATH%") && text.contains("& b | c") && text.contains("\"d\""),
                "the words were changed on the way: " + text);
    }
}
