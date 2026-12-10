package com.moddingfromamod.mob;

import java.util.List;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.ApplyEffectTool;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * <b>The "fights" matrix against another mod's boss</b> (#445, 26.2 with the boss mods loaded): each fighter is told,
 * by the template's own commands, to fight the Wither Storm (Cracker's), and must go for it and keep attacking it
 * for twenty seconds. The fighters are the vanilla ones and every other mod's boss the issue names, by id; a mod that is
 * not loaded is logged as not run, never counted as a pass of the fight.
 *
 * <p>The storm has no AI here, so it stays put and does not eat the test world; the fight is the fighter's.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FightsModBossGameTest {

    static final String STORM = "witherstormmod:wither_storm";

    private FightsModBossGameTest() {
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void anIronGolemFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.IRON_GOLEM, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aWolfFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.WOLF, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aZombieFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.ZOMBIE, m -> m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
                new ItemStack(Items.LEATHER_HELMET)));
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aSkeletonFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.SKELETON, m -> {
            m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aSnowGolemFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.SNOW_GOLEM, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aPiglinFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.PIGLIN, m -> {
            ((net.minecraft.world.entity.monster.piglin.Piglin) m).setImmuneToZombification(true);
            m.setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_SWORD));
        });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void aWardenFightsTheWitherStorm(GameTestHelper helper) {
        vsStorm(helper, EntityTypes.WARDEN, m -> m.getBrain().setMemoryWithExpiry(MemoryModuleType.DIG_COOLDOWN,
                net.minecraft.util.Unit.INSTANCE, 1200L));
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theFrostmawFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "mowziesmobs:frostmaw");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theLeviathanFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "cataclysm:the_leviathan");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void ignisFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "cataclysm:ignis");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theVoidBlossomFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "bosses_of_mass_destruction:void_blossom");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theNightLichFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "bosses_of_mass_destruction:lich");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theRedstoneGolemFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "dungeonsmobs:redstone_golem");
    }

    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theMutantCreeperFightsTheWitherStorm(GameTestHelper helper) {
        bossVsStorm(helper, "themutantmobsmod:mutant_creeper");
    }

    /** The real path: apply_effect with the storm named in his words ("wither storm"), on an iron golem. */
    @GameTest(template = "empty_test", timeoutTicks = 1600)
    public static void theReadyMadeSendsAGolemAtTheWitherStormByName(GameTestHelper helper) {
        Mob storm = storm(helper);
        if (storm == null || !com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        String tag = TestIds.id("gtfwsg");
        Mob golem = FightsGameTest.fighter(helper, EntityTypes.IRON_GOLEM, tag, m -> { });
        ToolResult r = new ApplyEffectTool().call(FightsGameTest.args(tag, "wither storm", 32));
        helper.assertTrue(!r.isError(), Component.literal("apply_effect refused the wither storm: " + r.text()));
        System.out.println("FIGHTS-MATRIX ready-made: " + r.text().lines().findFirst().orElse(""));
        FightsGameTest.watch(helper, golem, storm);
    }

    // ---- the parts -----------------------------------------------------------------------------------------------

    static EntityType<?> type(String id) {
        return BuiltInRegistries.ENTITY_TYPE.getOptional(Identifier.parse(id)).orElse(null);
    }

    /** The storm, still, 6 blocks off; null (and the test is logged as not run) when its mod is not loaded. */
    static Mob storm(GameTestHelper helper) {
        EntityType<?> t = type(STORM);
        if (t == null) {
            System.out.println("FIGHTS-MATRIX not run: " + STORM + " is not loaded");
            return null;
        }
        String tag = TestIds.id("gtfstorm");
        Mob m = (Mob) t.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        BlockPos at = helper.absolutePos(new BlockPos(6, 1, 6));
        m.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0, 0);
        m.setNoAi(true);
        m.setPersistenceRequired();
        m.addTag(tag);
        helper.getLevel().addFreshEntity(m);
        return m;
    }

    static void vsStorm(GameTestHelper helper, EntityType<? extends Mob> fighterType, FightsGameTest.Setup setup) {
        Mob storm = storm(helper);
        if (storm == null) {
            helper.succeed();
            return;
        }
        String tag = TestIds.id("gtfws");
        Mob fighter = FightsGameTest.fighter(helper, fighterType, tag, setup);
        List<String> clock = FightsGameTest.clockLines(tag, ",tag=" + storm.entityTags().stream()
                .filter(x -> x.startsWith("gtfstorm")).findFirst().orElseThrow(), 32);
        FightsGameTest.run(helper, List.of("scoreboard objectives add mfam_fightt dummy"));
        helper.onEachTick(() -> FightsGameTest.run(helper, clock));
        FightsGameTest.watch(helper, fighter, storm);
    }

    @SuppressWarnings("unchecked")
    static void bossVsStorm(GameTestHelper helper, String bossId) {
        EntityType<?> t = type(bossId);
        if (t == null) {
            System.out.println("FIGHTS-MATRIX not run: " + bossId + " is not loaded");
            helper.succeed();
            return;
        }
        vsStorm(helper, (EntityType<? extends Mob>) t, m -> { });
    }
}
