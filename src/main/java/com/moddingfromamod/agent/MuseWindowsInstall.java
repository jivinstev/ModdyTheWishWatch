package com.moddingfromamod.agent;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * Where Muse Code's Windows installer ({@code irm https://dev.meta.ai/install.ps1 | iex}) puts the program, and which
 * file to run. Pure: no Minecraft, no process, only the files of the install folder.
 *
 * <p>The installer writes into {@code %MUSE_INSTALL_DIR%}, else {@code %LOCALAPPDATA%\Programs\muse}: a {@code muse.cmd}
 * command, a PowerShell launcher that keeps the program up to date, the program itself as
 * {@code muse-bin-<version>.exe}, and {@code .muse-version}, the version the launcher runs. This answers with the
 * same file the launcher would run (its {@code Get-ActiveBinary}): the {@code .exe} that {@code .muse-version} names.
 *
 * <p><b>Never {@code muse.cmd}.</b> A {@code .cmd} runs through {@code cmd.exe}, which reads every argument again, so a
 * wish's words holding {@code &}, {@code |}, {@code %} or {@code "} could break the call or run something else. The
 * {@code .exe} takes its arguments as they are. Running it directly skips the launcher's self-update; the launcher
 * updates the next time the player runs {@code muse} themselves.
 */
public final class MuseWindowsInstall {

    /** The launcher's own version pattern ({@code $version_pattern} in muse-launcher.ps1). */
    static final Pattern VERSION = Pattern.compile("^[0-9]+\\.[0-9]+\\.[0-9]+-R[0-9]+(\\.[0-9]+)?$");

    private MuseWindowsInstall() {
    }

    /**
     * The install folder the installer used: {@code installDirEnv} ({@code MUSE_INSTALL_DIR}) when set, else
     * {@code <localAppData>\Programs\muse}. Empty when neither is set.
     */
    public static Optional<Path> installDir(String installDirEnv, String localAppData) {
        if (installDirEnv != null && !installDirEnv.isBlank()) {
            return Optional.of(Path.of(installDirEnv.strip()));
        }
        if (localAppData != null && !localAppData.isBlank()) {
            return Optional.of(Path.of(localAppData.strip(), "Programs", "muse"));
        }
        return Optional.empty();
    }

    /**
     * The program in {@code dir}: {@code muse-bin-<version>.exe} for the version {@code .muse-version} records, when
     * that file is there. Empty when there is no record, the record is not a version the launcher would accept, or
     * its program is missing (a half-finished install): then Muse Code is not usable and the setup says so.
     */
    public static Optional<Path> binary(Path dir) {
        if (dir == null) {
            return Optional.empty();
        }
        Path state = dir.resolve(".muse-version");
        String version;
        try {
            if (!Files.isRegularFile(state)) {
                return Optional.empty();
            }
            version = Files.readString(state, StandardCharsets.UTF_8).strip();
        } catch (IOException | RuntimeException e) {
            return Optional.empty();
        }
        if (!VERSION.matcher(version).matches()) {
            return Optional.empty();
        }
        Path exe = dir.resolve("muse-bin-" + version + ".exe");
        return Files.isRegularFile(exe) ? Optional.of(exe) : Optional.empty();
    }

    /** Is this JVM on Windows? */
    public static boolean onWindows(String osName) {
        return osName != null && osName.toLowerCase(java.util.Locale.ROOT).startsWith("windows");
    }
}
