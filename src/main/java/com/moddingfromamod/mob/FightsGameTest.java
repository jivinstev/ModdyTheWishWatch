package com.moddingfromamod.mob;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.ApplyEffectTool;
import com.moddingfromamod.datapack.EffectCatalogue;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.monster.piglin.Piglin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Does a creature told to fight really go for its foe, and keep going?</b> The "fights" ability's matrix (#445),
 * for the vanilla fighters: goal-based (zombie, skeleton, iron golem, wolf, snow golem) and brain-based (piglin,
 * warden). Each is told, through the real template's own commands every tick, to fight a pig: a creature none of them
 * goes for by itself, so a hunt can only be the order's. Passing means it aimed at the pig, attacked it (a hit, or for
 * an archer a shot), and was still attacking it twenty seconds (400 ticks) after its first attack.
 *
 * <p>The pig cannot be hurt (it has no AI and full resistance) so the fight lasts; only its {@code lastHurtByMob} is
 * read. The other mods' bosses are the same matrix on 26.2, with those mods loaded.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class FightsGameTest {

    /** How long it must keep going after its first hit: twenty seconds. */
    static final int KEEP_GOING = 400;

    /**
     * How far off the matrix's foe may be and still be ordered at: the template's own default (catalogue RANGE).
     * #455: it was 8 against a foe 7.1 blocks off, so a fighter that strolls (a snow golem wanders) could step past
     * 8 blocks and never be ordered at all. The range is the order's reach, not what the matrix tests.
     */
    public static final int MATRIX_RANGE = 32;

    private FightsGameTest() {
    }

    // ---- the matrix ------------------------------------------------------------------------------------------------

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aZombieToldToFightGoesForItsFoe(GameTestHelper helper) {
        matrix(helper, EntityType.ZOMBIE, m -> m.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET)));
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aSkeletonToldToFightGoesForItsFoe(GameTestHelper helper) {
        matrix(helper, EntityType.SKELETON, m -> {
            m.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.LEATHER_HELMET));
            m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.BOW));
        });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void anIronGolemToldToFightGoesForItsFoe(GameTestHelper helper) {
        matrix(helper, EntityType.IRON_GOLEM, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aWolfToldToFightGoesForItsFoe(GameTestHelper helper) {
        matrix(helper, EntityType.WOLF, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aSnowGolemToldToFightGoesForItsFoe(GameTestHelper helper) {
        // no HurtByTargetGoal at all: only the hook's setTarget can aim it
        matrix(helper, EntityType.SNOW_GOLEM, m -> { });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aPiglinToldToFightGoesForItsFoe(GameTestHelper helper) {
        matrix(helper, EntityType.PIGLIN, m -> {
            ((Piglin) m).setImmuneToZombification(true);
            m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.GOLDEN_SWORD));
        });
    }

    @GameTest(template = "empty_test", timeoutTicks = 1400)
    public static void aWardenToldToFightGoesForItsFoe(GameTestHelper helper) {
        // what its spawn gives a summoned warden (Warden.finalizeSpawn): it does not dig straight back down
        matrix(helper, EntityType.WARDEN, m -> m.getBrain().setMemoryWithExpiry(MemoryModuleType.DIG_COOLDOWN,
                net.minecraft.util.Unit.INSTANCE, 1200L));
    }

    /** A passive animal has no attack: the ability says so instead of promising a fight. */
    @GameTest(template = "empty_test", timeoutTicks = 100)
    public static void aCowCannotBeToldToFightAndTheWishSaysSo(GameTestHelper helper) {
        String tag = TestIds.id("gtfcow");
        Mob cow = helper.spawn(EntityType.COW, new BlockPos(2, 2, 2));
        cow.addTag(tag);
        cow.setPersistenceRequired();
        helper.assertFalse(Fighters.canAttack(cow), Component.literal("a cow was taken for a fighter"));
        helper.assertTrue(Fighters.canAttack(helper.spawn(EntityType.WOLF, new BlockPos(5, 2, 5))),
                Component.literal("a wolf was not taken for a fighter"));
        ToolResult r = new ApplyEffectTool().call(args(tag, "zombie", 6));
        helper.assertTrue(r.isError() && r.text().contains("cannot fight"),
                Component.literal("apply_effect did not say a cow cannot fight: " + r.text()));
        helper.succeed();
    }

    /**
     * #457: the Builder's menus offer Guard and "Fights…" by the KIND of mob, before one exists
     * ({@code BuilderFlow.canFight}, what every menu asks). A ranged attacker with no attack damage (a snow golem, a
     * llama, a trader llama) can fight; a villager (no attack of any kind) and a farm animal cannot.
     */
    @GameTest(template = "empty_test", timeoutTicks = 40)
    public static void aRangedKindIsOfferedFightingAndAGentleOneIsNot(GameTestHelper helper) {
        for (String id : List.of("minecraft:snow_golem", "minecraft:llama", "minecraft:trader_llama",
                "minecraft:skeleton", "minecraft:wolf")) {
            helper.assertTrue(com.moddingfromamod.wishbuilder.BuilderFlow.canFight(id),
                    Component.literal(id + " was not offered Guard or Fights… in the Builder's menus"));
        }
        for (String id : List.of("minecraft:villager", "minecraft:cow")) {
            helper.assertFalse(com.moddingfromamod.wishbuilder.BuilderFlow.canFight(id),
                    Component.literal(id + " was offered Guard or Fights…, but it has no attack"));
        }
        helper.succeed();
    }

    /** Never on a player, whatever the words. */
    @GameTest(template = "empty_test", timeoutTicks = 100)
    public static void aCreatureIsNeverToldToFightAPlayer(GameTestHelper helper) {
        String tag = TestIds.id("gtfwolfp");
        Mob wolf = helper.spawn(EntityType.WOLF, new BlockPos(2, 2, 2));
        wolf.addTag(tag);
        for (String who : List.of("me", "players")) {
            ToolResult r = new ApplyEffectTool().call(args(tag, who, 6));
            helper.assertTrue(r.isError() && r.text().contains("never set on a player"),
                    Component.literal("apply_effect let '" + who + "' be a foe: " + r.text()));
        }
        helper.succeed();
    }

    // ---- through the real ready-made path ---------------------------------------------------------------------------

    /**
     * <b>The whole path</b>: {@code apply_effect} (what the Magician calls after {@code describe_ready_made}, and what
     * a Builder make lowers to) builds the ready-made pack and loads it, and the loaded clock alone makes the wolf go
     * for one of his creatures, named by its id.
     */
    @GameTest(template = "empty_test", timeoutTicks = 1200)
    public static void theReadyMadeMakesAWolfGoForHisCreature(GameTestHelper helper) {
        if (!com.moddingfromamod.datapack.CbScriptCompiler.canBuildReadyMades()) {
            helper.succeed();
            return;
        }
        String tag = TestIds.id("gtfwolf");
        String species = TestIds.id("gtfoe");
        Mob wolf = fighter(helper, EntityType.WOLF, tag, m -> { });
        LivingEntity pig = foe(helper, com.moddingfromamod.entity.WishMobTags.forSpecies(species));
        ToolResult r = new ApplyEffectTool().call(args(tag, species, acrossThePlot(helper, MATRIX_RANGE)));
        helper.assertTrue(!r.isError(), Component.literal("apply_effect refused fights: " + r.text()));
        watch(helper, wolf, pig);
    }

    // ---- the parts -----------------------------------------------------------------------------------------------

    public interface Setup {
        void apply(Mob m);
    }

    static JsonObject args(String tag, String fights, int range) {
        JsonObject o = new JsonObject();
        o.addProperty("effect", "fights");
        o.addProperty("tag", tag);
        JsonObject p = new JsonObject();
        p.addProperty("FIGHTS", fights);
        p.addProperty("RANGE", String.valueOf(range));
        o.add("params", p);
        return o;
    }

    /** One fighter of the matrix against a pig, ordered by the template's own commands every tick. */
    static void matrix(GameTestHelper helper, EntityType<? extends Mob> type, Setup setup) {
        String tag = TestIds.id("gtfight");
        String foeTag = TestIds.id("gtfoe");
        Mob fighter = fighter(helper, type, tag, setup);
        LivingEntity pig = foe(helper, foeTag);
        List<String> clock = clockLines(tag, ",tag=" + foeTag, MATRIX_RANGE);
        run(helper, List.of("scoreboard objectives add mfam_fightt dummy"));
        helper.onEachTick(() -> run(helper, clock));
        watch(helper, fighter, pig);
    }

    /** The fighter, kept alive for the whole fight: no despawning, no burning, no turning. */
    public static Mob fighter(GameTestHelper helper, EntityType<? extends Mob> type, String tag, Setup setup) {
        Mob m = helper.spawn(type, new BlockPos(1, 1, 1));
        m.addTag(tag);
        m.setPersistenceRequired();
        m.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, -1, 0, false, false));
        m.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4, false, false));
        setup.apply(m);
        return m;
    }

    /** The foe: a pig with no AI that cannot be hurt, so the fight lasts and only who hit it is read. */
    public static LivingEntity foe(GameTestHelper helper, String tag) {
        // on the ground (y 1 is the floor's top here): with no AI it never falls, and a pig hanging a block up is out
        // of a wolf's reach
        Mob pig = helper.spawn(EntityType.PIG, new BlockPos(6, 1, 6));
        pig.addTag(tag);
        pig.setNoAi(true);
        pig.setPersistenceRequired();
        pig.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1000);
        pig.setHealth(1000);
        pig.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, -1, 4, false, false));
        return pig;
    }

    /**
     * {@code range}, once it is known to reach from any corner of this plot to any other. The fighter wanders until its
     * first order, up to two seconds in: with the foe 7.1 blocks off, a range of 8 lost a wolf that had wandered one block
     * away ("8.2 blocks off, an order reached it false"), and it was never told to fight.
     */
    public static int acrossThePlot(GameTestHelper helper, int range) {
        var b = helper.getBounds();
        double corner = Math.sqrt(b.getXsize() * b.getXsize() + b.getYsize() * b.getYsize() + b.getZsize() * b.getZsize());
        helper.assertTrue(range >= corner, Component.literal("an order to " + range + " blocks does not reach across this "
                + "plot (" + Math.round(corner) + "): a fighter that wandered off would never get it"));
        return range;
    }

    /** The template's clock lines, rendered by the real catalogue for this fighter and these foes. */
    public static List<String> clockLines(String tag, String foes, int range) {
        Map<String, String> a = new LinkedHashMap<>();
        a.put("TAG", tag);
        a.put("RANGE", String.valueOf(range));
        a.put("FOES", foes + ",tag=!" + CreatureMatch.PROXY_TAG);
        String src = EffectCatalogue.load().render("fights", a);
        List<String> out = new ArrayList<>();
        boolean in = false;
        for (String l : src.lines().map(String::strip).toList()) {
            if (l.equals("clock tick")) {
                in = true;
            } else if (l.equals("end")) {
                in = false;
            } else if (in && l.startsWith("/")) {
                out.add(l.substring(1));
            }
        }
        return out;
    }

    public static void run(GameTestHelper helper, List<String> commands) {
        ServerLevel level = helper.getLevel();
        CommandSourceStack source = level.getServer().createCommandSourceStack().withLevel(level)
                .withSuppressedOutput().withPermission(2).withPosition(Vec3.atCenterOf(helper.absolutePos(BlockPos.ZERO)));
        for (String c : commands) {
            level.getServer().getCommands().performPrefixedCommand(source, c);
        }
    }

    /** Whom it is going for: its target, or its brain's attack target. */
    public static LivingEntity aimedAt(Mob m) {
        if (m.getTarget() != null) {
            return m.getTarget();
        }
        return m.getBrain().checkMemory(MemoryModuleType.ATTACK_TARGET,
                net.minecraft.world.entity.ai.memory.MemoryStatus.REGISTERED)
                ? m.getBrain().getMemory(MemoryModuleType.ATTACK_TARGET).orElse(null) : null;
    }

    /**
     * Watch the fight: it must aim at the foe within 10 s, land a hit within 15 s, and still be landing hits
     * {@link #KEEP_GOING} ticks after the first. Fails at once, naming what it saw, when a deadline passes.
     */
    public static void watch(GameTestHelper helper, Mob fighter, LivingEntity foe) {
        watch(helper, fighter, foe, 0);
    }

    /** {@link #watch}, starting {@code after} ticks from now (the deadlines count from then). */
    public static void watch(GameTestHelper helper, Mob fighter, LivingEntity foe, int after) {
        long[] t = {-after, -1, -1, -1};   // tick, first aim, first hit, last hit
        int[] seenStamp = {foe.getLastHurtByMobTimestamp()};
        int[] ownStamp = {fighter.getLastHurtMobTimestamp()};
        java.util.Set<java.util.UUID> shots = new java.util.HashSet<>();
        String name = net.minecraft.world.entity.EntityType.getKey(fighter.getType()).toString();
        helper.onEachTick(() -> {
            long now = ++t[0];
            if (now <= 0) {
                seenStamp[0] = foe.getLastHurtByMobTimestamp();
                ownStamp[0] = fighter.getLastHurtMobTimestamp();
                return;
            }
            if (t[1] < 0 && aimedAt(fighter) == foe) {
                t[1] = now;
            }
            // a ranged attacker's shot at its foe is an attack too, landed or not (an archer misses)
            boolean shot = !fighter.level().getEntitiesOfClass(net.minecraft.world.entity.projectile.Projectile.class,
                    fighter.getBoundingBox().inflate(24), pr -> pr.getOwner() == fighter && shots.add(pr.getUUID())).isEmpty();
            // or a hit it landed, read from either side (a boss may not record who hurt it)
            boolean hit = foe.getLastHurtByMob() == fighter && foe.getLastHurtByMobTimestamp() != seenStamp[0]
                    || fighter.getLastHurtMob() == foe && fighter.getLastHurtMobTimestamp() != ownStamp[0];
            if (shot || hit) {
                seenStamp[0] = foe.getLastHurtByMobTimestamp();
                ownStamp[0] = fighter.getLastHurtMobTimestamp();
                if (t[2] < 0) {
                    t[2] = now;
                }
                t[3] = now;
            }
            String said = name + " (aimed at " + aimedAt(fighter) + ", alive " + fighter.isAlive() + ", "
                    + String.format(java.util.Locale.ROOT, "%.1f", fighter.distanceTo(foe)) + " blocks off, sees it "
                    + fighter.getSensing().hasLineOfSight(foe) + ", foe last hurt by " + foe.getLastHurtByMob()
                    + ", an order reached it " + FightOrders.ordered(fighter.getUUID()) + ")";
            if (!fighter.isAlive()) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(said + ": the fighter died");
            }
            if (t[1] < 0 && now > 200) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(said + ": never went for its foe in 10 s");
            }
            if (t[2] < 0 && now > 300) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(said + ": went for its foe at tick " + t[1]
                        + " but never hit it in 15 s");
            }
            if (t[2] >= 0 && now - t[3] > 200) {
                throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(said + ": hit its foe from tick " + t[2]
                        + " but stopped at tick " + t[3] + " (now " + now + ")");
            }
            if (t[2] >= 0 && now >= t[2] + KEEP_GOING && t[3] >= t[2] + KEEP_GOING - 200 && aimedAt(fighter) == foe) {
                fighter.discard();
                foe.discard();
                helper.succeed();
            }
        });
    }
}
