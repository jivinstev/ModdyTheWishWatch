package com.moddingfromamod.vanilla;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * <b>A rig spawned from a few bones of a larger shape stands on the carrier the whole shape gets</b>,
 * through the real {@link DisplayRig#spawn(net.minecraft.server.level.ServerLevel, Vec3, float, List, List,
 * double, String, CarrierPool.Move)} and {@link DisplayRig#adopt(net.minecraft.server.level.ServerLevel,
 * net.minecraft.world.entity.Mob, List, List, double, CarrierPool.Move)}. A creature drawn by other means
 * needs only a few bones to animate; the mob that walks, collides and is hit is still the creature's.
 * The pure decision is {@code RigShapeCarrierTest} (Gate A); this proves the wiring in a world.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class RigShapeGameTest {

    private static final BlockPos SPOT = new BlockPos(4, 0, 4);

    static List<CreatureSculpt.Part> starter(String name) {
        String path = "/starter-library/species/" + name + "/sculpt.json";
        try (InputStream in = RigShapeGameTest.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("no " + path);
            }
            return CreatureSculpt.parseParts(JsonParser.parseString(
                    new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject().getAsJsonArray("parts"));
        } catch (java.io.IOException e) {
            throw new IllegalStateException(path, e);
        }
    }

    /** One 2x2x2 cube at the middle of each root part (as {@code RigShapeCarrierTest} reduces one). */
    static List<CreatureSculpt.Part> skeleton(List<CreatureSculpt.Part> shape) {
        List<CreatureSculpt.Part> out = new ArrayList<>();
        for (CreatureSculpt.Part p : shape) {
            if (p.parent() != null && !p.parent().isBlank()) {
                continue;
            }
            float cx = (p.from()[0] + p.to()[0]) / 2f;
            float cy = (p.from()[1] + p.to()[1]) / 2f;
            float cz = (p.from()[2] + p.to()[2]) / 2f;
            out.add(new CreatureSculpt.Part(p.name(), null, p.pivot(), new float[]{cx - 1, cy - 1, cz - 1},
                    new float[]{cx + 1, cy + 1, cz + 1}, p.colour()));
        }
        return out;
    }

    private static Vec3 at(GameTestHelper helper, double dx) {
        BlockPos p = helper.absolutePos(SPOT);
        for (int i = 0; i < 4 && !helper.getLevel().getBlockState(p).isAir(); i++) {
            p = p.above();
        }
        return Vec3.atBottomCenterOf(p).add(dx, 0, 0);
    }

    private static String type(DisplayRig rig) {
        return BuiltInRegistries.ENTITY_TYPE.getKey(rig.base().getType()).getPath();
    }

    private static void takeDown(DisplayRig... rigs) {
        for (DisplayRig r : rigs) {
            if (r != null) {
                r.discardProxies();
                r.all().forEach(Entity::discard);
            }
        }
    }

    @GameTest(template = "empty_test", batch = "rig_shape", timeoutTicks = 100)
    public static void aSkeletonStandsOnTheCarrierOfItsShape(GameTestHelper helper) {
        List<CreatureSculpt.Part> shape = starter("trex");
        List<CreatureSculpt.Part> bones = skeleton(shape);
        double scale = 1.0;
        CarrierPool.Move move = CarrierPool.movementOf(null, shape, "trex");
        DisplayRig full = DisplayRig.spawn(helper.getLevel(), at(helper, -2), 0f, shape, scale,
                "gt_rig_shape_full", move);
        DisplayRig few = DisplayRig.spawn(helper.getLevel(), at(helper, 2), 0f, bones, shape, scale,
                "gt_rig_shape_bones", move);
        full.base().setNoAi(true);
        few.base().setNoAi(true);
        try {
            helper.assertTrue(type(full).equals(type(few)), Component.literal(
                    "the bones got a " + type(few) + ", the whole shape a " + type(full)));
            helper.assertTrue(Math.abs(full.base().getScale() - few.base().getScale()) < 1e-6
                            && Math.abs(full.base().getBbHeight() - few.base().getBbHeight()) < 1e-6
                            && Math.abs(full.base().getBbWidth() - few.base().getBbWidth()) < 1e-6,
                    Component.literal(String.format("carrier sizes differ: bones x%.3f %.3fx%.3f, shape x%.3f %.3fx%.3f",
                            few.base().getScale(), few.base().getBbWidth(), few.base().getBbHeight(),
                            full.base().getScale(), full.base().getBbWidth(), full.base().getBbHeight())));
            helper.assertTrue(few.displays().size() == bones.size() && few.displays().size() < full.displays().size(),
                    Component.literal("hung " + few.displays().size() + " displays for " + bones.size()
                            + " bones (the shape hangs " + full.displays().size() + ")"));
            helper.assertTrue(few.shapeGroups().size() == full.groups().size(),
                    Component.literal("the bones' rig does not keep the whole shape"));
            helper.assertTrue(few.proxies().size() == full.proxies().size(),
                    Component.literal("proxies: bones " + few.proxies().size() + ", shape " + full.proxies().size()));

            // what a restart does: the proxies go, the carrier stays, and the saved plan is the shape's
            few.discardProxies();
            DisplayRig back = DisplayRig.adopt(helper.getLevel(), few.base(), bones, shape, scale, move);
            helper.assertTrue(back != null, Component.literal("the bones' rig could not be adopted"));
            helper.assertTrue(back.hitPlan() != null && back.hitPlan().equals(few.hitPlan()),
                    Component.literal("adopted with another plan: " + back.hitPlan() + " vs " + few.hitPlan()));
            helper.assertTrue(back.proxies().size() == full.proxies().size(),
                    Component.literal("the adopted rig has " + back.proxies().size() + " proxies"));
            takeDown(full, back);
            helper.succeed();
        } catch (RuntimeException e) {
            takeDown(full, few);
            throw e;
        }
    }
}
