package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.RunCommandTool;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.animal.Cow;

/**
 * <b>"Two cows" are two cows to look at</b> ({@link com.moddingfromamod.mob.SameSpot}), through the tool every tier's
 * wish for game mobs runs. Friendly ones stand still once they are beside him, so two summoned on one point stayed one
 * inside the other and he saw one. These two cannot walk (speed 0), so only the game's own push can part them: a cow
 * that strolls off would pass whatever the tool did.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class SeveralMobsGameTest {

    /** Clear of each other: a cow is 0.9 wide, and the game stops pushing as their boxes part. */
    private static final double BESIDE = 0.7;

    private SeveralMobsGameTest() {
    }

    @GameTest(template = "empty_test", batch = "severalMobs", timeoutTicks = 60000)
    public static void twoCowsThatStandStillStandBesideEachOther(GameTestHelper helper) {
        GuardAndFightEditsGameTest.run(helper, "gttwocows", (server, p) -> {
            String cow = "summon minecraft:cow ~3 ~ ~3 {Tags:[\"" + GuardAndFightEditsGameTest.TAG + "\"],"   // taken away after
                    + "attributes:[{id:\"minecraft:movement_speed\",base:0d}]}";
            JsonArray both = new JsonArray();
            both.add(cow);
            both.add(cow);
            JsonObject args = new JsonObject();
            args.add("command", both);
            args.addProperty("keep", true);
            ToolResult r = new RunCommandTool().call(args);
            if (r.isError()) {
                return "not summoned: " + r.text();
            }
            List<Cow> cows = GuardAndFightEditsGameTest.onServer(server, () -> new ArrayList<>(helper.getLevel()
                    .getEntitiesOfClass(Cow.class, p.getBoundingBox().inflate(8),
                            c -> c.getTags().contains(GuardAndFightEditsGameTest.TAG))));
            if (cows.size() != 2) {
                return cows.size() + " cows were made, not 2: " + r.text();
            }
            long until = System.currentTimeMillis() + 10_000;
            double apart = 0;
            while (System.currentTimeMillis() < until) {
                apart = GuardAndFightEditsGameTest.onServer(server,
                        () -> cows.get(0).position().distanceTo(cows.get(1).position()));
                if (apart >= BESIDE) {
                    return null;
                }
                Thread.sleep(50);
            }
            return "the two cows still stand one inside the other, " + apart + " blocks apart";
        });
    }
}
