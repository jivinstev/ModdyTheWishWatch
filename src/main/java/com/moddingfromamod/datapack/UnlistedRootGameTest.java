package com.moddingfromamod.datapack;

import java.nio.file.Files;
import java.nio.file.Path;

import com.moddingfromamod.testing.GateShards;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wish.CommandGuard;
import net.minecraft.commands.Commands;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;

/**
 * <b>A compiled datapack refuses a command root {@code run_command} refuses for having no row</b> (#381). The guard's
 * table is an allowlist; a datapack used to apply only its DENY rows, so a pack could run any command another
 * installed mod registered. This registers a throwaway command on the live server, so the root is a real one the game
 * would run, then compiles a pack that runs it through the real compiler, and both paths must give the same answer.
 */
@GameTestHolder(GateShards.DEFAULT)
public final class UnlistedRootGameTest {

    private static final String ROOT = "gtunlisted381";

    private UnlistedRootGameTest() {
    }

    @GameTest(template = "empty_test", batch = "datapackRefuse")
    public static void aRegisteredCommandWithNoRowIsRefusedInADatapack(GameTestHelper helper) {
        if (!CbScriptCompiler.available()) {
            throw com.moddingfromamod.testing.gt.GameTestCompat.assertion("the CBScript compiler is part of the mod");
        }
        var dispatcher = helper.getLevel().getServer().getCommands().getDispatcher();
        if (dispatcher.getRoot().getChild(ROOT) == null) {
            dispatcher.register(Commands.literal(ROOT).executes(c -> 1));
        }
        // THE CONTROL: the root is a real, registered command, and it has no row; otherwise this proves nothing.
        helper.assertTrue(dispatcher.getRoot().getChild(ROOT) != null, Component.literal("the throwaway command did not register"));
        helper.assertTrue(CommandGuard.rule(ROOT) == null, Component.literal(ROOT + " has a CommandGuard row"));
        try {
            Path dir = Files.createTempDirectory("gt_unlisted_");
            String id = TestIds.id("gt_unl_");
            CompileResult bad = CbScriptCompiler.compile(dir.resolve("bad"), id, "gt unlisted root",
                    "reset\n    /" + ROOT + "\nend\n", dir.resolve("bad.zip"));
            String runCommand = CommandGuard.whyRefused(ROOT);
            helper.assertTrue(!bad.ok(), Component.literal("a datapack ran `" + ROOT + "`, which run_command refuses"));
            helper.assertTrue(runCommand != null && bad.failureSummary().contains(runCommand),
                    Component.literal("the two paths must refuse in the same words: run_command said " + runCommand
                            + ", the datapack said " + bad.failureSummary()));
            // ...and the same pack with a listed command still compiles.
            CompileResult ok = CbScriptCompiler.compile(dir.resolve("ok"), id + "b", "gt listed root",
                    "reset\n    /say hello\nend\n", dir.resolve("ok.zip"));
            helper.assertTrue(ok.ok(), Component.literal("a pack with a listed command must compile: " + ok.failureSummary()));
        } catch (java.io.IOException e) {
            throw com.moddingfromamod.testing.gt.GameTestCompat.assertion("temp dir: " + e);
        }
        helper.succeed();
    }
}
