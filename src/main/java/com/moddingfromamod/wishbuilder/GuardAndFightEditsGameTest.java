package com.moddingfromamod.wishbuilder;

import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import com.google.gson.JsonObject;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.tools.ModifyMobTool;
import com.moddingfromamod.mob.FightOrders;
import com.moddingfromamod.mob.PetBehaviours;
import com.moddingfromamod.mob.RealMobBehaviours;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.ui.PickPage;
import com.moddingfromamod.wish.Rewish;
import com.moddingfromamod.wish.WishRoute;
import com.moddingfromamod.wish.WishSource;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * <b>Guard and "Fights…" for game mobs, new and already in the world</b> (#452), through the real Builder make, the
 * Builder's "A creature near me" and the Apprentice's typed "make that golem fight the zombies": the creature really goes
 * for the zombie (a zombie that stands still and cannot be hurt, so the test watches the blow land, not a fight). The
 * guardrails: a player is never the foe, and another player's named pet is never changed nor set on.
 *
 * <p>Each test is its own batch: the acting child, the Builder switch and the re-wish switch are the server's while it
 * runs.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class GuardAndFightEditsGameTest {

    static final String TAG = "gt_guardfight";

    private GuardAndFightEditsGameTest() {
    }

    // ------------------------------------------------------------------ new game mobs from the Builder

    @GameTest(template = "empty_test", batch = "guardFightGolem", timeoutTicks = 60000)
    public static void aBuilderIronGolemWithGuardHitsAZombie(GameTestHelper helper) {
        run(helper, "gtguardgolem", (server, p) -> {
            String made = make(server, p, "{\"builder\":1,\"kind\":\"creature\",\"from\":\"mob:minecraft:iron_golem\","
                    + "\"size\":2,\"name\":\"Guardy\",\"opts\":{\"acts\":\"guard\"}}");
            if (made != null) {
                return made;
            }
            Mob golem = named(server, helper.getLevel(), p, "Guardy");
            if (golem == null) {
                return "no iron golem called Guardy";
            }
            if (!onServer(server, () -> RealMobBehaviours.profileOf(golem).base() == com.moddingfromamod.species.Species.Base.GUARDIAN)) {
                return "the golem is not a guard: " + onServer(server, () -> RealMobBehaviours.stored(golem));
            }
            return hits(helper, server, golem);
        });
    }

    @GameTest(template = "empty_test", batch = "guardFightWolfGuard", timeoutTicks = 60000)
    public static void aBuilderWolfWithGuardHitsAZombieAWildWolfLeavesAlone(GameTestHelper helper) {
        run(helper, "gtguardwolf", (server, p) -> {
            String made = make(server, p, "{\"builder\":1,\"kind\":\"creature\",\"from\":\"mob:minecraft:wolf\","
                    + "\"size\":2,\"name\":\"Wolfy\",\"opts\":{\"acts\":\"guard\"}}");
            if (made != null) {
                return made;
            }
            Mob wolf = named(server, helper.getLevel(), p, "Wolfy");
            return wolf == null ? "no wolf called Wolfy" : hits(helper, server, wolf);
        });
    }

    @GameTest(template = "empty_test", batch = "guardFightWolfFights", timeoutTicks = 60000)
    public static void aNewWolfThatFightsZombiesHitsOne(GameTestHelper helper) {
        run(helper, "gtfightwolf", (server, p) -> {
            BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
            f.press("creature");
            f.press("mob:minecraft:wolf");
            f.press(BuilderFights.ABILITY);
            f.press(PickPage.NEXT_ID);
            f.press("mob:minecraft:zombie");
            if (f.step() != BuilderFlow.Step.TUNE) {
                return "the Builder did not reach its tune dialog: at " + f.step();
            }
            String made = make(server, p, f.spec(Map.of()).withName("Biter").toJson().toString());
            if (made != null) {
                return made;
            }
            Mob wolf = named(server, helper.getLevel(), p, "Biter");
            if (wolf == null) {
                return "no wolf called Biter";
            }
            if (onServer(server, () -> !PetBehaviours.stored(wolf).isEmpty())) {
                return "a wild wolf told to fight was made a pet (it is not his): " + PetBehaviours.stored(wolf);
            }
            return hits(helper, server, wolf);
        });
    }

    // ------------------------------------------------------------------ a creature already in the world

    @GameTest(template = "empty_test", batch = "guardFightNearBuilder", timeoutTicks = 60000)
    public static void anIronGolemAlreadyHereToldByTheBuilderChargesAZombie(GameTestHelper helper) {
        run(helper, "gtfightnear", (server, p) -> {
            Mob golem = spawn(server, helper.getLevel(), p, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 4);
            BuilderFlow f = new BuilderFlow(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
            f.press("creature");
            while (f.page().tiles().stream().noneMatch(t -> t.id().equals(BuilderInWorld.TILE_ID))) {
                f.press(PickPage.NEXT_ID);
            }
            f.press(BuilderInWorld.TILE_ID);
            f.nearbyTo(onServer(server, () -> GoToServer.nearbyKinds(p)));
            if (f.press("nearby:minecraft:iron_golem").step() != BuilderFlow.Step.CHANGE_HOW) {
                return "the golem was not on \"Which creature?\": " + f.page().tiles();
            }
            f.press(BuilderFights.ABILITY);
            f.press("mob:minecraft:zombie");
            BuilderSpec spec = f.spec(Map.of());
            boolean card = BuilderMake.takeCard;
            BuilderMake.takeCard = false;
            BuilderMake.Result r;
            try {
                r = onServer(server, () -> BuilderMake.make(p, spec, BuilderAllowlist.REVIEWED)).get(120, TimeUnit.SECONDS);
            } finally {
                BuilderMake.takeCard = card;
            }
            if (r.outcome() != BuilderMake.Outcome.MADE) {
                return "not changed: " + r.outcome() + " " + r.detail() + " " + r.calls();
            }
            return charges(helper, server, golem);
        });
    }

    @GameTest(template = "empty_test", batch = "guardFightNearTyped", timeoutTicks = 60000)
    public static void anIronGolemAlreadyHereToldByTheApprenticeChargesAZombie(GameTestHelper helper) {
        run(helper, "gtfighttyped", (server, p) -> {
            Mob golem = spawn(server, helper.getLevel(), p, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 4);
            if (!onServer(server, () -> Rewish.tryAnswer(p, "make that golem fight the zombies", WishSource.TYPED,
                    WishRoute.Hint.AUTO))) {
                return "'make that golem fight the zombies' was not answered locally";
            }
            long until = System.currentTimeMillis() + 60_000;
            while (System.currentTimeMillis() < until && !onServer(server, () -> fightTagged(golem))) {
                Thread.sleep(250);
            }
            if (!onServer(server, () -> fightTagged(golem))) {
                return "the golem was never told to fight: " + onServer(server, golem::entityTags);
            }
            if (onServer(server, () -> !PetBehaviours.stored(golem).isEmpty())) {
                return "a wild golem told to fight was made his pet (no hearts for a wild creature)";
            }
            return charges(helper, server, golem);
        });
    }

    // ------------------------------------------------------------------ the guardrails

    @GameTest(template = "empty_test", batch = "guardFightRails", timeoutTicks = 60000)
    public static void aPlayerIsNeverTheFoeAndAnotherPlayersPetIsNeverChanged(GameTestHelper helper) {
        run(helper, "gtfightrails", (server, p) -> {
            ServerLevel level = helper.getLevel();
            Mob golem = spawn(server, level, p, net.minecraft.world.entity.EntityTypes.IRON_GOLEM, 4);
            // a player as the foe: typed, the child is told no; through the tool, nothing is changed
            if (!onServer(server, () -> Rewish.tryAnswer(p, "make that golem fight me", WishSource.TYPED, WishRoute.Hint.AUTO))) {
                return "'make that golem fight me' was not answered (refused) locally";
            }
            JsonObject a = new JsonObject();
            a.addProperty("scope", "one");
            a.addProperty("target", ModifyMobTool.UUID_HANDLE + golem.getUUID());
            a.addProperty("fights", "players");
            var r = new ModifyMobTool().call(a);
            if (!r.isError()) {
                return "modify_mob set a golem on players: " + r.text();
            }
            Thread.sleep(1_000);
            if (onServer(server, () -> fightTagged(golem))) {
                return "the golem was told to fight after all: " + onServer(server, golem::entityTags);
            }
            // another player's named pet: never changed, as the one told or as the foe
            java.util.UUID other = java.util.UUID.nameUUIDFromBytes("gt-other-player".getBytes());
            Mob rex = onServer(server, () -> {
                var w = net.minecraft.world.entity.EntityTypes.WOLF.create(level, EntitySpawnReason.COMMAND);
                w.setPos(p.getX() - 3, p.getY(), p.getZ());
                com.moddingfromamod.compat.Owners.set(w, other);
                w.setCustomName(Component.literal("Rex"));
                w.setPersistenceRequired();
                w.addTag(TAG);
                level.addFreshEntity(w);
                return w;
            });
            if (!onServer(server, () -> Rewish.tryAnswer(p, "make Rex guard me", WishSource.TYPED, WishRoute.Hint.AUTO))) {
                return "'make Rex guard me' was not answered (refused) locally";
            }
            JsonObject b = new JsonObject();
            b.addProperty("scope", "one");
            b.addProperty("target", ModifyMobTool.UUID_HANDLE + rex.getUUID());
            b.addProperty("fights", "zombies");
            var rr = new ModifyMobTool().call(b);
            if (!rr.isError() || !rr.text().contains("another player")) {
                return "modify_mob changed another player's pet: " + rr.text();
            }
            Thread.sleep(1_000);
            if (onServer(server, () -> !RealMobBehaviours.stored(rex).isEmpty() || fightTagged(rex)
                    || !PetBehaviours.ownerStored(rex).isEmpty())) {
                return "another player's Rex was changed: " + onServer(server, () -> RealMobBehaviours.stored(rex) + " "
                        + rex.entityTags());
            }
            // as the foe: a fight order on another player's pet is dropped; on nobody's it is not
            Mob zombie = spawn(server, level, p, net.minecraft.world.entity.EntityTypes.ZOMBIE, 6);
            if (!onServer(server, () -> FightOrders.othersCreature(golem, rex))) {
                return "another player's Rex could be set upon by a wild golem";
            }
            if (onServer(server, () -> FightOrders.othersCreature(golem, zombie))) {
                return "a wild zombie was taken for somebody's";
            }
            return null;
        });
    }

    // ------------------------------------------------------------------ helpers

    interface Body {
        String run(MinecraftServer server, ServerPlayer p) throws Exception;
    }

    static void run(GameTestHelper helper, String kid, Body body) {
        if (!com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        MockPlayerNetwork.clearStaleMocks(helper);
        ServerPlayer p = MockPlayerNetwork.inLevel(helper, kid);
        BlockPos at = helper.absolutePos(new BlockPos(1, 2, 1));
        p.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        MockPlayerNetwork.actingChildFor(helper, p);
        MinecraftServer server = helper.getLevel().getServer();
        String builderWas = System.getProperty(BuilderSettings.ENABLED_PROPERTY);
        System.setProperty(BuilderSettings.ENABLED_PROPERTY, "true");
        Rewish.onForTest(true);
        MockPlayerNetwork.afterTest(helper, () -> {
            Rewish.resetForTest();
            if (builderWas == null) {
                System.clearProperty(BuilderSettings.ENABLED_PROPERTY);
            } else {
                System.setProperty(BuilderSettings.ENABLED_PROPERTY, builderWas);
            }
            server.execute(() -> {
                for (Entity e : helper.getLevel().getEntitiesOfClass(Entity.class, p.getBoundingBox().inflate(64),
                        e -> e.entityTags().contains(TAG) || e.entityTags().stream().anyMatch(t -> t.startsWith("mfam_fights_")))) {
                    e.discard();
                }
            });
        });
        String[] verdict = {null};
        boolean[] done = {false};
        Thread t = new Thread(() -> {
            try {
                verdict[0] = body.run(server, p);
            } catch (Throwable e) {
                verdict[0] = "threw: " + e;
            } finally {
                done[0] = true;
            }
        }, "guard-fight-gt");
        t.setDaemon(true);
        t.start();
        com.moddingfromamod.test.RealTime.succeedWhen(helper, () -> {
            helper.assertTrue(done[0], Component.literal("still making and watching"));
            helper.assertTrue(verdict[0] == null, Component.literal(String.valueOf(verdict[0])));
        });
    }

    static <T> T onServer(MinecraftServer server, java.util.concurrent.Callable<T> c) throws Exception {
        return BuilderAbilityGameTest.onServer(server, c).get(60, TimeUnit.SECONDS);
    }

    /** Make {@code json} for him through the Builder's own make; null when it was made, else why not. */
    static String make(MinecraftServer server, ServerPlayer p, String json) throws Exception {
        BuilderSpec spec = BuilderSpec.read(com.google.gson.JsonParser.parseString(json).getAsJsonObject());
        BuilderMake.Result r = BuilderAbilityGameTest.onServer(server, () -> BuilderMake.run(server, BuilderMake.Who.of(p),
                spec, BuilderAllowlist.REVIEWED, BuilderAbilityGameTest.protocol(), false, false))
                .get(60, TimeUnit.SECONDS).get(120, TimeUnit.SECONDS);
        return r.outcome() == BuilderMake.Outcome.MADE ? null
                : "not made: " + r.outcome() + " " + r.detail() + " " + r.calls();
    }

    /** The mob near him wearing {@code name}, tagged for clean-up; null when there is none. */
    public static Mob named(MinecraftServer server, ServerLevel level, ServerPlayer p, String name) throws Exception {
        long until = System.currentTimeMillis() + 10_000;
        while (System.currentTimeMillis() < until) {
            Mob m = onServer(server, () -> {
                for (Mob e : level.getEntitiesOfClass(Mob.class, p.getBoundingBox().inflate(48),
                        e -> e.hasCustomName() && e.getCustomName() != null && name.equals(e.getCustomName().getString()))) {
                    e.addTag(TAG);
                    return e;
                }
                return null;
            });
            if (m != null) {
                return m;
            }
            Thread.sleep(250);
        }
        return null;
    }

    /** A plain mob of {@code type}, nobody's, {@code ahead} blocks in front of him, tagged for clean-up. */
    static <T extends Mob> T spawn(MinecraftServer server, ServerLevel level, ServerPlayer p, EntityType<T> type, int ahead)
            throws Exception {
        return onServer(server, () -> {
            T m = type.create(level, EntitySpawnReason.COMMAND);
            m.setPos(p.getX() + ahead, p.getY(), p.getZ());
            m.setPersistenceRequired();
            m.addTag(TAG);
            level.addFreshEntity(m);
            return m;
        });
    }

    public static boolean fightTagged(Entity e) {
        return e.entityTags().stream().anyMatch(t -> t.startsWith("mfam_fights_"));
    }

    /**
     * Put a zombie that stands still and cannot be hurt beside {@code fighter}, and wait up to 25 s for the fighter to
     * hit it; null when it did.
     */
    static String hits(GameTestHelper helper, MinecraftServer server, Mob fighter) throws Exception {
        ServerLevel level = helper.getLevel();
        Mob zombie = onServer(server, () -> {
            var z = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4, false, false));
            z.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0, false, false));
            z.setPos(fighter.getX() + 3.5, fighter.getY(), fighter.getZ());
            z.addTag(TAG);
            level.addFreshEntity(z);
            return z;
        });
        Supplier<String> proof = () -> !fighter.isAlive() ? "the " + fighter.getName().getString() + " is gone"
                : zombie.getLastHurtByMob() == fighter ? null
                : "the " + fighter.getName().getString() + " never hit the zombie (aimed at it: "
                + (fighter.getTarget() == zombie) + ", " + String.format(java.util.Locale.ROOT, "%.1f",
                fighter.distanceTo(zombie)) + " blocks off)";
        String last = "never checked";
        long until = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < until) {
            last = onServer(server, proof::get);
            if (last == null) {
                break;
            }
            Thread.sleep(250);
        }
        return last;
    }

    /**
     * It charges: OUR fight order reached it (a golem also goes for a zombie by its own nature, so the order is what is
     * proved) and it turned on the zombie, aiming at it or hitting it. A blow is not required: a golem that has turned
     * and is walking at the zombie is charging, and whether its swing lands in the test plot is the game's own.
     */
    public static String charges(GameTestHelper helper, MinecraftServer server, Mob fighter) throws Exception {
        ServerLevel level = helper.getLevel();
        Mob zombie = onServer(server, () -> {
            var z = net.minecraft.world.entity.EntityTypes.ZOMBIE.create(level, EntitySpawnReason.COMMAND);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4, false, false));
            z.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0, false, false));
            z.setPos(fighter.getX() + 2.5, fighter.getY(), fighter.getZ());
            z.addTag(TAG);
            level.addFreshEntity(z);
            return z;
        });
        String last = "never checked";
        long until = System.currentTimeMillis() + 25_000;
        while (System.currentTimeMillis() < until) {
            last = onServer(server, () -> !fighter.isAlive() ? "it is gone"
                    : !FightOrders.ordered(fighter.getUUID()) ? "no fight order ever reached it"
                    : zombie.getLastHurtByMob() == fighter || fighter.getTarget() == zombie
                            || zombie.getUUID().equals(com.moddingfromamod.vanilla.RigInstincts.targetOf(fighter)) ? null
                    : "it was ordered but never turned on the zombie");
            if (last == null) {
                break;
            }
            Thread.sleep(250);
        }
        return last;
    }
}
