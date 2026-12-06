package com.moddingfromamod.agent;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Finding Muse Code where its Windows installer (install.ps1) put it: the .exe its launcher runs, never muse.cmd. */
class MuseWindowsInstallTest {

    /** What install.ps1 + muse-launcher.ps1 leave behind, version {@code v}. */
    private static Path fakeInstall(Path dir, String v) throws Exception {
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("muse.cmd"), "@echo off\r\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(".muse-launcher.ps1"), "# launcher\n", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve(".muse-version"), v + "\n", StandardCharsets.UTF_8);
        Files.write(dir.resolve("muse-bin-" + v + ".exe"), new byte[] {'M', 'Z'});
        return dir;
    }

    @Test
    void theInstallFolderIsLocalAppDataProgramsMuseUnlessMuseInstallDirSaysOtherwise() {
        assertEquals(Optional.of(Path.of("C:/Users/kid/AppData/Local", "Programs", "muse")),
                MuseWindowsInstall.installDir(null, "C:/Users/kid/AppData/Local"));
        assertEquals(Optional.of(Path.of("D:/tools/muse")),
                MuseWindowsInstall.installDir("D:/tools/muse", "C:/Users/kid/AppData/Local"));
        assertEquals(Optional.empty(), MuseWindowsInstall.installDir(" ", null));
    }

    @Test
    void itRunsTheExeTheLauncherRecordsNeverTheCmd(@TempDir Path tmp) throws Exception {
        Path dir = fakeInstall(tmp.resolve("muse"), "1.4.2-R3");
        Path exe = MuseWindowsInstall.binary(dir).orElseThrow();
        assertEquals(dir.resolve("muse-bin-1.4.2-R3.exe"), exe);
        assertFalse(exe.toString().endsWith(".cmd"), "a .cmd re-reads a wish's words through cmd.exe");
    }

    @Test
    void anOlderExeLeftBehindIsNotTheOneRun(@TempDir Path tmp) throws Exception {
        Path dir = fakeInstall(tmp.resolve("muse"), "1.5.0-R1");
        Files.write(dir.resolve("muse-bin-1.4.2-R3.exe"), new byte[] {'M', 'Z'});
        assertEquals(dir.resolve("muse-bin-1.5.0-R1.exe"), MuseWindowsInstall.binary(dir).orElseThrow());
    }

    @Test
    void aHalfFinishedOrForeignFolderIsNotAnInstall(@TempDir Path tmp) throws Exception {
        assertTrue(MuseWindowsInstall.binary(tmp.resolve("none")).isEmpty(), "no folder");
        Path noExe = fakeInstall(tmp.resolve("a"), "1.4.2-R3");
        Files.delete(noExe.resolve("muse-bin-1.4.2-R3.exe"));
        assertTrue(MuseWindowsInstall.binary(noExe).isEmpty(), "the recorded program is missing");
        Path noState = fakeInstall(tmp.resolve("b"), "1.4.2-R3");
        Files.delete(noState.resolve(".muse-version"));
        assertTrue(MuseWindowsInstall.binary(noState).isEmpty(), "no .muse-version");
        Path bad = fakeInstall(tmp.resolve("c"), "1.4.2-R3");
        Files.writeString(bad.resolve(".muse-version"), "..\\..\\evil", StandardCharsets.UTF_8);
        assertTrue(MuseWindowsInstall.binary(bad).isEmpty(), "a record the launcher would refuse names no file");
        assertTrue(MuseWindowsInstall.binary(null).isEmpty());
    }

    @Test
    void windowsIsReadFromOsName() {
        assertTrue(MuseWindowsInstall.onWindows("Windows 11"));
        assertFalse(MuseWindowsInstall.onWindows("Linux"));
        assertFalse(MuseWindowsInstall.onWindows("Mac OS X"));
        assertFalse(MuseWindowsInstall.onWindows(null));
    }
}
