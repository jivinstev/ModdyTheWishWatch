package com.moddingfromamod.vanilla;

import java.util.List;
import java.util.Map;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.entity.ModEntities;
import com.moddingfromamod.entity.WishMobEntity;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.species.Species;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * <b>A creature stays in one piece while the game moves it</b>, on the real path: a saved sculpt, the
 * bridge that turns a wish mob into a display rig ({@link VanillaRigBridge#manifestNow}), and the plan the
 * animator drives it with ({@link VanillaRigAnimator#planOf}). Each test reads what that plan holds and poses
 * it the way the animator does.
 *
 * <ul>
 *   <li>A foot hung from the BODY beside a tilted leg (how generated creatures are built) moves with its leg.</li>
 *   <li>Each side of a kit wing flaps as one piece, in the air.</li>
 *   <li>An octopus's tentacles, roots under its head, hang from the head.</li>
 *   <li>A neck sculpted ahead of the head is not taken for it: the eyes close into the head.</li>
 *   <li>An arm pivoted at its hand swings about its shoulder in the attack.</li>
 * </ul>
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class RigAttachGameTest {

    private static final String BATCH = "rig_attach";

    private static final String SPLAYED = "[{\"name\":\"body\",\"from\":[-5,8,-8],\"to\":[5,16,8],\"colour\":\"purple\"},"
            + "{\"name\":\"head\",\"from\":[-3,12,-12],\"to\":[3,18,-8],\"colour\":\"purple\"},"
            + "{\"name\":\"legFL\",\"parent\":\"body\",\"from\":[2,3,-7],\"to\":[5,10,-4],\"pivot\":[3.5,10,-5.5],\"rotation\":[10,0,-12],\"colour\":\"purple\"},"
            + "{\"name\":\"legFR\",\"parent\":\"body\",\"from\":[-5,3,-7],\"to\":[-2,10,-4],\"pivot\":[-3.5,10,-5.5],\"rotation\":[10,0,12],\"colour\":\"purple\"},"
            + "{\"name\":\"legHL\",\"parent\":\"body\",\"from\":[2,3,4],\"to\":[5,10,7],\"pivot\":[3.5,10,5.5],\"rotation\":[-10,0,-12],\"colour\":\"purple\"},"
            + "{\"name\":\"legHR\",\"parent\":\"body\",\"from\":[-5,3,4],\"to\":[-2,10,7],\"pivot\":[-3.5,10,5.5],\"rotation\":[-10,0,12],\"colour\":\"purple\"},"
            + "{\"name\":\"footFL\",\"parent\":\"body\",\"from\":[2,0,-8],\"to\":[6,3,-4],\"colour\":\"purple\"},"
            + "{\"name\":\"footFR\",\"parent\":\"body\",\"from\":[-6,0,-8],\"to\":[-2,3,-4],\"colour\":\"purple\"},"
            + "{\"name\":\"footHL\",\"parent\":\"body\",\"from\":[2,0,3],\"to\":[6,3,7],\"colour\":\"purple\"},"
            + "{\"name\":\"footHR\",\"parent\":\"body\",\"from\":[-6,0,3],\"to\":[-2,3,7],\"colour\":\"purple\"}]";

    private static final String WINGED = "{\"parts\":[{\"name\":\"body\",\"from\":[-4,6,-7],\"to\":[4,14,7],\"colour\":\"green\"},"
            + "{\"name\":\"head\",\"from\":[-3,10,-11],\"to\":[3,16,-7],\"colour\":\"green\"}],"
            + "\"kits\":[{\"kit\":\"wing\",\"style\":\"dragon\",\"on\":\"body\",\"size\":\"L\"}]}";

    /** Saved as a real sculpt is (the spec, with its kits expanded where the model is read), then given a species. */
    private static Mob creature(GameTestHelper helper, String id, String spec, BlockPos at) {
        try {
            var o = com.google.gson.JsonParser.parseString(spec).getAsJsonObject();
            List<CreatureSculpt.Part> parts = new java.util.ArrayList<>(CreatureSculpt.parseParts(o.getAsJsonArray("parts")));
            if (o.has("kits")) {
                parts.addAll(com.moddingfromamod.runtime.SculptKits.expand(o.getAsJsonArray("kits"), parts));
            }
            CreatureFiles.write(id, parts, spec);
        } catch (Exception e) {
            helper.fail(Component.literal("could not write the sculpt: " + e));
        }
        com.moddingfromamod.testing.SpeciesForTest.put(helper, Species.fromJson(
                com.google.gson.JsonParser.parseString("{\"id\":\"" + id + "\",\"name\":\"" + id
                        + "\",\"modelKey\":\"" + id + "\",\"health\":40,\"speed\":0.2,\"scale\":0.6,"
                        + "\"base\":\"wild\",\"powers\":[\"friendly\",\"flies\"]}").getAsJsonObject()));
        WishMobEntity mob = ModEntities.WISH_MOB.get().create(helper.getLevel(), EntitySpawnReason.COMMAND);
        BlockPos p = helper.absolutePos(at);
        mob.snapTo(p.getX() + 0.5, p.getY(), p.getZ() + 0.5, 0f, 0f);
        mob.setSpeciesId(id);
        LivingEntity carrier = VanillaRigBridge.manifestNow(helper.getLevel(), mob);
        helper.assertTrue(carrier instanceof Mob, Component.literal("the bridge made no rig for " + id));
        Mob m = (Mob) carrier;
        m.setPermanentlyInvulnerable(true);
        m.setNoAi(true);
        return m;
    }

    /** The worst change of distance, rest to pose, between any corner of one set of boxes and any of another. */
    private static float bend(Map<String, float[][]> rest, Map<String, float[][]> posed, List<String> boxes) {
        float worst = 0f;
        for (String a : boxes) {
            for (String b : boxes) {
                for (int i = 0; i < 8; i++) {
                    for (int j = 0; j < 8; j++) {
                        worst = Math.max(worst, Math.abs(d(posed.get(a)[i], posed.get(b)[j]) - d(rest.get(a)[i], rest.get(b)[j])));
                    }
                }
            }
        }
        return worst;
    }

    private static float d(float[] p, float[] q) {
        return (float) Math.sqrt((p[0] - q[0]) * (p[0] - q[0]) + (p[1] - q[1]) * (p[1] - q[1]) + (p[2] - q[2]) * (p[2] - q[2]));
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aFootHungFromTheBodyLiesDownWithItsLeg(GameTestHelper helper) {
        Mob m = creature(helper, "attach_splayed", "{\"parts\":" + SPLAYED + "}", new BlockPos(2, 1, 2));
        helper.succeedWhen(() -> {
            RigLocomotion.Plan plan = VanillaRigAnimator.planOf(m);
            helper.assertTrue(plan != null, Component.literal("not driven yet"));
            List<CreatureSculpt.Part> parts = plan.anatomy().parts();
            Map<String, float[][]> rest = RigLocomotion.corners(parts, Map.of(), null);
            var lie = RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 0, 1, 0, 0, 0, 0, 0, 0), 0);
            Map<String, float[][]> lying = RigLocomotion.corners(parts, lie.pose(), lie.root());
            for (String c : List.of("FL", "FR", "HL", "HR")) {
                float b = bend(rest, lying, List.of("leg" + c, "foot" + c));
                helper.assertTrue(b < 0.01f, Component.literal("lying down, foot" + c + " came off leg" + c + " by " + b + " px"));
            }
        });
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void eachKitWingFlapsAsOnePiece(GameTestHelper helper) {
        Mob m = creature(helper, "attach_winged", WINGED, new BlockPos(2, 4, 2));
        m.setNoGravity(true);
        helper.succeedWhen(() -> {
            RigLocomotion.Plan plan = VanillaRigAnimator.planOf(m);
            var w = VanillaRigAnimator.weightsOf(m);
            helper.assertTrue(plan != null && w != null, Component.literal("not driven yet"));
            helper.assertTrue(w.fly() >= 1f, Component.literal("the airborne flier is not flying: " + w.fly()));
            RigAnatomy a = plan.anatomy();
            helper.assertTrue(a.wings().size() >= 4, Component.literal("the kit gave too few panels to say anything: " + a.wings()));
            Map<String, float[][]> rest = RigLocomotion.corners(a.parts(), Map.of(), null);
            for (int side : new int[]{-1, 1}) {
                List<String> panels = new java.util.ArrayList<>();
                for (RigAnatomy.Wing wing : a.wings()) {
                    if (wing.side() == side) {
                        panels.add(wing.bone());
                    }
                }
                for (int t = 0; t < RigLocomotion.FLAP_TICKS; t += 3) {
                    var o = RigLocomotion.pose(plan, Map.of(), w, t);
                    float b = bend(rest, RigLocomotion.corners(a.parts(), o.pose(), null), panels);
                    helper.assertTrue(b < 0.01f, Component.literal("side " + side + " came apart by " + b + " px at tick " + t));
                }
            }
        });
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void anOctopusHangsItsTentaclesFromItsHead(GameTestHelper helper) {
        String spec;
        try (var in = RigAttachGameTest.class.getResourceAsStream("/builder-bodies/species/octopus/sculpt.json")) {
            spec = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IllegalStateException("the builder octopus is missing", e);
        }
        Mob m = creature(helper, "attach_octopus", spec, new BlockPos(2, 1, 2));
        helper.succeedWhen(() -> {
            RigLocomotion.Plan plan = VanillaRigAnimator.planOf(m);
            helper.assertTrue(plan != null, Component.literal("not driven yet"));
            int hung = 0;
            for (CreatureSculpt.Part p : plan.anatomy().parts()) {
                if (p.name().startsWith("tentacle")) {
                    helper.assertTrue("head".equals(p.parent()), Component.literal(p.name()
                            + " is a root under the head, so it stays put while the head bows"));
                    hung++;
                }
            }
            helper.assertTrue(hung == 8, Component.literal("the octopus has " + hung + " tentacles, not 8"));
        });
    }

    private static float gap(float[][] a, float[][] b) {
        return RigAnatomy.gap(RigAnatomy.bounds(a), RigAnatomy.bounds(b));
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void aNeckBeforeItsHeadShutsItsEyesIntoTheHead(GameTestHelper helper) {
        String spec = "{\"parts\":[{\"name\":\"body\",\"from\":[-4,6,-6],\"to\":[4,14,6],\"colour\":\"purple\"},"
                + "{\"name\":\"neck\",\"from\":[-2,12,-9],\"to\":[2,20,-5],\"colour\":\"purple\"},"
                + "{\"name\":\"head\",\"from\":[-3,18,-14],\"to\":[3,24,-8],\"colour\":\"purple\"},"
                + "{\"name\":\"eyeL\",\"parent\":\"head\",\"from\":[1,21,-15],\"to\":[2,22,-14],\"colour\":\"black\"},"
                + "{\"name\":\"eyeR\",\"parent\":\"head\",\"from\":[-2,21,-15],\"to\":[-1,22,-14],\"colour\":\"black\"},"
                + "{\"name\":\"legL\",\"from\":[1,0,-1],\"to\":[3,6,1],\"colour\":\"purple\"},"
                + "{\"name\":\"legR\",\"from\":[-3,0,-1],\"to\":[-1,6,1],\"colour\":\"purple\"}]}";
        Mob m = creature(helper, "attach_necked", spec, new BlockPos(2, 1, 2));
        helper.succeedWhen(() -> {
            RigLocomotion.Plan plan = VanillaRigAnimator.planOf(m);
            helper.assertTrue(plan != null, Component.literal("not driven yet"));
            helper.assertTrue("head".equals(plan.anatomy().head()), Component.literal("the rig took "
                    + plan.anatomy().head() + " for the head"));
            var asleep = RigLocomotion.pose(plan, Map.of(), new RigLocomotion.Weights(0, 0, 0, 0, 1, 0, 0, 0, 0, 0), 0);
            Map<String, float[][]> c = RigLocomotion.corners(plan.anatomy().parts(), asleep.pose(), asleep.root());
            for (String eye : List.of("eyeL", "eyeR")) {
                float g = gap(c.get(eye), c.get("head"));
                helper.assertTrue(g < 0.01f, Component.literal("asleep, " + eye + " is " + g + " px off the head"));
            }
        });
    }

    @GameTest(template = "empty_test", batch = BATCH, timeoutTicks = 200)
    public static void anArmPivotedAtItsHandSwingsFromItsShoulder(GameTestHelper helper) {
        String spec = "{\"parts\":[{\"name\":\"body\",\"from\":[-4,8,-3],\"to\":[4,20,3],\"colour\":\"green\"},"
                + "{\"name\":\"head\",\"from\":[-3,20,-3],\"to\":[3,26,3],\"colour\":\"green\"},"
                + "{\"name\":\"legL\",\"from\":[0,0,-1],\"to\":[3,8,2],\"colour\":\"green\"},"
                + "{\"name\":\"legR\",\"from\":[-3,0,-1],\"to\":[0,8,2],\"colour\":\"green\"},"
                + "{\"name\":\"armR\",\"from\":[-7,9,-1.5],\"to\":[-4,20,1.5],\"pivot\":[-5.5,9,0],\"colour\":\"green\"},"
                + "{\"name\":\"armL\",\"from\":[4,9,-1.5],\"to\":[7,20,1.5],\"pivot\":[5.5,20,0],\"colour\":\"green\"}]}";
        Mob m = creature(helper, "attach_armed", spec, new BlockPos(2, 1, 2));
        helper.succeedWhen(() -> {
            RigLocomotion.Plan plan = VanillaRigAnimator.planOf(m);
            helper.assertTrue(plan != null, Component.literal("not driven yet"));
            var clips = com.moddingfromamod.runtime.BedrockAnimation.parseAll(CreatureFiles.animations());
            List<CreatureSculpt.Part> parts = plan.anatomy().parts();
            Map<String, float[][]> rest = RigLocomotion.corners(parts, Map.of(), null);
            for (float progress : new float[]{0.2f, 0.4f, 0.6f, 0.8f}) {
                var clip = com.moddingfromamod.runtime.AnimationState.pose(clips,
                        com.moddingfromamod.runtime.AnimationState.select(true, progress, 0, 0, 0));
                var o = RigLocomotion.pose(plan, clip, RigLocomotion.Weights.NONE, 0, RigLocomotion.Stride.of(0, 0));
                Map<String, float[][]> c = RigLocomotion.corners(parts, o.pose(), o.root());
                // the four corners of the arm's top end at rest: its shoulder, which met the body
                float[][] r = rest.get("armR");
                Integer[] idx = {0, 1, 2, 3, 4, 5, 6, 7};
                java.util.Arrays.sort(idx, (x, y) -> Float.compare(r[y][1], r[x][1]));
                float[][] top = {c.get("armR")[idx[0]], c.get("armR")[idx[1]], c.get("armR")[idx[2]], c.get("armR")[idx[3]],
                        c.get("armR")[idx[0]], c.get("armR")[idx[1]], c.get("armR")[idx[2]], c.get("armR")[idx[3]]};
                float g = gap(top, rest.get("body"));
                helper.assertTrue(g <= 1f, Component.literal("mid-swing, armR's shoulder is " + g + " px off the body at " + progress));
            }
        });
    }
}
