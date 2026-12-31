package com.moddingfromamod.wish.reveal;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.AgentContext;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.ModifyMobTool;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.mob.PetBehaviours;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.wishbuilder.BuilderMake;
import com.moddingfromamod.wishbuilder.BuilderSpec;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;

/**
 * <b>Gate B for the four wish cues of 2026-12-10</b>, through the real wish paths: a creature already in the world
 * that a wish befriends comes to him with hearts as that wish's handoff (#3060 a); a pet made in the same wish
 * arrives first and comes after (#3060 b, the "after the arrival" rule, {@link ArrivalCues}); a boss a wish brings
 * gets its entrance and lands with the shockwave ring (#3063); the ring on its own and its merging (#3065); an item
 * with a name of its own glints and shows its name as a title, a plain stack glints with no title (#3064).
 *
 * <p>How it LOOKS is Gate C's (the film). Each test looks only at what it made: its own wish, its own creature, its own
 * plot. Creatures move on real ticks, so these wait on the thing ({@code succeedWhen}), with every short-lived piece
 * of evidence watched on every tick.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class WishCuesGameTest {

    private static final String BATCH = "wishcues";

    /** The plot's floor, found rather than assumed (see PetBehavioursGameTest#floor). */
    private static int floor(GameTestHelper helper) {
        return helper.getBlockState(new BlockPos(4, 0, 4)).isAir() ? 1 : 0;
    }

    /** Run {@code body} as a wish of {@code child}'s on its own thread (the tools hop onto the server thread). */
    private static WishRun asWish(ServerPlayer child, String text, Runnable body, AtomicReference<Throwable> err,
                                  AtomicReference<Boolean> done) {
        return asWish(UUID.randomUUID(), child, text, body, err, done);
    }

    private static WishRun asWish(UUID wish, ServerPlayer child, String text, Runnable body,
                                  AtomicReference<Throwable> err, AtomicReference<Boolean> done) {
        String worker = TestIds.id("gt-wishcues-");
        WishRun run = Marshal.global().submit(wish, child.getUUID(), text);
        Marshal.global().assign(worker, wish);
        Thread th = new Thread(() -> {
            AgentContext.bind(worker);
            try {
                body.run();
            } catch (Throwable e) {
                err.set(e);
            } finally {
                AgentContext.unbind();
                done.set(true);
            }
        }, "gametest-wishcues");
        th.setDaemon(true);
        th.start();
        return run;
    }

    private static Mob wolf(GameTestHelper helper, BlockPos rel, String name) {
        Mob w = EntityType.WOLF.create(helper.getLevel(), EntitySpawnReason.COMMAND);
        BlockPos at = helper.absolutePos(rel);
        w.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 0f, 0f);
        w.setCustomName(Component.literal(name));
        helper.getLevel().addFreshEntity(w);
        return w;
    }

    private static double flat(Entity a, Entity b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    // ---- #3060 (a): an existing creature ----------------------------------------------------------------------------

    /**
     * "Make the wolf my friend" about a wolf already standing there: the change waits for the wish's handoff (it is not
     * played mid-wish), and at the finish the wish's handoff is the creature coming to him, not a summoning circle: the
     * wolf (friendly only, so nothing else would bring it) comes from about eight blocks to two blocks plus its radius in
     * front of him, held by the cue (its pet behaviour stands aside) and let go after, its Resistance gone.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_trust", timeoutTicks = 600)
    public static void anExistingCreatureABefriendingWishTouchesComesToHimAsItsHandoff(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuetrust");
        int y = floor(helper) + 1;
        BlockPos here = helper.absolutePos(new BlockPos(7, y, 1));
        child.teleportTo(here.getX() + 0.5, here.getY(), here.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        String name = "Trusty" + TestIds.id("").replaceAll("[^0-9a-zA-Z]", "");
        Mob wolf = wolf(helper, new BlockPos(1, y, 7), name);
        double start = flat(wolf, child);
        helper.assertTrue(start > 7, Component.literal("the wolf started too close to prove it came: " + start));
        AtomicReference<Throwable> err = new AtomicReference<>();
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        AtomicReference<ToolResult> out = new AtomicReference<>();
        WishRun[] run = new WishRun[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            if (run[0] != null) {
                Reveals.cut(run[0].wishId());
                WishOrbs.drop(run[0].wishId());
                Marshal.global().finish(run[0].wishId());
            }
            PetBehaviours.cued(wolf, false);
            wolf.discard();
        });
        run[0] = asWish(child, "make " + name + " my friend", () -> out.set(new ModifyMobTool().call(JsonParser.parseString(
                "{\"scope\":\"one\",\"target\":\"@nearest\",\"friendly\":true}").getAsJsonObject())), err, done);
        boolean[] cuedEarly = new boolean[1], cued = new boolean[1], finaled = new boolean[1];
        int[] waited = {-1};
        double[] nearest = {start};
        helper.onEachTick(() -> {
            if (!done.get() || run[0] == null) {
                return;
            }
            if (!finaled[0]) {
                waited[0] = Reveals.trustWaiting(run[0].wishId());
                cuedEarly[0] |= PetBehaviours.cuedNow(wolf);
                // the pillar he wished under, then the finish: what finish_wish does (Reveals.finale)
                WishOrbs.showForTest(level, run[0].wishId(), here.getX() - 1.5, here.getY(), here.getZ() + 2.5, 1, 1f, 0,
                        PillarLook.Style.EVOLVED, PillarLook.Character.APPRENTICE, null, WishOrbs.paletteOf(child.getUUID()));
                Reveals.finale(run[0], () -> { });
                finaled[0] = true;
                return;
            }
            cued[0] |= PetBehaviours.cuedNow(wolf);
            nearest[0] = Math.min(nearest[0], flat(wolf, child));
        });
        double stop = TrustPlan.stopDistance(Fx.size(wolf)[0]);
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(err.get() == null, Component.literal("the wish threw: " + err.get()));
            helper.assertTrue(done.get() && out.get() != null && !out.get().isError(),
                    Component.literal("the befriending wish did not go through: " + out.get()));
            helper.assertTrue(finaled[0], Component.literal("waiting for the finish"));
            helper.assertTrue(waited[0] == 1, Component.literal("the existing wolf's cue did not wait for the wish's handoff: "
                    + waited[0] + " waiting"));
            helper.assertTrue(!cuedEarly[0], Component.literal("the wolf was moved before the wish's handoff"));
            helper.assertTrue(cued[0], Component.literal("the wolf never came: nearest " + String.format("%.1f", nearest[0])));
            helper.assertTrue(nearest[0] <= stop + TrustPlan.CLOSE_ENOUGH + 0.8,
                    Component.literal("the wolf did not come to him: nearest " + String.format("%.1f", nearest[0])
                            + " blocks, it stops at " + String.format("%.1f", stop)));
            helper.assertTrue(nearest[0] >= stop - 1.2, Component.literal("the wolf came into him, not in front of him: "
                    + String.format("%.1f", nearest[0])));
            helper.assertTrue(!PetBehaviours.cuedNow(wolf), Component.literal("waiting for the cue to let it go"));
            var res = wolf.getEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
            helper.assertTrue(res == null, Component.literal("the cue's Resistance was left on the wolf"));
            helper.assertTrue(Reveals.played(Reveals.Look.TRUST) > 0, Component.literal("no trust handoff was played"));
        }, null);
    }

    // ---- #3060 (b): a pet made in the same wish ---------------------------------------------------------------------

    /**
     * "A wolf pet that follows me", the way the Magician and the Builder grant it: under his pillar, run_command's summon
     * (watched by {@link SummonWatch}) brings a wolf, hidden for its arrival, and modify_mob turns follow on while it is
     * still hidden. The cue waits for the arrival ({@link ArrivalCues}) and never moves it while hidden; once shown at
     * its handoff's lock, it comes to him.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_pet", timeoutTicks = 800)
    public static void aPetMadeInTheSameWishArrivesFirstThenComesToHim(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuepet");
        int y = floor(helper) + 1;
        BlockPos at = helper.absolutePos(new BlockPos(7, y, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        BlockPos spot = helper.absolutePos(new BlockPos(1, y, 7));
        double sx = spot.getX() + 0.5, sz = spot.getZ() + 0.5;
        UUID wish = UUID.randomUUID();
        Mob[] wolf = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            SummonWatch.disarm(wish);
            Reveals.cut(wish);
            WishOrbs.drop(wish);
            Marshal.global().finish(wish);
            if (wolf[0] != null) {
                PetBehaviours.cued(wolf[0], false);
                wolf[0].discard();
            }
        });
        WishOrbs.showForTest(level, wish, sx, spot.getY(), sz, 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, WishOrbs.paletteOf(child.getUUID()));
        SummonWatch.arm(wish, child.getUUID(), level, sx, spot.getY(), sz, List.of("summon minecraft:wolf ~ ~ ~"));
        wolf[0] = EntityType.WOLF.create(level, EntitySpawnReason.COMMAND);
        wolf[0].snapTo(sx, spot.getY(), sz, 0f, 0f);
        level.addFreshEntity(wolf[0]);
        SummonWatch.disarm(wish);
        helper.assertTrue(SummonWatch.hidden(wolf[0]), Component.literal("the summoned wolf was not hidden for its arrival"));
        AtomicReference<Throwable> err = new AtomicReference<>();
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        AtomicReference<ToolResult> out = new AtomicReference<>();
        asWish(wish, child, "a wolf pet that follows me", () -> out.set(new ModifyMobTool().call(JsonParser.parseString(
                "{\"scope\":\"one\",\"target\":\"@nearest\",\"follow\":true}").getAsJsonObject())), err, done);
        boolean[] waitedWhileHidden = new boolean[1], cuedWhileHidden = new boolean[1], cuedAfter = new boolean[1];
        double[] nearest = {Double.MAX_VALUE};
        helper.onEachTick(() -> {
            Mob w = wolf[0];
            if (SummonWatch.hidden(w)) {
                waitedWhileHidden[0] |= ArrivalCues.waiting(w) > 0;
                cuedWhileHidden[0] |= PetBehaviours.cuedNow(w);
            } else if (PetBehaviours.cuedNow(w)) {
                cuedAfter[0] = true;
                nearest[0] = Math.min(nearest[0], flat(w, child));
            }
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(err.get() == null, Component.literal("the wish threw: " + err.get()));
            helper.assertTrue(done.get() && out.get() != null && !out.get().isError(),
                    Component.literal("the follow change did not go through: " + out.get()));
            helper.assertTrue(waitedWhileHidden[0], Component.literal("the follow cue did not wait for the arrival"));
            helper.assertTrue(!cuedWhileHidden[0], Component.literal("the cue moved the wolf during its arrival"));
            helper.assertTrue(cuedAfter[0], Component.literal("the wolf never came to him after its arrival"));
            helper.assertTrue(nearest[0] <= TrustPlan.stopDistance(Fx.size(wolf[0])[0]) + TrustPlan.CLOSE_ENOUGH + 0.8,
                    Component.literal("it did not reach him: " + nearest[0]));
            helper.assertTrue(!PetBehaviours.cuedNow(wolf[0]), Component.literal("waiting for the cue to let it go"));
            helper.assertTrue(Boolean.TRUE.equals(PetBehaviours.of(wolf[0]).follow()),
                    Component.literal("the wolf does not follow"));
        }, null);
    }

    /**
     * The same through the Builder (the bug it fixes: a named real mob with "Follows you" failed with "No mob
     * matching <name>"): a Builder make of a real wolf named by him with "Follows you" summons it under his pillar,
     * hidden for its arrival; modify_mob finds it by this wish's own record of what it made; the hearts wait for the
     * arrival and the wolf comes to him once shown.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_builderpet", timeoutTicks = REVEAL_TIMEOUT)
    public static void aBuilderNamedWolfThatFollowsArrivesThenComesToHim(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        RevealStart.stageStranger(helper, "gtwishcuebpetx");
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuebpet");
        BlockPos at = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        String name = "Rex" + TestIds.id("").replaceAll("[^0-9a-zA-Z]", "");
        Mob[] wolf = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(at).inflate(40),
                    m -> m.getCustomName() != null && name.equals(m.getCustomName().getString()))) {
                PetBehaviours.cued(m, false);
                m.discard();
            }
        });
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"mob:minecraft:wolf\",\"name\":\"" + name + "\",\"opts\":{\"acts\":\"pet\"}}").getAsJsonObject());
        CompletableFuture<BuilderMake.Result> made = make(level.getServer(), child, spec);
        RevealStart reveal = RevealStart.of(helper, child, made);
        boolean[] hidden = new boolean[1], waitedWhileHidden = new boolean[1], cuedWhileHidden = new boolean[1],
                cuedAfter = new boolean[1];
        helper.onEachTick(() -> {
            if (wolf[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(at).inflate(24),
                        m -> m.getCustomName() != null && name.equals(m.getCustomName().getString()))) {
                    wolf[0] = m;
                }
            }
            Mob w = wolf[0];
            reveal.tick(w, w != null && (hidden[0] || SummonWatch.hidden(w)));
            if (w == null) {
                return;
            }
            boolean h = SummonWatch.hidden(w);
            hidden[0] |= h;
            if (h) {
                waitedWhileHidden[0] |= ArrivalCues.waiting(w) > 0;
                cuedWhileHidden[0] |= PetBehaviours.cuedNow(w);
            } else if (hidden[0]) {
                cuedAfter[0] |= PetBehaviours.cuedNow(w);
            }
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(made.isDone(), Component.literal("still making"));
            helper.assertTrue(!made.isCompletedExceptionally(), Component.literal("the make threw"));
            helper.assertTrue(made.join().outcome() == BuilderMake.Outcome.MADE,
                    Component.literal("the Builder's named wolf that follows was not made: " + made.join()));
            helper.assertTrue(wolf[0] != null, Component.literal("no wolf named " + name));
            helper.assertTrue(Boolean.TRUE.equals(PetBehaviours.of(wolf[0]).follow()),
                    Component.literal("modify_mob did not find the wolf this wish made: it does not follow"));
            helper.assertTrue(hidden[0], Component.literal("the wolf was never hidden for its arrival"));
            helper.assertTrue(waitedWhileHidden[0], Component.literal("the hearts did not wait for the arrival"));
            helper.assertTrue(!cuedWhileHidden[0], Component.literal("the cue moved the wolf during its arrival"));
            helper.assertTrue(cuedAfter[0], Component.literal("the wolf never came to him after its arrival"));
        }, reveal::passed);
    }

    /**
     * "Two cows" are two cows to look at ({@link com.moddingfromamod.mob.StandApart}), through the Builder's real make with
     * its reveal: both are summoned on one point, hidden with their AI off, then shown. A friendly one beside him stands
     * still, and the game never pushes apart two on the very same point, so he saw one cow. These cannot walk (speed 0,
     * given while they are hidden), so only the game's own push can part them: a cow that strolls off would pass anyway.
     * And they part gently: the pushes of the whole time they were hidden, let go at once, would throw them blocks apart.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_twocows", timeoutTicks = REVEAL_TIMEOUT)
    public static void twoWishedCowsStandBesideEachOther(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        RevealStart.stageStranger(helper, "gtwishcuecowsx");
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuecows");
        BlockPos at = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        String name = "Moo" + TestIds.id("").replaceAll("[^0-9a-zA-Z]", "");
        List<Mob> cows = new java.util.ArrayList<>();
        MockPlayerNetwork.afterTest(helper, () -> cows.forEach(Mob::discard));
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"mob:minecraft:cow\",\"name\":\"" + name + "\",\"temper\":\"friendly\",\"count\":2}").getAsJsonObject());
        CompletableFuture<BuilderMake.Result> made = make(level.getServer(), child, spec);
        RevealStart reveal = RevealStart.of(helper, child, made);
        boolean[] bothHidden = new boolean[1];
        int[] shownFor = new int[1];
        double[] furthest = new double[1];
        helper.onEachTick(() -> {
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(at).inflate(24),
                    m -> m.getCustomName() != null && name.equals(m.getCustomName().getString()) && !cows.contains(m))) {
                m.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED).setBaseValue(0);
                cows.add(m);
            }
            bothHidden[0] |= cows.size() == 2 && cows.stream().allMatch(SummonWatch::hidden);
            if (bothHidden[0] && cows.stream().noneMatch(SummonWatch::hidden)) {
                shownFor[0]++;
                furthest[0] = Math.max(furthest[0], cows.get(0).position().distanceTo(cows.get(1).position()));
            }
            reveal.tick(cows.isEmpty() ? null : cows.get(0), bothHidden[0]);
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(made.isDone(), Component.literal("still making"));
            helper.assertTrue(!made.isCompletedExceptionally(), Component.literal("the make threw"));
            helper.assertTrue(made.join().outcome() == BuilderMake.Outcome.MADE,
                    Component.literal("the Builder's two cows were not made: " + made.join()));
            helper.assertTrue(cows.size() == 2, Component.literal(cows.size() + " cows were made, not 2"));
            helper.assertTrue(bothHidden[0], Component.literal("the cows were never hidden for their arrival"));
            helper.assertTrue(shownFor[0] >= 60, Component.literal("shown for " + shownFor[0] + " of 60 ticks"));
            helper.assertTrue(furthest[0] <= 2, Component.literal("the two cows were thrown " + furthest[0] + " blocks apart"));
            double apart = cows.get(0).position().distanceTo(cows.get(1).position());
            helper.assertTrue(apart >= 0.7, Component.literal("the two cows still stand one inside the other, "
                    + apart + " blocks apart"));   // a cow is 0.9 wide; the push fades as their boxes part
        }, reveal::passed);
    }

    /**
     * The creature goes to the WISHER, never to whoever is nearest: another player (and a spectator camera) stand
     * much closer to the pet this wish makes, and it still comes to the child who wished, and follows him after.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_wisher", timeoutTicks = 800)
    public static void aPetComesToItsWisherNotTheNearestPlayer(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        int y = floor(helper) + 1;
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuewisher");
        BlockPos at = helper.absolutePos(new BlockPos(7, y, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        BlockPos spot = helper.absolutePos(new BlockPos(1, y, 7));
        double sx = spot.getX() + 0.5, sz = spot.getZ() + 0.5;
        // the strangers: a playing child two blocks from the pet, and a spectator camera right beside it
        ServerPlayer other = MockPlayerNetwork.inLevel(helper, "gtwishcueother");
        other.teleportTo(sx + 2, spot.getY(), sz - 1);
        ServerPlayer camera = MockPlayerNetwork.inLevel(helper, "gtwishcuecamera");
        camera.setGameMode(net.minecraft.world.level.GameType.SPECTATOR);
        camera.teleportTo(sx + 1, spot.getY() + 1, sz);
        UUID wish = UUID.randomUUID();
        Mob[] wolf = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            SummonWatch.disarm(wish);
            Reveals.cut(wish);
            WishOrbs.drop(wish);
            Marshal.global().finish(wish);
            MockPlayerNetwork.remove(other);
            MockPlayerNetwork.remove(camera);
            if (wolf[0] != null) {
                PetBehaviours.cued(wolf[0], false);
                wolf[0].discard();
            }
        });
        WishOrbs.showForTest(level, wish, sx, spot.getY(), sz, 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, WishOrbs.paletteOf(child.getUUID()));
        SummonWatch.arm(wish, child.getUUID(), level, sx, spot.getY(), sz, List.of("summon minecraft:wolf ~ ~ ~"));
        wolf[0] = EntityType.WOLF.create(level, EntitySpawnReason.COMMAND);
        wolf[0].snapTo(sx, spot.getY(), sz, 0f, 0f);
        level.addFreshEntity(wolf[0]);
        SummonWatch.disarm(wish);
        AtomicReference<Throwable> err = new AtomicReference<>();
        AtomicReference<Boolean> done = new AtomicReference<>(false);
        AtomicReference<ToolResult> out = new AtomicReference<>();
        asWish(wish, child, "a wolf pet that follows me", () -> out.set(new ModifyMobTool().call(JsonParser.parseString(
                "{\"scope\":\"one\",\"target\":\"@nearest\",\"follow\":true}").getAsJsonObject())), err, done);
        boolean[] cued = new boolean[1];
        double[] toChild = {Double.MAX_VALUE}, toOther = {Double.MAX_VALUE};
        helper.onEachTick(() -> {
            if (PetBehaviours.cuedNow(wolf[0])) {
                cued[0] = true;
                toChild[0] = Math.min(toChild[0], flat(wolf[0], child));
            }
            if (cued[0]) {
                toOther[0] = Math.min(toOther[0], flat(wolf[0], other));
            }
        });
        double stop = TrustPlan.stopDistance(Fx.size(wolf[0])[0]);
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(err.get() == null && done.get() && out.get() != null && !out.get().isError(),
                    Component.literal("the follow change did not go through: " + out.get() + " " + err.get()));
            helper.assertTrue(cued[0], Component.literal("waiting for the cue"));
            helper.assertTrue(!PetBehaviours.cuedNow(wolf[0]), Component.literal("waiting for the cue to end"));
            helper.assertTrue(toChild[0] <= stop + TrustPlan.CLOSE_ENOUGH + 0.8, Component.literal(
                    "it did not come to the wisher: nearest " + String.format("%.1f", toChild[0])));
            helper.assertTrue(child.getUUID().toString().equals(PetBehaviours.ownerStored(wolf[0])),
                    Component.literal("its owner is not the wisher: " + PetBehaviours.ownerStored(wolf[0])));
        }, null);
    }

    // ---- every route that makes a creature friendly or a pet: the hearts after its arrival --------------------------

    /** The Apprentice's pick for "a wolf pet that follows me": a real wolf, "Follows you", no name. */
    @GameTest(template = "empty_test", batch = BATCH + "_apppet", timeoutTicks = REVEAL_TIMEOUT)
    public static void anApprenticePetArrivesThenComesToHim(GameTestHelper helper) {
        madeCreatureComes(helper, "gtwishcueapp", "{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"mob:minecraft:wolf\",\"opts\":{\"acts\":\"pet\"}}", true, true);
    }

    /**
     * The exact route a watch takes for the Apprentice's "a wolf pet that follows me" (and {@code wishstage
     * apprentice}): its pick {@code creature/animal:acts=pet;from=mob:minecraft:wolf}, pressed on this world's Builder
     * ({@code BuilderMenus.makeApprentice}, as {@code ApprenticeService.makePick} does). The spec it makes must carry
     * "Follows you"; the wolf it makes arrives, then comes to him with hearts, and follows him.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_apppick", timeoutTicks = REVEAL_TIMEOUT)
    public static void theApprenticesPetPickMakesAFollowerThatComesWithHearts(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        RevealStart.stageStranger(helper, "gtwishcuepickx");
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuepick");
        BlockPos at = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        var settings = com.moddingfromamod.wishbuilder.BuilderSettings.forPlayer(child.getUUID());
        var tree = com.moddingfromamod.wishbuilder.BuilderTree.of(settings.allow(),
                com.moddingfromamod.wishbuilder.LibraryPresets.SHIPPED);
        var pick = new com.moddingfromamod.wishbuilder.Apprentice.Pick("creature", "animal", java.util.Map.of(
                "acts", List.of("pet"), "from", List.of("mob:minecraft:wolf")));
        BuilderSpec spec = com.moddingfromamod.wishbuilder.BuilderMenus.apprenticeSpec(child, settings, tree, pick);
        helper.assertTrue("pet".equals(spec.opt(com.moddingfromamod.wishbuilder.BuilderActs.SLOT)),
                Component.literal("the Apprentice's pet pick lost \"Follows you\" on its way to the make: " + spec));
        AABB near = new AABB(at).inflate(24);
        java.util.Set<UUID> before = new java.util.HashSet<>();
        for (Mob m : level.getEntitiesOfClass(Mob.class, near)) {
            before.add(m.getUUID());
        }
        Mob[] made = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            if (made[0] != null) {
                PetBehaviours.cued(made[0], false);
                made[0].discard();
            }
        });
        RevealStart reveal = RevealStart.ofPick(helper, child);
        helper.assertTrue(com.moddingfromamod.wishbuilder.BuilderMenus.makeApprentice(child, settings, tree, pick),
                Component.literal("the pick was not made"));
        boolean[] arriving = new boolean[1], cuedAfter = new boolean[1];
        helper.onEachTick(() -> {
            if (made[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, near, m -> !before.contains(m.getUUID())
                        && m.tickCount < 40 && "minecraft:wolf".equals(Fx.typeId(m)))) {
                    made[0] = m;
                }
            }
            reveal.tick(made[0], arriving[0] || made[0] != null && ArrivalCues.arriving(made[0]));
            if (made[0] != null) {
                boolean a = ArrivalCues.arriving(made[0]);
                arriving[0] |= a;
                cuedAfter[0] |= !a && arriving[0] && PetBehaviours.cuedNow(made[0]);
            }
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(made[0] != null, Component.literal("no wolf yet"));
            helper.assertTrue(arriving[0], Component.literal("the wolf never had its arrival"));
            helper.assertTrue(cuedAfter[0], Component.literal("the wolf never came to him with hearts: "
                    + PetBehaviours.of(made[0])));
            helper.assertTrue(Boolean.TRUE.equals(PetBehaviours.of(made[0]).follow())
                            && Boolean.TRUE.equals(PetBehaviours.of(made[0]).friendly()),
                    Component.literal("the pet does not follow and stay friendly: " + PetBehaviours.of(made[0])));
            helper.assertTrue(child.getUUID().toString().equals(PetBehaviours.ownerStored(made[0])),
                    Component.literal("it is not his pet: " + PetBehaviours.ownerStored(made[0])));
        }, reveal::passed);
    }

    /** A ready-made creature with the friendly temper: friendly by its species, no modify_mob at all. */
    @GameTest(template = "empty_test", batch = BATCH + "_temperfriendly", timeoutTicks = REVEAL_TIMEOUT)
    public static void aFriendlyTemperedCreatureArrivesThenComesToHim(GameTestHelper helper) {
        madeCreatureComes(helper, "gtwishcuetf", "{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"preset:species/wolf\",\"temper\":\"friendly\"}", false, false);
    }

    /** A ready-made creature with the pet temper ("Follows you" on its species). */
    @GameTest(template = "empty_test", batch = BATCH + "_temperpet", timeoutTicks = REVEAL_TIMEOUT)
    public static void aPetTemperedCreatureArrivesThenComesToHim(GameTestHelper helper) {
        madeCreatureComes(helper, "gtwishcuetp", "{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"preset:species/wolf\",\"temper\":\"pet\"}", false, true);
    }

    /**
     * Make {@code specJson} (an Apprentice pick when {@code apprentice}) for a child of this test's own; the creature it
     * made (new near him, a wolf or a Moddy creature) arrives (hidden or assembled) and only then comes to him with the
     * cue; {@code follows}: it follows him after.
     */
    private static void madeCreatureComes(GameTestHelper helper, String who, String specJson, boolean apprentice,
                                          boolean follows) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer stranger = RevealStart.stageStranger(helper, who + "x");
        // PERMANENT CONTROL: the stranger's own wish is in flight all the while. Two at once is any game with a friend
        // in it, and it is when the creature was not known for this wish's: no reveal, and no hearts.
        java.util.UUID other = java.util.UUID.randomUUID();
        Marshal.global().submit(other, stranger.getUUID(), "a castle made of ice");
        MockPlayerNetwork.afterTest(helper, () -> Marshal.global().finish(other));
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, who);
        BlockPos at = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        AABB near = new AABB(at).inflate(24);
        java.util.Set<UUID> before = new java.util.HashSet<>();
        for (Mob m : level.getEntitiesOfClass(Mob.class, near)) {
            before.add(m.getUUID());
        }
        Mob[] made = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            if (made[0] != null) {
                PetBehaviours.cued(made[0], false);
                made[0].discard();
            }
        });
        // PERMANENT CONTROL: a creature somebody else's event brings in beside him, before his own arrives (an earlier
        // batch's "it's raining chickens" was still raining here). It is wished too, but not by HIS wish.
        Mob rained = com.moddingfromamod.mob.SpawnScope.during("event:" + java.util.UUID.randomUUID(),
                com.moddingfromamod.item.delivery.DeliveryPlan.Kind.HANDOVER,
                () -> helper.spawn(net.minecraft.world.entity.EntityType.CHICKEN, new BlockPos(1, floor(helper) + 1, 1)));
        MockPlayerNetwork.afterTest(helper, rained::discard);
        helper.assertTrue(com.moddingfromamod.mob.WishMobLimit.wishOf(rained.getUUID()) != null,
                Component.literal("control: the event's chicken is not recorded as wished"));
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString(specJson).getAsJsonObject());
        CompletableFuture<BuilderMake.Result> result = new CompletableFuture<>();
        MinecraftServer server = level.getServer();
        server.execute(() -> (apprentice
                ? BuilderMake.runApprentice(server, BuilderMake.Who.of(child), spec, null, protocol(), false, false)
                : BuilderMake.run(server, BuilderMake.Who.of(child), spec, null, protocol(), false, false, null))
                .whenComplete((r, err) -> {
                    if (err != null) {
                        result.completeExceptionally(err);
                    } else {
                        result.complete(r);
                    }
                }));
        RevealStart reveal = RevealStart.of(helper, child, result);
        java.util.Set<String> his = new java.util.HashSet<>();      // his own wish's id, while it is live
        boolean[] arriving = new boolean[1], cuedWhileArriving = new boolean[1], cuedAfter = new boolean[1];
        helper.onEachTick(() -> {
            for (WishRun r : Marshal.global().liveFor(child.getUUID())) {
                his.add(r.wishId().toString());
            }
            if (made[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, near, m -> !before.contains(m.getUUID())
                        && m.tickCount < 40 && madeBy(his, m))) {
                    made[0] = m;
                }
            }
            Mob m = made[0];
            reveal.tick(m, arriving[0] || m != null && ArrivalCues.arriving(m));
            if (m == null) {
                return;
            }
            boolean a = ArrivalCues.arriving(m);
            arriving[0] |= a;
            if (a) {
                cuedWhileArriving[0] |= PetBehaviours.cuedNow(m);
            } else if (arriving[0]) {
                cuedAfter[0] |= PetBehaviours.cuedNow(m);
            }
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(result.isDone() && !result.isCompletedExceptionally(), Component.literal("still making"));
            helper.assertTrue(result.join().outcome() == BuilderMake.Outcome.MADE,
                    Component.literal("not made: " + result.join()));
            helper.assertTrue(made[0] != null, Component.literal("no creature appeared near him"));
            helper.assertTrue(arriving[0], Component.literal("the creature never had its arrival"));
            helper.assertTrue(!cuedWhileArriving[0], Component.literal("the hearts played during the arrival"));
            helper.assertTrue(cuedAfter[0], Component.literal("it never came to him with hearts after its arrival: "
                    + PetBehaviours.of(made[0])));
            if (follows) {
                helper.assertTrue(Boolean.TRUE.equals(PetBehaviours.of(made[0]).follow()),
                        Component.literal("it does not follow him: " + PetBehaviours.of(made[0])));
            }
        }, reveal::passed);
    }

    /** Did one of {@code wishes} bring {@code m} in? A rig's carrier with no wish on record counts: only a make stands one. */
    private static boolean madeBy(java.util.Set<String> wishes, Mob m) {
        String wish = com.moddingfromamod.mob.WishMobLimit.wishOf(m.getUUID());
        return wish != null ? wishes.contains(wish) : Fx.has(m, com.moddingfromamod.vanilla.DisplayRig.RIG_TAG);
    }

    /**
     * The starter pet dragon (a watch button: {@code wishmob spawn pet_dragon}): a friendly companion species, so once
     * it has arrived it comes to him with hearts. Its wish mob is REPLACED by the rig's carrier while its handoff plays
     * (VanillaRigBridge), and the handoff's arrival was told about the old, removed mob, so no cue ever played for the
     * creature he can see (the animation validation of 2026-12-12, on a real Bedrock and Java client).
     */
    @GameTest(template = "empty_test", batch = BATCH + "_servedpet", timeoutTicks = REVEAL_TIMEOUT)
    public static void aServedStarterPetArrivesThenComesToHim(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcueservedpet");
        BlockPos here = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.connection.teleport(here.getX() + 0.5, here.getY(), here.getZ() + 0.5, 0f, 0f);
        BlockPos spot = helper.absolutePos(new BlockPos(5, floor(helper) + 1, 6));
        com.moddingfromamod.wish.Wish w = com.moddingfromamod.wish.Wish.create("a pet dragon",
                com.moddingfromamod.wish.WishSource.PRESET, System.currentTimeMillis(), child.getUUID(),
                child.getGameProfile().getName(), level.dimension().location().toString(),
                child.getX(), child.getY(), child.getZ());
        AABB near = new AABB(spot).inflate(24);
        java.util.Set<UUID> before = new java.util.HashSet<>();
        for (Mob m : level.getEntitiesOfClass(Mob.class, near)) {
            before.add(m.getUUID());
        }
        Mob[] made = new Mob[1];
        boolean[] cued = new boolean[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            if (made[0] != null) {
                PetBehaviours.cued(made[0], false);
                made[0].discard();
            }
            WishOrbs.drop(w.id());
            Reveals.cut(w.id());
            MockPlayerNetwork.remove(child);
        });
        com.moddingfromamod.wish.ServedFanfare.stageNext(child.getUUID(), spot, false);
        com.moddingfromamod.wish.WishExecutor.submit(child, w,
                new com.moddingfromamod.wish.CommandPlan(List.of("wishmob spawn pet_dragon"), "Here it comes!", 1));
        helper.onEachTick(() -> {
            // the creature he sees: the rig's carrier, which replaced the wish mob the command spawned
            if (made[0] == null || made[0].isRemoved()) {
                made[0] = null;
                for (Mob m : level.getEntitiesOfClass(Mob.class, near, m -> !before.contains(m.getUUID())
                        && Fx.has(m, com.moddingfromamod.vanilla.DisplayRig.RIG_TAG))) {
                    made[0] = m;
                }
            }
            cued[0] |= made[0] != null && PetBehaviours.cuedNow(made[0]);
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(made[0] != null, Component.literal("no pet dragon appeared"));
            helper.assertTrue(Boolean.TRUE.equals(PetBehaviours.of(made[0]).friendly()),
                    Component.literal("the pet dragon is not friendly: " + PetBehaviours.of(made[0])));
            helper.assertTrue(cued[0], Component.literal("the pet dragon never came to him with hearts after its arrival"));
        }, null);
    }

    /**
     * A served wish (a watch button) whose plan summons a boss: the creature handoff starts first and its summon runs at
     * the climax; the warden joins the handoff already running, which becomes its entrance (no shard swirl lock): held
     * hidden, seen rising out of the ground, landing with its AI.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_served", timeoutTicks = 800)
    public static void aServedBossJoinsTheRunningHandoffAsItsEntrance(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcueservedboss");
        BlockPos here = helper.absolutePos(new BlockPos(1, 2, 1));
        child.connection.teleport(here.getX() + 0.5, here.getY(), here.getZ() + 0.5, 0f, 0f);
        BlockPos spot = helper.absolutePos(new BlockPos(5, 2, 5));
        com.moddingfromamod.wish.Wish w = com.moddingfromamod.wish.Wish.create("a warden",
                com.moddingfromamod.wish.WishSource.PRESET, System.currentTimeMillis(), child.getUUID(),
                child.getGameProfile().getName(), level.dimension().location().toString(),
                child.getX(), child.getY(), child.getZ());
        Mob[] warden = new Mob[1];
        boolean[] hidden = new boolean[1], rising = new boolean[1], landed = new boolean[1];
        double[] first = {Double.NaN}, lowest = {Double.MAX_VALUE};
        int before = Reveals.entrances();
        MockPlayerNetwork.afterTest(helper, () -> {
            if (warden[0] != null) {
                warden[0].discard();
            }
            WishOrbs.drop(w.id());
            Reveals.cut(w.id());
            MockPlayerNetwork.remove(child);
        });
        com.moddingfromamod.wish.ServedFanfare.stageNext(child.getUUID(), spot, false);
        com.moddingfromamod.wish.WishExecutor.submit(child, w,
                new com.moddingfromamod.wish.CommandPlan(List.of("summon minecraft:warden ~ ~ ~"), "Rise!", 1));
        helper.onEachTick(() -> {
            if (warden[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(spot).inflate(6))) {
                    if ("minecraft:warden".equals(Fx.typeId(m))) {
                        warden[0] = m;
                        first[0] = m.getY();
                    }
                }
            }
            Mob m = warden[0];
            if (m == null) {
                return;
            }
            boolean held = Fx.has(m, SummonWatch.HIDDEN_TAG);
            hidden[0] |= held && m.isInvisible();
            if (held && !m.isInvisible() && m.isNoAi()) {
                rising[0] = true;
                lowest[0] = Math.min(lowest[0], m.getY());
            }
            landed[0] |= rising[0] && !held && !m.isNoAi();
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(warden[0] != null, Component.literal("no warden yet"));
            helper.assertTrue(landed[0], Component.literal("waiting for the warden to land: hidden " + hidden[0]
                    + ", rising " + rising[0]));
            helper.assertTrue(Reveals.entrances() > before, Component.literal("no entrance was played"));
            helper.assertTrue(hidden[0], Component.literal("the served warden was never held hidden"));
            helper.assertTrue(lowest[0] < first[0] - 1.5, Component.literal("it did not rise out of the ground: lowest "
                    + lowest[0] + ", stands at " + first[0]));
            helper.assertTrue(Math.abs(warden[0].getY() - first[0]) < 1.0 && !warden[0].isInvulnerable(),
                    Component.literal("it did not land on its spot as it was"));
        }, null);
    }

    // ---- #3065's callers: a wished creature landing heavily ----------------------------------------------------

    /**
     * A big creature a wish brought in lands with the shared ring; the same creature with no wish behind it (the
     * control, a wild one) does not.
     */
    @GameTest(template = "empty_test", batch = BATCH + "_landing", timeoutTicks = 400)
    public static void aBigWishedCreatureLandsWithTheRingAndAWildOneDoesNot(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        int y = floor(helper) + 1;
        BlockPos spot = helper.absolutePos(new BlockPos(4, y, 4));
        AABB box = new AABB(spot).inflate(12);
        Mob[] golems = new Mob[2];
        MockPlayerNetwork.afterTest(helper, () -> {
            for (Mob m : golems) {
                if (m != null) {
                    m.discard();
                }
            }
        });
        java.util.function.Supplier<Mob> giant = () -> {
            Mob g = EntityType.IRON_GOLEM.create(level, EntitySpawnReason.COMMAND);
            g.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.SCALE).setBaseValue(2.0);
            g.snapTo(spot.getX() + 0.5, spot.getY() + 7, spot.getZ() + 0.5, 0f, 0f);
            return g;
        };
        // the control: a wild giant golem, dropped first
        golems[0] = giant.get();
        level.addFreshEntity(golems[0]);
        int[] phase = {0};
        boolean[] wildRang = new boolean[1], wishedRang = new boolean[1];
        helper.onEachTick(() -> {
            boolean ring = !level.getEntitiesOfClass(Display.BlockDisplay.class, box,
                    d -> Fx.has(d, Fx.TAG + "_ring")).isEmpty();
            if (phase[0] == 0) {
                wildRang[0] |= ring;
                if (golems[0].onGround() && golems[0].tickCount > 40) {
                    golems[0].discard();
                    phase[0] = 1;
                }
            } else if (phase[0] == 1 && !ring) {
                // then a wished one: brought in by a wish's own spawn scope, as a wish's summon is
                golems[1] = giant.get();
                com.moddingfromamod.mob.SpawnScope.during(TestIds.id("gt-ring-landing-"),
                        com.moddingfromamod.item.delivery.DeliveryPlan.Kind.BEHAVIOUR, () -> level.addFreshEntity(golems[1]));
                phase[0] = 2;
            } else if (phase[0] == 2) {
                wishedRang[0] |= ring;
            }
        });
        helper.succeedWhen(() -> {
            helper.assertTrue(phase[0] == 2, Component.literal("waiting for the wild golem to land"));
            helper.assertTrue(!wildRang[0], Component.literal("a wild creature's landing rang the wish's ring"));
            helper.assertTrue(wishedRang[0], Component.literal("the wished giant golem landed with no ring"));
        });
    }

    private static CompletableFuture<BuilderMake.Result> make(MinecraftServer server, ServerPlayer child, BuilderSpec spec) {
        CompletableFuture<BuilderMake.Result> r = new CompletableFuture<>();
        server.execute(() -> BuilderMake.run(server, BuilderMake.Who.of(child), spec, null, protocol(), false, false, null)
                .whenComplete((res, err) -> {
                    if (err != null) {
                        r.completeExceptionally(err);
                    } else {
                        r.complete(res);
                    }
                }));
        return r;
    }

    private static volatile com.moddingfromamod.agent.McpProtocol protocol;

    private static com.moddingfromamod.agent.McpProtocol protocol() {
        if (protocol == null) {
            synchronized (WishCuesGameTest.class) {
                if (protocol == null) {
                    protocol = new com.moddingfromamod.agent.McpProtocol(com.moddingfromamod.agent.WishAgent.buildTools(),
                            new com.moddingfromamod.agent.McpSessions());
                }
            }
        }
        return protocol;
    }

    // ---- #3063: a boss's entrance -----------------------------------------------------------------------------------

    /**
     * A Builder make of a giant iron golem (size Giant: big by its own box, not by its kind): it is hidden as it
     * arrives, then rises out of the ground (seen visible, still held, under where it will stand), and lands where it
     * was summoned with its AI back; the landing's shockwave ring draws pieces of the ground; nothing is left after.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = REVEAL_TIMEOUT)
    public static void aBigCreatureRisesOutOfTheGroundAndLandsWithTheRing(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        RevealStart.stageStranger(helper, "gtwishcuebossx");
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcueboss");
        BlockPos at = helper.absolutePos(new BlockPos(1, floor(helper) + 1, 1));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        String name = "Big" + TestIds.id("").replaceAll("[^0-9a-zA-Z]", "");
        Mob[] golem = new Mob[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(at).inflate(40),
                    m -> m.getCustomName() != null && name.equals(m.getCustomName().getString()))) {
                m.discard();
            }
        });
        int entrancesBefore = Reveals.entrances();
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"creature\",\"from\":"
                + "\"mob:minecraft:iron_golem\",\"name\":\"" + name + "\",\"opts\":{\"mobsize\":\"7\"}}").getAsJsonObject());
        CompletableFuture<BuilderMake.Result> made = make(level.getServer(), child, spec);
        RevealStart reveal = RevealStart.of(helper, child, made);
        boolean[] hidden = new boolean[1], rising = new boolean[1], landed = new boolean[1], ring = new boolean[1];
        double[] lowest = {Double.MAX_VALUE}, first = {Double.NaN};
        String[] wishTag = {null};
        helper.onEachTick(() -> {
            if (golem[0] == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, new AABB(at).inflate(24),
                        m -> m.getCustomName() != null && name.equals(m.getCustomName().getString()))) {
                    golem[0] = m;
                    first[0] = m.getY();
                }
            }
            Mob g = golem[0];
            reveal.tick(g, hidden[0] || Reveals.entrances() > entrancesBefore
                    || g != null && Fx.has(g, SummonWatch.HIDDEN_TAG) && g.isInvisible());
            if (g == null) {
                return;
            }
            boolean held = Fx.has(g, SummonWatch.HIDDEN_TAG);
            hidden[0] |= held && g.isInvisible();
            if (held && !g.isInvisible() && g.isNoAi()) {
                rising[0] = true;
                lowest[0] = Math.min(lowest[0], g.getY());
            }
            if (rising[0] && !held && !g.isNoAi()) {
                landed[0] = true;
            }
            // the landing's ring: pieces of the ground under it, block displays of the reveal
            if (rising[0]) {
                for (Display.BlockDisplay d : level.getEntitiesOfClass(Display.BlockDisplay.class,
                        new AABB(g.blockPosition()).inflate(24), d -> Fx.has(d, Fx.TAG))) {
                    var s = Fx.shownState(d);
                    if (s != null && !s.getBlock().getDescriptionId().contains("deepslate_tiles") && landed[0]) {
                        ring[0] = true;
                        for (String t : d.getTags()) {
                            if (t.startsWith(Fx.TAG + "_") && !t.equals(Fx.GLYPH)) {
                                wishTag[0] = t;
                            }
                        }
                    }
                }
            }
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            if (reveal.failedFast()) {
                return;
            }
            helper.assertTrue(made.isDone() && !made.isCompletedExceptionally(), Component.literal("still making"));
            helper.assertTrue(golem[0] != null, Component.literal("no golem named " + name + ": " + made.join()));
            helper.assertTrue(Reveals.entrances() > entrancesBefore, Component.literal("no entrance was played: " + made.join()
                    + " golem at " + golem[0].position() + " box " + java.util.Arrays.toString(Fx.size(golem[0]))
                    + " big " + Handoffs.Entrance.big(golem[0]) + " tags " + golem[0].getTags()));
            helper.assertTrue(hidden[0], Component.literal("the golem was never held hidden before its entrance"));
            helper.assertTrue(rising[0], Component.literal("the golem was never seen rising"));
            helper.assertTrue(lowest[0] < first[0] - 1.5, Component.literal("the golem did not rise out of the ground: lowest "
                    + String.format("%.1f", lowest[0]) + ", it stands at " + String.format("%.1f", first[0])));
            helper.assertTrue(landed[0], Component.literal("the golem never landed and took over"));
            helper.assertTrue(Math.abs(golem[0].getY() - first[0]) < 1.0, Component.literal("it landed away from its spot: "
                    + String.format("%.1f", golem[0].getY()) + " vs " + String.format("%.1f", first[0])));
            helper.assertTrue(!golem[0].isInvisible() && !golem[0].isNoAi() && !golem[0].isInvulnerable(),
                    Component.literal("the golem did not take over as it was"));
            helper.assertTrue(ring[0], Component.literal("the landing drew no shockwave ring"));
            helper.assertTrue(wishTag[0] == null || Fx.count(level, wishTag[0]) == 0,
                    Component.literal("the entrance left displays behind"));
        }, reveal::passed);
    }

    // ---- #3065: the shared ring -------------------------------------------------------------------------------------

    /**
     * The ring any caller can start ({@link ShockRing#at}): pieces of the ground it stands on fly and sink, a second ring
     * a block away within a few ticks joins the first, and in a second nothing is left.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void theSharedRingThrowsTheGroundMergesAndLeavesNothing(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos spot = helper.absolutePos(new BlockPos(4, floor(helper) + 1, 4));
        net.minecraft.world.level.block.state.BlockState under = level.getBlockState(spot.below());
        double x = spot.getX() + 0.5, y = spot.getY(), z = spot.getZ() + 0.5;
        helper.assertTrue(ShockRing.at(level, x, y + 0.6, z, 6, PillarPalette.CYAN, null),
                Component.literal("the ring did not start"));
        helper.assertTrue(!ShockRing.at(level, x + 1, y, z, 3, null, null),
                Component.literal("a second ring a block away in the same tick did not join the first"));
        AABB box = new AABB(spot).inflate(8);
        int[] peak = {0};
        boolean[] ground = new boolean[1];
        helper.onEachTick(() -> {
            int n = 0;
            for (Display.BlockDisplay d : level.getEntitiesOfClass(Display.BlockDisplay.class, box,
                    d -> Fx.has(d, Fx.TAG + "_ring"))) {
                n++;
                var s = Fx.shownState(d);
                ground[0] |= s != null && s.getBlock() == under.getBlock();
            }
            peak[0] = Math.max(peak[0], n);
        });
        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(peak[0] > 0, Component.literal("no pieces yet")))
                .thenWaitUntil(() -> helper.assertTrue(level.getEntitiesOfClass(Display.BlockDisplay.class, box,
                        d -> Fx.has(d, Fx.TAG + "_ring")).isEmpty(), Component.literal("the ring's pieces are still there")))
                .thenExecute(() -> {
                    helper.assertTrue(peak[0] == RingPlan.Size.MEDIUM.pieces, Component.literal("a radius-6 ring drew "
                            + peak[0] + " pieces, not " + RingPlan.Size.MEDIUM.pieces));
                    helper.assertTrue(ground[0], Component.literal("the pieces are not the ground it stands on ("
                            + under + ")"));
                })
                .thenSucceed();
    }

    // ---- #3064: the item glint and its name ---------------------------------------------------------------------

    /**
     * A Builder make of a named item ("Zappy", a lightning sword): the real give under the pillar is popped by the item
     * handoff, the star flashes on it (two bars facing the viewer) and his own title says ZAPPY!, in plain text.
     */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 12000)
    public static void aNamedItemGlintsAndShowsItsNameAsATitle(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcueitem");
        BlockPos at = helper.absolutePos(new BlockPos(2, floor(helper) + 1, 2));
        child.teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, child);
        BuilderSpec spec = BuilderSpec.read(JsonParser.parseString("{\"builder\":1,\"kind\":\"item\",\"from\":"
                + "\"preset:items/lightning_sword_lightning\",\"name\":\"Zappy\"}").getAsJsonObject());
        CompletableFuture<BuilderMake.Result> made = make(level.getServer(), child, spec);
        int[] stars = {0};
        boolean[] boxed = new boolean[1];
        helper.onEachTick(() -> {
            int n = 0;
            for (Display.TextDisplay d : level.getEntitiesOfClass(Display.TextDisplay.class, new AABB(at).inflate(16),
                    d -> Fx.has(d, Fx.TAG))) {
                var t = com.moddingfromamod.compat.EntityNbt.save(d);
                if ("center".equals(t.getStringOr("billboard", "")) && Fx.has(d, Fx.GLYPH)) {
                    n++;
                    // no box behind the star: a transparent background, no default one, no shadow
                    if (t.getIntOr("background", -1) != 0 || t.getBooleanOr("default_background", true)
                            || t.getBooleanOr("shadow", true) || t.getBooleanOr("see_through", true)) {
                        boxed[0] = true;
                    }
                }
            }
            stars[0] = Math.max(stars[0], n);
        });
        RealTimeOrTicks.succeedWhen(helper, () -> {
            helper.assertTrue(made.isDone() && !made.isCompletedExceptionally(), Component.literal("still making"));
            helper.assertTrue(stars[0] >= 2, Component.literal("the glint's star never flashed: " + stars[0] + " bars"));
            helper.assertTrue(!boxed[0], Component.literal("the star's text displays draw a background box"));
            String title = Titles.lastSent(child.getUUID());
            helper.assertTrue("ZAPPY!".equals(title), Component.literal("his title is not ZAPPY!: " + title));
        }, null);
    }

    /** A plain stack (64 arrows): the glint, and no title ("ARROW!" reads as a mistake). */
    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aPlainStackGlintsWithNoTitle(GameTestHelper helper) {
        if (!PillarLook.evolved()) {
            helper.succeed();
            return;
        }
        ServerLevel level = helper.getLevel();
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer child = MockPlayerNetwork.inLevel(helper, "gtwishcuearrows");
        BlockPos at = helper.absolutePos(new BlockPos(2, floor(helper) + 1, 2));
        UUID wish = UUID.randomUUID();
        MockPlayerNetwork.afterTest(helper, () -> {
            Reveals.cut(wish);
            WishOrbs.drop(wish);
            MockPlayerNetwork.remove(child);
        });
        WishOrbs.showForTest(level, wish, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 1, 1f, 0, PillarLook.Style.EVOLVED,
                PillarLook.Character.APPRENTICE, null, PillarPalette.CYAN);
        var arrows = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.ARROW, 64);
        helper.assertTrue(Reveals.given(wish, child.getUUID(), arrows), Component.literal("the give was not taken"));
        helper.assertTrue(Handoffs.ItemPop.titleName(arrows) == null, Component.literal("a stack got a title"));
        var named = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_SWORD);
        named.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Component.literal("Fireball Sword"));
        helper.assertTrue("Fireball Sword".equals(Handoffs.ItemPop.titleName(named)),
                Component.literal("a named sword's title: " + Handoffs.ItemPop.titleName(named)));
        helper.assertTrue(Handoffs.ItemPop.titleName(new net.minecraft.world.item.ItemStack(
                net.minecraft.world.item.Items.DIAMOND)) == null, Component.literal("one plain diamond got a title"));
        String before = Titles.lastSent(child.getUUID());
        int peak = 0;
        for (int t = 0; t <= PillarLook.ITEM_TICKS + 2; t++) {
            Reveals.tick(level.getServer());
            peak = Math.max(peak, Fx.count(level, Fx.wishTag(wish)));
        }
        helper.assertTrue(peak >= 3, Component.literal("the item and its star never showed: " + peak));
        helper.assertTrue(peak <= PillarLook.MAX_HANDOFF_DISPLAYS, Component.literal("over the budget: " + peak));
        helper.assertTrue(java.util.Objects.equals(before, Titles.lastSent(child.getUUID())),
                Component.literal("64 arrows got a title: " + Titles.lastSent(child.getUUID())));
        helper.assertTrue(Fx.count(level, Fx.wishTag(wish)) == 0, Component.literal("the item handoff left displays"));
        helper.succeed();
    }

    /**
     * <b>The reveal starts, or the verdict is final</b> (TESTING.md rule 8), for a test of a Builder or Apprentice
     * make's reveal (its arrival, its hearts, a boss's entrance).
     *
     * <p>Those reveals ride on the make's pillar: a make that skips the rise never raises it, so {@link SummonWatch}
     * never arms and no reveal plays. When that happened (a no-rise request was one global switch, and two overlapping
     * tests left it off), each reveal test polled to its full timeout, 2 to 3.7 minutes, and reported only its last
     * tick. This fails as soon as the make has finished and the reveal has still not started {@link #BOUND_MS} later,
     * naming whether his pillar showed, whether SummonWatch held his creature hidden, the rise his make was given, and
     * the make's result.
     *
     * <p>It also stages the stranger (rule 2), a PERMANENT control: another mock player of the test's own who asked
     * for no rise before the subject's make. A no-rise request is per player, so the subject keeps his rise; under the
     * old global his rise was gone, and this test went red every run on the rise his make was given (checked first:
     * without the rise the reveal only races the pillar, and a quiet server can still win that race).
     */
    /**
     * The make-reveal tests' timeout: measured locally they pass at tick 134 to 211 (1.5 to 2.3 s) when their class
     * runs alone, and at tick 732 (6.1 s) beside other classes' makes. 2400 ticks is over 3x the slowest; its wall-clock
     * floor is the 60 s cap, where 12000 ticks ran 2 to 3.7 minutes. A reveal that never starts fails long before
     * ({@link RevealStart#BOUND_MS}).
     */
    static final int REVEAL_TIMEOUT = 2400;

    static final class RevealStart {
        /**
         * From the make finishing to the reveal starting, at most, in real ms. Measured locally: with its class alone
         * the reveal started about 1 s into the make, before the make finished; beside other classes' makes it once
         * started 5 s after the make finished. 20 s is 4x that, against the 2 to 3.7 minutes a reveal that never
         * started used to poll.
         */
        static final long BOUND_MS = 20_000;

        private final GameTestHelper helper;
        private final ServerPlayer child;
        private final CompletableFuture<BuilderMake.Result> made;
        private final long riseMs;
        private final long startMs = System.currentTimeMillis();
        private volatile long madeAtMs = -1;
        private volatile long startedAtMs = -1;
        private final boolean byRuns;
        private boolean live;
        private boolean pillar;
        private boolean held;
        private boolean failed;

        private RevealStart(GameTestHelper helper, ServerPlayer child, CompletableFuture<BuilderMake.Result> made,
                            boolean byRuns) {
            this.helper = helper;
            this.child = child;
            this.made = made;
            this.byRuns = byRuns;
            this.riseMs = BuilderMake.riseMillisFor(child.getUUID());
            made.whenComplete((r, e) -> madeAtMs = System.currentTimeMillis());
        }

        /**
         * The stranger: a mock player of this test's own, registered for no rise, BEFORE the subject's make. Call it
         * after {@code clearStaleMocks}.
         */
        static ServerPlayer stageStranger(GameTestHelper helper, String name) {
            ServerPlayer stranger = MockPlayerNetwork.inLevel(helper, name);
            com.moddingfromamod.testing.NoRiseForTest.forPlayer(helper, stranger);
            return stranger;
        }

        /** Watch {@code made} (the subject's make, just started). */
        static RevealStart of(GameTestHelper helper, ServerPlayer child, CompletableFuture<BuilderMake.Result> made) {
            return new RevealStart(helper, child, made, false);
        }

        /**
         * Watch a make started on a path that hands back no result (an Apprentice pick pressed through the menus):
         * it counts as finished once his wish run, seen live, is live no more.
         */
        static RevealStart ofPick(GameTestHelper helper, ServerPlayer child) {
            return new RevealStart(helper, child, new CompletableFuture<>(), true);
        }

        /** Every tick: his pillar, whether {@code mob} (or null) is held hidden, and whether the reveal has started. */
        void tick(Entity mob, boolean started) {
            List<WishRun> runs = Marshal.global().liveFor(child.getUUID());
            for (WishRun r : runs) {
                pillar |= WishOrbs.shown(r.wishId());
            }
            if (byRuns) {
                if (!runs.isEmpty()) {
                    live = true;
                } else if (live && !made.isDone()) {
                    made.complete(null);
                }
            }
            held |= mob != null && SummonWatch.hidden(mob);
            if (started && startedAtMs < 0) {
                startedAtMs = System.currentTimeMillis();
                System.out.println("REVEAL-START " + helper.testInfo.id() + ": started at tick " + helper.getTick() + ", "
                        + (startedAtMs - startMs)
                        + " ms after the make began; the make " + (madeAtMs < 0 ? "still running"
                        : "finished " + (madeAtMs - startMs) + " ms after it began"));
            }
        }

        /** On success: what this run needed, in ticks and real ms (the numbers its timeout is set from). */
        void passed() {
            System.out.println("REVEAL-PASS " + helper.testInfo.id() + ": tick " + helper.getTick() + ", "
                    + (System.currentTimeMillis() - startMs) + " ms after the make began");
        }

        /**
         * True once the test has been failed: the make finished, and {@link #BOUND_MS} later the reveal had not
         * started. Call first in the {@code succeedWhen} check, and return when it is true.
         */
        boolean failedFast() {
            if (failed) {
                return true;
            }
            long own = FanfareTiming.makeRiseMillis(PillarLook.evolved());
            if (riseMs != own) {
                // The control's verdict, final at once: the stranger's no-rise request reached his make. Without the
                // rise his tools run at once, and whether his pillar is up before the summon (so SummonWatch arms and
                // the reveal plays) is a race that a busy server loses.
                failed = true;
                helper.testInfo.fail(com.moddingfromamod.testing.gt.GameTestCompat.assertion("his make was given a rise of "
                        + riseMs + " ms, not the pillar's own " + own + " ms: a no-rise request that is not his reached"
                        + " his make (he asked for none; the stranger did)"));
                return true;
            }
            long done = madeAtMs;
            if (startedAtMs >= 0 || done < 0 || System.currentTimeMillis() - done <= BOUND_MS) {
                return false;
            }
            failed = true;
            String result = made.isCompletedExceptionally() ? "threw"
                    : byRuns ? "(a pick's make hands back no result; its wish run ended)" : String.valueOf(made.join());
            helper.testInfo.fail(com.moddingfromamod.testing.gt.GameTestCompat.assertion("the reveal never started: "
                    + (System.currentTimeMillis() - done) + " ms after the make finished (bound " + BOUND_MS
                    + " ms); his pillar showed " + pillar + "; SummonWatch held his creature hidden " + held
                    + " (it arms only under a shown pillar); the rise his make was given " + riseMs
                    + " ms; the make took " + (done - startMs) + " ms and returned " + result));
            return true;
        }
    }

    /** Wait on the thing on the real clock, then run {@code then} once on success. */
    private static final class RealTimeOrTicks {
        static void succeedWhen(GameTestHelper helper, Runnable check, Runnable then) {
            com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
                check.run();
                if (then != null) {
                    then.run();
                }
            });
        }
    }

    private WishCuesGameTest() {
    }
}
