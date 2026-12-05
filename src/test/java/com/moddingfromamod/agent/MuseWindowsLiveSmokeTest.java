package com.moddingfromamod.agent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.moddingfromamod.config.CliHarnessProbe;
import com.moddingfromamod.config.HarnessProbe;
import com.moddingfromamod.config.SupportedModels;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;

/**
 * A PAID smoke on a real Windows machine (a fraction of a cent, Spark 1.2 Contributor on {@code MUSE_API_KEY}), off
 * unless {@code MODDY_MUSE_WINDOWS_SMOKE=1}: Muse Code installed by its Windows installer
 * ({@code irm https://dev.meta.ai/install.ps1 | iex}) is FOUND by {@link MuseExec#locate()} with nothing pointing at it,
 * the Magician setup's program check ({@link CliHarnessProbe}) says it works on the key, and a prompt holding the
 * characters {@code cmd.exe} would re-read reaches the model unchanged. Run by {@code .github/workflows/muse-windows.yml}.
 */
@EnabledOnOs(OS.WINDOWS)
@EnabledIfEnvironmentVariable(named = "MODDY_MUSE_WINDOWS_SMOKE", matches = "1")
@org.junit.jupiter.api.extension.ExtendWith(com.moddingfromamod.config.MagicianOn.class)
class MuseWindowsLiveSmokeTest {

    private static final String BIN_PROP = "moddingfromamod.muse.bin";
    private String saved;

    @BeforeEach
    void unpinTheBinary() {
        // Gate A pins moddingfromamod.muse.bin=none so no test reaches a real binary; this one must find it unaided.
        saved = System.getProperty(BIN_PROP);
        System.clearProperty(BIN_PROP);
    }

    @AfterEach
    void repin() {
        if (saved != null) {
            System.setProperty(BIN_PROP, saved);
        }
    }

    @Test
    void theInstalledMuseCodeIsFoundAndAnswersOnTheKey() {
        String key = System.getenv("MUSE_API_KEY");
        assertTrue(key != null && !key.isBlank(), "the smoke needs MUSE_API_KEY");
        assertTrue(System.getenv("MUSE_BIN") == null, "MUSE_BIN must be unset: the point is finding it unaided");

        // 1. found where the installer put it: the .exe, never muse.cmd
        String bin = MuseExec.locate();
        System.out.println("SMOKE locate=" + bin);
        assertNotNull(bin, "MuseExec.locate() found no Muse Code on Windows");
        assertTrue(bin.endsWith(".exe"), "runs the .exe, not muse.cmd: " + bin);
        Path expected = MuseWindowsInstall.installDir(System.getenv("MUSE_INSTALL_DIR"), System.getenv("LOCALAPPDATA"))
                .orElseThrow();
        assertEquals(expected.toAbsolutePath().normalize(), Path.of(bin).getParent().toAbsolutePath().normalize());

        // 2. the Magician setup's own program check, as the "Use API keys" button runs it
        HarnessProbe.Result probe = new CliHarnessProbe().probe(SupportedModels.Harness.MUSE_CODE, System::getenv);
        System.out.println("SMOKE probe=" + probe.line() + " version=" + probe.version());
        assertTrue(probe.installed(), "the program check says Muse Code is not installed");
        assertTrue(probe.works(SupportedModels.Mode.API), "the program check's call on the key failed: " + probe.line());

        // 3. words cmd.exe would re-read reach the model as they are
        String words = "a & b | c %PATH% \"d\" ^e <f>";
        MuseExec.Answer a = MuseExec.runChain(bin, List.of(ModelFallbackTest.e("muse-spark-1.2-contributor:api")),
                "Repeat the user's text exactly, with nothing before or after it.", words, null, "low", key,
                System.currentTimeMillis() + 120_000L);
        System.out.println("SMOKE answer=" + (a == null ? null : a.text().strip()) + " model="
                + (a == null ? null : a.modelId()) + " arm=" + (a == null ? null : a.arm())
                + " costUsd=" + (a == null ? null : a.costUsd()) + " wallMs=" + (a == null ? null : a.wallMs()));
        assertNotNull(a, "Spark Contributor answered nothing on the key");
        assertEquals(MuseExec.ARM_API, a.arm());
        assertTrue(a.text().contains("%PATH%") && a.text().contains("& b | c"),
                "the words were changed on the way (cmd.exe?): " + a.text());
    }
}
