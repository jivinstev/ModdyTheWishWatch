package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Claude Code on Windows, found where its installer puts it ({@code irm https://claude.ai/install.ps1 | iex} writes
 * {@code %USERPROFILE%\.local\bin\claude.exe}) and on a {@code ;}-separated {@code PATH}, and never as npm's
 * {@code claude.cmd}: a {@code .cmd} runs through {@code cmd.exe}, which re-reads every argument. Pure: a temp home and
 * a {@code windows} flag, so it says the same on any machine; the real install is
 * {@code ClaudeWindowsLiveSmokeTest}'s.
 */
class ClaudeCliWindowsTest {

    @Test
    void theWindowsInstallersExeIsFound(@TempDir Path home) throws IOException {
        Path exe = file(home.resolve(".local/bin/claude.exe"));
        assertEquals(exe.toString(), ClaudeCli.fromWellKnown(home, true));
    }

    @Test
    void aBareClaudeOrACmdIsNotTheWindowsProgram(@TempDir Path home) throws IOException {
        file(home.resolve(".local/bin/claude"));
        file(home.resolve(".local/bin/claude.cmd"));
        assertNull(ClaudeCli.fromWellKnown(home, true));
    }

    @Test
    void windowsPathEntriesAreSplitOnSemicolonsAndOnlyTheExeIsTaken(@TempDir Path root) throws IOException {
        Path npm = Files.createDirectories(root.resolve("npm"));
        file(npm.resolve("claude.cmd"));
        file(npm.resolve("claude"));
        Path bin = Files.createDirectories(root.resolve("bin"));
        Path exe = file(bin.resolve("claude.exe"));
        String path = String.join(";", List.of(npm.toString(), "", bin.toString()));
        assertEquals(exe.toAbsolutePath().toString(), ClaudeCli.fromPath(path, true));
        assertNull(ClaudeCli.fromPath(npm.toString(), true));
    }

    @Test
    void offWindowsNothingChanges() {
        assertEquals("claude", ClaudeCli.programName(false));
        assertEquals("claude.exe", ClaudeCli.programName(true));
        assertEquals(new java.io.File("/dev/null"), WindowsArgs.nullFile(false));
        assertEquals(new java.io.File("NUL"), WindowsArgs.nullFile(true));
    }

    @Test
    void aWindowsWorkerReadsItsPromptFromAFileAndKeepsEveryOtherFlag() {
        String prompt = "x".repeat(40_000);   // the real one is over 33 KB; Windows allows 32,767 for the whole line
        List<String> argv = com.moddingfromamod.worker.WorkerArgv.build("claude.exe", "wish-granter", prompt,
                "mcp.json", "mcp__wishwatch__await_wish", "claude-haiku-5-5", "low", List.of());
        List<String> moved = com.moddingfromamod.worker.WorkerArgv.promptFromFile(argv, "C:\\w\\prompt.md");
        assertEquals(com.moddingfromamod.worker.WorkerArgv.FILE_PROMPT_STARTER, moved.get(4));
        assertEquals(List.of("--append-system-prompt-file", "C:\\w\\prompt.md"), moved.subList(argv.size(), moved.size()));
        List<String> rest = new java.util.ArrayList<>(moved.subList(0, argv.size()));
        rest.set(4, prompt);
        assertEquals(argv, rest, "nothing but the prompt moved: the tools, permissions and MCP flags are the same");
        int line = String.join(" ", WindowsArgs.forProcess(moved, true)).length();
        org.junit.jupiter.api.Assertions.assertTrue(line < 32_767, "the Windows command line still fits: " + line);
    }

    @Test
    void aWindowsFolderIsTrustedUnderBothSpellings() {
        String dir = "C:\\Users\\runneradmin\\.moddingfromamod\\session-25585";
        List<String> keys = com.moddingfromamod.worker.WorkspaceTrustKeys.of(dir, true);
        assertEquals(List.of(dir, "C:/Users/runneradmin/.moddingfromamod/session-25585"), keys);
        assertEquals(List.of("/home/me/.moddingfromamod/session-1"),
                com.moddingfromamod.worker.WorkspaceTrustKeys.of("/home/me/.moddingfromamod/session-1", false));
    }

    private static Path file(Path p) throws IOException {
        Files.createDirectories(p.getParent());
        Files.writeString(p, "");
        p.toFile().setExecutable(true);
        return p;
    }
}
