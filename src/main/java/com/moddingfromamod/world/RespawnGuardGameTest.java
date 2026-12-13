package com.moddingfromamod.world;

import java.util.List;
import java.util.UUID;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestPlots;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;

/**
 * <b>Nobody dies in a loop on their own base</b>: a player's island was covered in lava, every
 * respawn put him back in it, and he never had the seconds to open the watch. Each test drives the path a
 * real respawn takes ({@link WorldModuleHost#goHome}, {@link RespawnGuard#afterRespawn},
 * {@link RespawnGuard#died}) with a base of the test's own ({@link WorldModuleHost#forTest}, its own batch).
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class RespawnGuardGameTest {

    private static final String BATCH = "respawnguard";

    /** A base around the player's column, as an island is. */
    private static Bases basesFor(ServerPlayer him, int x, int y, int z) {
        UUID owner = him.getUUID();
        Base base = new Base(owner, Bases.OVERWORLD, x, y, z, y,
                new Region(x - 48, x + 48, z - 48, z + 48), new Region(x - 40, x + 40, z - 40, z + 40));
        return new Bases() {
            @Override public String noun() {
                return "island";
            }

            @Override public Base baseOf(UUID player) {
                return owner.equals(player) ? base : null;
            }

            @Override public UUID ownerAt(String dimension, double px, double pz) {
                return base.area().contains(px, pz) ? owner : null;
            }

            @Override public Bases.Pos positionOf(UUID player) {
                return new Bases.Pos(Bases.OVERWORLD, him.getX(), him.getY(), him.getZ());
            }
        };
    }

    private static boolean told(ServerPlayer p, String words) {
        List<String> chat = MockPlayerNetwork.chat(p);
        return chat.stream().anyMatch(l -> l.contains(words));
    }

    private static void clear(ServerLevel level, BlockPos c, int r, int up) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -1; dy <= up; dy++) {
                    level.setBlockAndUpdate(c.offset(dx, dy, dz), Blocks.AIR.defaultBlockState());
                }
            }
        }
    }

    /**
     * <b>A home that is lava, with nothing safe anywhere near, sends him to a glass pad above it</b> — never
     * back into the lava. In open sky on its own {@link TestPlots} site, so nothing within reach has a floor,
     * exactly as a lava-covered island in the void. (A plot is not enough: the safe-spot search reaches 24
     * blocks sideways and 96 up, into whatever a neighbouring plot's test left standing.)
     * Controls: the home spot itself is lava (he would burn there), and the search finds nothing else.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void aLavaHomeWithNowhereSafeNearGetsAGlassPadAbove(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerPlayer p = MockPlayerNetwork.asSurvival(MockPlayerNetwork.inLevel(helper));
        BlockPos site = TestPlots.RESPAWN_GUARD.at(helper, 0, 4, 0, 4);
        BlockPos home = new BlockPos(site.getX(), helper.absolutePos(new BlockPos(0, 120, 0)).getY(), site.getZ());
        clear(level, home, 3, 60);
        level.setBlockAndUpdate(home.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(home, Blocks.LAVA.defaultBlockState());
        try {
            // Premise: nothing safe within the search's reach, so the home comes back as itself.
            var found = com.moddingfromamod.vanilla.SafePlacement.safeHome(level, p, home.getX() + 0.5,
                    home.getY(), home.getZ() + 0.5);
            helper.assertTrue(found.distanceTo(new com.moddingfromamod.runtime.SafeSpot.Spot(
                    home.getX() + 0.5, home.getY(), home.getZ() + 0.5)) < 1.0e-6,
                    Component.literal("control: the premise 'nothing safe near the home' is broken, the search found "
                            + found + " (a neighbour's leftovers?)"));
            helper.assertTrue(com.moddingfromamod.vanilla.SafePlacement.buriedAt(level, p, home.getX() + 0.5,
                    home.getY(), home.getZ() + 0.5), Component.literal("control: a lava home spot must read as unsafe"));
            WorldModuleHost.goHome(p, basesFor(p, home.getX(), home.getY(), home.getZ()), level,
                    home.getX() + 0.5, home.getY(), home.getZ() + 0.5);
            BlockPos at = p.blockPosition();
            helper.assertTrue(at.getY() > home.getY(), Component.literal("he was not lifted out of the lava: " + p.position()));
            helper.assertTrue(level.getBlockState(at.below()).is(Blocks.GLASS),
                    Component.literal("he is not standing on the rescue pad: " + level.getBlockState(at.below())));
            helper.assertTrue(level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir(),
                    Component.literal("the pad has no room to stand"));
            helper.assertTrue(told(p, RespawnGuard.PAD_LINE),
                    Component.literal("he was not told about the pad: " + MockPlayerNetwork.chat(p)));
            helper.succeed();
        } finally {
            clear(level, home, 3, 60);
            p.discard();
        }
    }

    /** <b>A respawn on his own base is fireproof for a few seconds, and his fire is put out.</b> Off it, nothing. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void aRespawnOnHisBaseIsFireproofForAFewSeconds(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.asSurvival(MockPlayerNetwork.inLevel(helper));
        try {
            Bases mine = basesFor(p, p.getBlockX(), p.getBlockY(), p.getBlockZ());
            p.igniteForSeconds(8);
            RespawnGuard.afterRespawn(p, mine);
            helper.assertTrue(p.hasEffect(MobEffects.FIRE_RESISTANCE) && p.hasEffect(MobEffects.RESISTANCE),
                    Component.literal("no grace after a respawn on his own base"));
            helper.assertTrue(p.getRemainingFireTicks() <= 0, Component.literal("his fire was not put out"));
            int left = p.getEffect(MobEffects.FIRE_RESISTANCE).getDuration();
            helper.assertTrue(left <= RespawnGuard.GRACE_TICKS,
                    Component.literal("the grace must be short, not a power: " + left + " ticks"));

            // somebody else's base, or none: no grace
            p.removeAllEffects();
            RespawnGuard.afterRespawn(p, basesFor(p, p.getBlockX() + 5000, p.getBlockY(), p.getBlockZ()));
            helper.assertTrue(!p.hasEffect(MobEffects.FIRE_RESISTANCE),
                    Component.literal("a respawn off his base must not be graced"));
            RespawnGuard.afterRespawn(p, null);
            helper.assertTrue(!p.hasEffect(MobEffects.FIRE_RESISTANCE), Component.literal("no bases, no grace"));
            helper.succeed();
        } finally {
            p.discard();
        }
    }

    /**
     * <b>Three deaths on his base inside two minutes, and Moddy saves him at the next respawn</b>, with nothing for him
     * to run: moved at once (no ring: he did not ask) to the safe spot by his home, protected for what kept killing him
     * (falls: no damage for a few seconds, fireproof, and slow falling), and told so with a button back. A fourth death
     * straight after is not saved again (the cooldown). Then "take me back", his choice, rides the Go somewhere ring to
     * where he last DIED (what he was doing), not to the respawn spot he was standing on when the save came.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 300)
    public static void aDeathLoopIsSavedOnceAndHisWayBackRidesTheRing(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.asSurvival(MockPlayerNetwork.inLevel(helper, "gtsaveloop"));
        MockPlayerNetwork.afterTest(helper, () -> {
            RespawnGuard.forgetForTest(p.getUUID());
            p.setPermanentlyInvulnerable(false);
            MockPlayerNetwork.remove(p);
        });
        BlockPos start = helper.absolutePos(new BlockPos(1, 2, 1));
        BlockPos home = helper.absolutePos(new BlockPos(7, 2, 7));
        BlockPos respawn = helper.absolutePos(new BlockPos(4, 2, 1));
        p.teleportTo(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
        Bases mine = basesFor(p, home.getX(), home.getY(), home.getZ());
        com.moddingfromamod.wish.reveal.TravelRing.Trip[] back = new com.moddingfromamod.wish.reveal.TravelRing.Trip[1];
        helper.startSequence()
                .thenExecute(() -> {
                    long t = 1_000_000L;
                    RespawnGuard.died(p, mine, t, RespawnLoop.Cause.FALL);
                    RespawnGuard.afterRespawn(p, mine);
                    RespawnGuard.died(p, mine, t + 5_000, RespawnLoop.Cause.FALL);
                    RespawnGuard.afterRespawn(p, mine);
                    helper.assertTrue(!told(p, RespawnGuard.SAVED_LINE) && p.blockPosition().equals(start),
                            Component.literal("two deaths are not a loop yet, but he was saved"));
                    RespawnGuard.died(p, mine, t + 10_000, RespawnLoop.Cause.FALL);
                    helper.assertTrue(RespawnGuard.owed(p.getUUID()), Component.literal("the third death owes no save"));
                    // he respawns somewhere else on his base before the save: the way back is where he died, not here
                    p.teleportTo(respawn.getX() + 0.5, respawn.getY(), respawn.getZ() + 0.5);
                    p.removeAllEffects();
                    RespawnGuard.afterRespawn(p, mine);

                    // saved: at once, at home, no trip under way
                    helper.assertTrue(p.position().distanceTo(net.minecraft.world.phys.Vec3.atBottomCenterOf(home)) < 1.2,
                            Component.literal("he was not saved to the safe spot by his home: " + p.position()));
                    helper.assertTrue(!com.moddingfromamod.wish.reveal.TravelRing.travelling(p.getUUID()),
                            Component.literal("an automatic save rode the ring: it must be instant"));
                    // protected for a fall loop
                    var shield = p.getEffect(MobEffects.RESISTANCE);
                    helper.assertTrue(shield != null && shield.getAmplifier() >= 4,
                            Component.literal("no shield (Resistance V) after the save: " + shield));
                    helper.assertTrue(p.hasEffect(MobEffects.FIRE_RESISTANCE) && p.hasEffect(MobEffects.SLOW_FALLING),
                            Component.literal("a fall loop's save must be fireproof and slow-falling: "
                                    + p.getActiveEffects()));
                    // told, with the way back
                    helper.assertTrue(told(p, RespawnGuard.SAVED_LINE) && told(p, RespawnGuard.TAKE_ME_BACK)
                                    && told(p, RespawnGuard.BACK_WORDS),
                            Component.literal("he was not told he was saved, with the way back: " + MockPlayerNetwork.chat(p)));

                    // straight back into it: not saved again
                    RespawnGuard.died(p, mine, t + 12_000, RespawnLoop.Cause.FALL);
                    RespawnGuard.afterRespawn(p, mine);
                    helper.assertTrue(MockPlayerNetwork.chat(p).stream().filter(l -> l.contains(RespawnGuard.SAVED_LINE))
                                    .count() == 1,
                            Component.literal("a death straight after a save was saved again"));
                    helper.assertTrue(helper.getLevel().getServer().getCommands().getDispatcher().getRoot()
                                    .getChild(com.moddingfromamod.wish.ChildCommands.MODDY).getChild("rescue") == null,
                            Component.literal("/moddy rescue is still registered; the save replaced it"));

                    // his way back: the button's command, through the ring
                    helper.getLevel().getServer().getCommands().performPrefixedCommand(
                            p.createCommandSourceStack().withSuppressedOutput(),
                            com.moddingfromamod.wish.ChildCommands.MODDY + " " + com.moddingfromamod.wish.ChildCommands.BACK);
                    back[0] = com.moddingfromamod.wish.reveal.TravelRing.lastTrip(p.getUUID());
                    helper.assertTrue(back[0] != null && back[0].ringed()
                                    && back[0].outcome() == com.moddingfromamod.wish.reveal.TravelRing.Outcome.TRAVELLING,
                            Component.literal("'take me back' did not set off through the ring"));
                })
                .thenWaitUntil(() -> helper.assertTrue(
                        back[0].outcome() != com.moddingfromamod.wish.reveal.TravelRing.Outcome.TRAVELLING,
                        Component.literal("still travelling back")))
                .thenExecute(() -> {
                    helper.assertTrue(back[0].outcome() == com.moddingfromamod.wish.reveal.TravelRing.Outcome.WENT
                                    && back[0].departureDrawn() > 0 && back[0].arrivalDrawn() > 0,
                            Component.literal("the way back ended " + back[0].outcome() + " (" + back[0].why() + ")"));
                    helper.assertTrue(p.blockPosition().equals(start),
                            Component.literal("'take me back' did not take him to where he died: " + p.blockPosition()));
                })
                .thenSucceed();
    }

    /** A death somewhere that is not his base counts for nothing. */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 100)
    public static void deathsOffHisBaseAreNotALoop(GameTestHelper helper) {
        ServerPlayer p = MockPlayerNetwork.asSurvival(MockPlayerNetwork.inLevel(helper));
        try {
            Bases elsewhere = basesFor(p, p.getBlockX() + 5000, p.getBlockY(), p.getBlockZ());
            for (int i = 0; i < 5; i++) {
                RespawnGuard.died(p, elsewhere, 2_000_000L + i * 1_000L, RespawnLoop.Cause.FIRE);
            }
            RespawnGuard.afterRespawn(p, elsewhere);
            helper.assertTrue(!told(p, RespawnGuard.SAVED_LINE) && !RespawnGuard.owed(p.getUUID()),
                    Component.literal("deaths off his base were counted"));
            helper.succeed();
        } finally {
            RespawnGuard.forgetForTest(p.getUUID());
            p.discard();
        }
    }
}
