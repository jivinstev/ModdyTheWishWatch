package com.moddingfromamod.wishbuilder;

import com.moddingfromamod.testing.NoRiseForTest;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;

/**
 * #401: Go somewhere's newer trips, made through the Builder's own menus and {@link BuilderMake#run} with the real
 * tools. A structure a mod adds is searched in the dimension it stands in (this server has no mod with structures, so a
 * Nether fortress stands in for one, handed in as an installed place; and it generates no structures, so the search
 * itself answers a spot): he lands in the Nether, on ground, where it was found. The Nether there is staged, not
 * whatever the plot's own column holds: no ground at the found column (air over lava), a deep floor round it, and the one
 * place to stand four blocks east, twenty blocks higher. A height taken from there and used here hangs him in the air. And
 * one of his creatures, with him forty blocks off, on "My things": he lands beside it.
 *
 * <p>Was: #3043 A7: a Go-to make to another dimension, made through the Builder's own menus and {@link BuilderMake#run} with
 * the real tools. "The Nether" lands him in the Nether on ground he can stand on (not in lava, not in a wall), and "the
 * Overworld" brings him back.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class BuilderGoToModsGameTest {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    private BuilderGoToModsGameTest() {
    }

    @GameTest(template = "empty_test", batch = "builderGoToMods", timeoutTicks = 60000)
    public static void aModsStructureAndHisCreature(GameTestHelper helper) {
        BuilderAllowlist allow = BuilderAllowlist.REVIEWED;
        ServerPlayer p = com.moddingfromamod.testing.MockPlayerNetwork.inLevel(helper, "gtgomods");
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        com.moddingfromamod.testing.MockPlayerNetwork.actingChildFor(helper, p);
        var server = helper.getLevel().getServer();
        List<String> wrong = java.util.Collections.synchronizedList(new ArrayList<>());
        boolean[] done = {false};
        net.minecraft.world.entity.Mob[] pet = {null};
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was = new java.util.LinkedHashMap<>();
        com.moddingfromamod.testing.MockPlayerNetwork.afterTest(helper, () -> {
            var nether = helper.getLevel().getServer().getLevel(Level.NETHER);
            was.forEach((pos, state) -> nether.setBlock(pos, state, STAGE));
        });
        NoRiseForTest.forPlayer(helper, p);
        Thread t = new Thread(() -> {
            BuilderGoTo.Place fortress = new BuilderGoTo.Place("structure:minecraft:fortress", "Fortress", "minecraft:the_nether");
            try {
                // ── his creature, forty blocks off
                pet[0] = BuilderAbilityGameTest.onServer(server, () -> {
                    var cow = net.minecraft.world.entity.EntityType.COW.create(helper.getLevel(),
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    cow.setPos(at.getX() + 2.5, at.getY(), at.getZ() + 2.5);   // in the test's own, loaded, area
                    cow.setNoAi(true);
                    if (!helper.getLevel().addFreshEntity(cow)) {
                        return null;
                    }
                    com.moddingfromamod.mob.PetBehaviours.claim(cow, p.getUUID());
                    p.teleportTo(at.getX() + 40.5, at.getY() + 10, at.getZ() + 0.5);   // and he is forty blocks off
                    return (net.minecraft.world.entity.Mob) cow;
                }).get(10, TimeUnit.SECONDS);
                if (pet[0] == null) {
                    wrong.add("the cow could not be put in the world");
                    return;
                }
                BuilderFlow mine = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                mine.press("go_to");
                mine.mineTo(BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.mineOf(p.getUUID().toString()))
                        .get(10, TimeUnit.SECONDS));
                mine.press(BuilderGoTo.MINE_ID);
                String tile = BuilderGoTo.OWN + BuilderGoTo.CREATURE + pet[0].getStringUUID();
                if (mine.page().tiles().stream().noneMatch(x -> x.id().equals(tile))) {
                    wrong.add("My things does not list his cow: " + mine.page().tiles());
                    return;
                }
                mine.press(tile);
                if (!make(server, p, mine.spec(Map.of()), allow, wrong)) {
                    return;
                }
                double far = BuilderAbilityGameTest.onServer(server, () -> p.distanceTo(pet[0])).get(10, TimeUnit.SECONDS);
                if (far > 4) {
                    wrong.add("he is " + (int) far + " blocks from his cow after going to it");
                }

                // ── a mod's structure, in the dimension it stands in
                BuilderGoTo.installed(() -> List.of(fortress));
                // this world generates no structures: the search answers 40 blocks east of where it was asked from, in
                // the dimension it was asked in, and everything after it (which dimension, the ground, the landing) is real
                BlockPos[] asked = {null};
                com.moddingfromamod.agent.tools.TakeMeToTool.structureSearch = (level, from, target) -> {
                    asked[0] = from;
                    if (level.dimension() != Level.NETHER || !target.ids().equals(List.of("minecraft:fortress"))) {
                        return java.util.Optional.empty();
                    }
                    BlockPos found = from.offset(40, 0, 0);
                    stageNoGroundHere(level, found, was);
                    return java.util.Optional.of(found);
                };
                // typed: "take me to the fortress" opens Places from mods, narrowed to it
                String said = ApprenticeVisit.placeTarget("take me to the fortress");
                boolean opened = BuilderAbilityGameTest.onServer(server, () -> BuilderMenus.openModPlaces(p,
                        new BuilderSettings(true, allow), said)).get(10, TimeUnit.SECONDS);
                BuilderFlow typed = BuilderMenus.flowOf(p);
                if (!opened || typed == null || typed.step() != BuilderFlow.Step.GO_MODS
                        || !typed.page().tiles().stream().map(x -> x.id()).toList().equals(List.of(fortress.id()))) {
                    wrong.add("'take me to the fortress' did not open Places from mods with it: " + opened + " "
                            + (typed == null ? null : typed.step() + " " + typed.page().tiles()));
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    p.closeContainer();
                    return null;
                }).get(10, TimeUnit.SECONDS);
                BuilderFlow f = new BuilderFlow(allow, LibraryPresets.SHIPPED);
                f.press("go_to");
                f.press(BuilderGoTo.MODS_ID);
                if (f.step() != BuilderFlow.Step.GO_MODS) {
                    wrong.add("Places from mods opened on " + f.step());
                    return;
                }
                f.press(fortress.id());
                if (!make(server, p, f.spec(Map.of()), allow, wrong)) {
                    return;
                }
                BuilderAbilityGameTest.onServer(server, () -> {
                    if (p.level().dimension() != Level.NETHER) {
                        wrong.add("he is in " + p.level().dimension().location() + ", not the Nether");
                        return null;
                    }
                    BlockPos feet = p.blockPosition();
                    var level = p.level();
                    if (asked[0] == null || !feet.equals(ledgeAt(asked[0].offset(40, 0, 0)))) {
                        wrong.add("he is not on the only ground near the fortress: " + feet.toShortString() + ", not "
                                + (asked[0] == null ? null : ledgeAt(asked[0].offset(40, 0, 0)).toShortString()));
                    }
                    if (!level.getBlockState(feet).isAir() || !level.getBlockState(feet.above()).isAir()) {
                        wrong.add("he stands inside a block at " + feet.toShortString());
                    }
                    if (!level.getFluidState(feet).isEmpty()) {
                        wrong.add("he landed in lava at " + feet.toShortString());
                    }
                    // the landing looks up to 16 blocks out for ground to stand on (TakeMeToTool.netherGround), and the Nether
                    // under a random plot is real: 2 blocks was only right when the first column happened to be good
                    if (asked[0] == null || Math.abs(feet.getX() - (asked[0].getX() + 40)) > 17
                            || Math.abs(feet.getZ() - asked[0].getZ()) > 17) {
                        wrong.add("he is not where the fortress was found: " + feet.toShortString() + ", found at "
                                + (asked[0] == null ? null : asked[0].offset(40, 0, 0).toShortString()));
                    }
                    if (!level.getBlockState(feet.below()).isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)) {
                        wrong.add("no ground under him at " + feet.toShortString());
                    }
                    return null;
                }).get(120, TimeUnit.SECONDS);
            } catch (Throwable e) {
                wrong.add("threw: " + e);
            } finally {
                BuilderGoTo.installed(GoToServer::places);
                com.moddingfromamod.agent.tools.TakeMeToTool.structureSearch = com.moddingfromamod.item.Locate::find;
                if (pet[0] != null) {
                    server.execute(() -> pet[0].discard());
                }
                LOGGER.info("builder go-to mods GT: {}", wrong.isEmpty() ? "OK" : wrong);
                done[0] = true;
            }
        }, "builder-go-to-mods-gt");
        t.setDaemon(true);
        t.start();
        helper.onEachTick(() -> {
            if (done[0] && !wrong.isEmpty()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(String.join("; ", wrong));
            }
        });
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still going"));
            helper.assertTrue(wrong.isEmpty(), Component.literal(String.join("; ", wrong)));
        });
    }

    /** Tell clients, and nothing else: no neighbour reacts to the staging. */
    private static final int STAGE = net.minecraft.world.level.block.Block.UPDATE_CLIENTS
            | net.minecraft.world.level.block.Block.UPDATE_KNOWN_SHAPE;

    /** Where he can stand near {@code found}: the first neighbour column the product looks at. */
    private static BlockPos ledgeAt(BlockPos found) {
        return new BlockPos(found.getX() + 4, 60, found.getZ());
    }

    /**
     * Round {@code found}: air from y 40 up to the roof, over netherrack, with lava in the found column's own floor; and
     * a pillar four blocks east with its top at y 59. What was there goes into {@code was}.
     */
    private static void stageNoGroundHere(net.minecraft.server.level.ServerLevel nether, BlockPos found,
                                          Map<BlockPos, net.minecraft.world.level.block.state.BlockState> was) {
        var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
        var rock = net.minecraft.world.level.block.Blocks.NETHERRACK.defaultBlockState();
        var lava = net.minecraft.world.level.block.Blocks.LAVA.defaultBlockState();
        for (int dx = -4; dx <= 5; dx++) {
            for (int dz = -4; dz <= 4; dz++) {
                for (int y = 1; y <= 126; y++) {
                    BlockPos b = new BlockPos(found.getX() + dx, y, found.getZ() + dz);
                    boolean pillar = dx == 4 && dz == 0 && y < 60;
                    var state = dx == 0 && dz == 0 && y < 40 && y > 1 ? lava : y < 40 || pillar || y > 122 ? rock : air;
                    was.putIfAbsent(b, nether.getBlockState(b));
                    nether.setBlock(b, state, STAGE);
                }
            }
        }
    }

    private static boolean make(net.minecraft.server.MinecraftServer server, ServerPlayer p, BuilderSpec spec,
                                BuilderAllowlist allow, List<String> wrong) throws Exception {
        BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p),
                spec, allow, BuilderAbilityGameTest.protocol(), false, false))
                .get(120, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        LOGGER.info("builder go-to mods GT make: {} {} {}", r.outcome(), r.detail(), r.calls());
        if (r.outcome() != BuilderMake.Outcome.MADE) {
            wrong.add(spec.from() + " was not made: " + r.outcome() + " " + r.detail() + " " + r.calls());
            return false;
        }
        return true;
    }
}
