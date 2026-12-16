package com.moddingfromamod.redstone;

import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.AgentContext;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.tools.BuildMechanismTool;
import com.moddingfromamod.agent.tools.BuildStructureTool;
import com.moddingfromamod.builder.BuildPlan;
import com.moddingfromamod.builder.BuildRegistry;
import com.moddingfromamod.builder.BuildSpotsGameTest;
import com.moddingfromamod.builder.Builder;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;

/**
 * Each real grant that went wrong in the first 40-wish sample, as a test through the real tool: a rebuild of the
 * building must not overwrite a built door; a building whose box is wider than its walls (a roof overhang, a fence)
 * still gets its door; lamps inside a house can be wired; a pay-to-open door opens when paid (the logic bridge).
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class RedstoneRegressionGameTest {

    /** Deep ground, air above, chunks forced; a building from {@code json} put up on it. */
    static BlockPos site(GameTestHelper helper, int height, String json) {
        ServerLevel level = helper.getLevel();
        BlockPos anchor = helper.absolutePos(new BlockPos(1, 1, 1)).offset(0, height, 0);
        for (int x = -14; x <= 26; x++) {
            for (int z = -14; z <= 26; z++) {
                for (int y = -8; y <= -1; y++) {
                    level.setBlock(anchor.offset(x, y, z), Blocks.DIRT.defaultBlockState(), 2);
                }
                for (int y = 0; y <= 10; y++) {
                    level.setBlock(anchor.offset(x, y, z), Blocks.AIR.defaultBlockState(), 2);
                }
            }
        }
        for (int cx = (anchor.getX() - 14) >> 4; cx <= (anchor.getX() + 26) >> 4; cx++) {
            for (int cz = (anchor.getZ() - 14) >> 4; cz <= (anchor.getZ() + 26) >> 4; cz++) {
                level.setChunkForced(cx, cz, true);
            }
        }
        BuildPlan plan = BuildPlan.fromJson(JsonParser.parseString(json).getAsJsonObject());
        BuildRegistry.put(level.getServer(), plan);
        Builder.submit(level, anchor, plan);
        return anchor;
    }

    static ToolResult mech(String json) {
        return new BuildMechanismTool().call(JsonParser.parseString(json).getAsJsonObject());
    }

    interface Steps {
        String run();
    }

    static void drive(GameTestHelper helper, String id, String worker, Steps steps) {
        ServerPlayer mock = MockPlayerNetwork.inLevel(helper);
        BuildSpotsGameTest.bind(helper.getLevel(), mock, "a test wish", worker);
        AtomicReference<String> out = new AtomicReference<>();
        AtomicReference<Boolean> started = new AtomicReference<>(false);
        helper.succeedWhen(() -> {
            helper.assertFalse(Builder.isBuilding(id), Component.literal("waiting for the building"));
            if (!started.get()) {
                started.set(true);
                BuildSpotsGameTest.offThread(() -> AgentContext.with(worker, () -> {
                    try {
                        out.set(steps.run());
                    } catch (Throwable t) {
                        out.set("threw " + t);
                    }
                    return null;
                }));
            }
            helper.assertTrue(out.get() != null, Component.literal("waiting for the steps"));
            if (!out.get().isEmpty()) {
                throw helper.assertionException(out.get());
            }
        });
    }

    static final String HOUSE = "{\"id\":\"ID\",\"name\":\"House\",\"note\":\"gate\",\"shapes\":["
            + "{\"kind\":\"box\",\"name\":\"walls\",\"dx\":1,\"dy\":0,\"dz\":1,\"width\":11,\"height\":6,\"depth\":11,"
            + "\"block\":\"minecraft:white_concrete\",\"hollow\":true},"
            + "{\"kind\":\"box\",\"name\":\"roof\",\"dx\":0,\"dy\":6,\"dz\":0,\"width\":13,\"height\":1,\"depth\":13,"
            + "\"block\":\"minecraft:dark_oak_planks\"},"
            + "{\"kind\":\"box\",\"name\":\"door\",\"dx\":6,\"dy\":1,\"dz\":1,\"width\":1,\"height\":1,\"depth\":1,"
            + "\"block\":\"minecraft:oak_door\"}]}";

    /** A house with a roof overhang: an iron door in its own doorway, and lamps in its floor. */
    @GameTest(template = "empty_test", batch = "redstone_regress", timeoutTicks = 4000)
    public static void aHouseWithAnOverhangGetsItsDoorAndLamps(GameTestHelper helper) {
        String id = "gt_rs_overhang";
        site(helper, 120, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-overhang", () -> {
            ToolResult d = mech("{\"mechanism\":\"iron_door\",\"at\":\"" + id + ":front\",\"controls\":[{\"kind\":"
                    + "\"button\",\"at\":\"" + id + ":front\"}]}");
            ToolResult l = mech("{\"mechanism\":\"lamps\",\"count\":6,\"at\":\"" + id + ":inside\",\"controls\":[{\"kind\":"
                    + "\"lever\",\"at\":\"" + id + ":inside\"}]}");
            String err = "";
            if (d.isError() || !d.text().contains("in the doorway")) {
                err += "door: " + d.text() + " || ";
            }
            if (l.isError()) {
                err += "lamps: " + l.text();
            }
            return err;
        });
    }

    /**
     * Mountings (spike C): in one house, pendant lamps, wall lamps, arrow ports in a wall and a shower in the ceiling,
     * each through the real tool, whose own proof uses each switch and checks every device answers.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress4", timeoutTicks = 6000)
    public static void devicesAreMountedWhereTheWishSays(GameTestHelper helper) {
        String id = "gt_rs_mounts";
        site(helper, 160, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-mounts", () -> {
            String err = "";
            String[][] asks = {
                {"lamps", "\"count\":2,\"mount\":\"pendant\"", "hanging from the ceiling"},
                {"lamps", "\"count\":2,\"mount\":\"wall\"", "on the walls"},
                {"dispensers", "\"count\":2,\"mount\":\"wall\",\"aim\":\"east\",\"items\":\"minecraft:arrow*16\"",
                        "in the walls firing out"},
                // last: its proof pours water, which flows over the floor for a moment after the bucket is taken back
                {"dispensers", "\"count\":1,\"aim\":\"down\",\"items\":\"minecraft:water_bucket*1\"",
                        "in the ceiling facing down"},
            };
            for (String[] a : asks) {
                ToolResult r = mech("{\"mechanism\":\"" + a[0] + "\"," + a[1] + ",\"at\":\"" + id + ":inside\","
                        + "\"controls\":[{\"kind\":\"button\",\"at\":\"" + id + ":inside\"}]}");
                if (r.isError() || !r.text().contains(a[2])) {
                    err += a[0] + " " + a[1] + ": " + r.text() + " || ";
                }
            }
            return err;
        });
    }

    /**
     * Concealment (spike A): a barn's door set back in a thick wall with an iron surround. The tool's own proof works
     * the door; then no machinery face may be seen from where a player can walk, and what it added must be one piece
     * (a surround), not a pillar beside each piston on both faces.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress4", timeoutTicks = 5000)
    public static void aThickDoorShowsNoMachineryAndIsOnePiece(GameTestHelper helper) {
        String id = "gt_rs_thick";
        BlockPos anchor = site(helper, 180, ("{\"id\":\"ID\",\"name\":\"Vault\",\"note\":\"thick\",\"shapes\":["
                + "{\"kind\":\"box\",\"name\":\"walls\",\"dx\":0,\"dy\":0,\"dz\":0,\"width\":13,\"height\":6,"
                + "\"depth\":11,\"block\":\"minecraft:stone_bricks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"doors\",\"dx\":6,\"dy\":1,\"dz\":0,\"width\":2,\"height\":1,"
                + "\"depth\":1,\"block\":\"minecraft:oak_door\"}]}").replace("ID", id));
        ServerLevel level = helper.getLevel();
        drive(helper, id, "gt-rs-thick", () -> {
            ToolResult d = mech("{\"mechanism\":\"piston_door\",\"trim\":\"iron_block\",\"at\":\"" + id
                    + ":front\",\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError() || !d.text().contains("set back in a thick wall")) {
                return "thick door: " + d.text();
            }
            Exposure.Result x = AgentBridge.onServer(() -> RubricGrader.exposure(level, near(level, anchor)), 10_000L);
            if (x.facesSeen() > 0 || x.lumps() > 2) {
                return "thick door shows " + x.facesSeen() + " machinery faces " + x.seenWhere() + " and adds "
                        + x.lumps() + " lumps " + x.addedWhere();
            }
            return "";
        });
    }

    /**
     * t095: a castle with a chest room bolted onto its back wall (sharing it), chests on the room's side walls, and a
     * 1-wide hidden piston door asked in its south side. Measured: built, then failed its own proof, a door piston left extended at rest by the torch
     * column beside it.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress4", timeoutTicks = 6000)
    public static void aNarrowDoorInADoubledBackWallWorks(GameTestHelper helper) {
        String id = "gt_rs_chest_room";
        site(helper, 220, ("{\"id\":\"ID\",\"name\":\"Castle\",\"note\":\"chest room\",\"shapes\":["
                + "{\"kind\":\"box\",\"name\":\"walls\",\"dx\":0,\"dy\":0,\"dz\":0,\"width\":17,\"height\":9,"
                + "\"depth\":13,\"block\":\"minecraft:stone_bricks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"gate\",\"dx\":8,\"dy\":1,\"dz\":0,\"width\":2,\"height\":1,"
                + "\"depth\":1,\"block\":\"minecraft:oak_door\"},"
                + "{\"kind\":\"box\",\"name\":\"secret_room\",\"dx\":4,\"dy\":0,\"dz\":12,\"width\":9,\"height\":6,"
                + "\"depth\":7,\"block\":\"minecraft:stone_bricks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"chests_w\",\"dx\":5,\"dy\":1,\"dz\":14,\"width\":1,\"height\":1,"
                + "\"depth\":3,\"block\":\"minecraft:chest[facing=east]\"},"
                + "{\"kind\":\"box\",\"name\":\"chests_e\",\"dx\":11,\"dy\":1,\"dz\":14,\"width\":1,\"height\":1,"
                + "\"depth\":3,\"block\":\"minecraft:chest[facing=west]\"}]}").replace("ID", id));
        drive(helper, id, "gt-rs-chest-room", () -> {
            ToolResult d = mech("{\"mechanism\":\"piston_door\",\"at\":\"" + id + ":south\",\"new_opening\":true,"
                    + "\"width\":1,\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":south\",\"hidden\":true}]}");
            return d.isError() && d.text().contains("did not work") ? "the door failed its own test: " + d.text() : "";
        });
    }

    /**
     * A hidden room behind a partition (t095, asked three times): a new opening asked at that room goes in the wall
     * between it and the rest of the castle, and the door works.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress5", timeoutTicks = 6000)
    public static void aHiddenRoomsDoorGoesInItsInnerWall(GameTestHelper helper) {
        String id = "gt_rs_hidden_room";
        BlockPos anchor = site(helper, 240, ("{\"id\":\"ID\",\"name\":\"Castle\",\"note\":\"hidden room\",\"shapes\":["
                + "{\"kind\":\"box\",\"name\":\"walls\",\"dx\":0,\"dy\":0,\"dz\":0,\"width\":17,\"height\":9,"
                + "\"depth\":13,\"block\":\"minecraft:stone_bricks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"gate\",\"dx\":8,\"dy\":1,\"dz\":0,\"width\":2,\"height\":1,"
                + "\"depth\":1,\"block\":\"minecraft:oak_door\"},"
                + "{\"kind\":\"box\",\"name\":\"secret_wall\",\"dx\":11,\"dy\":1,\"dz\":1,\"width\":1,\"height\":7,"
                + "\"depth\":11,\"block\":\"minecraft:stone_bricks\"}]}").replace("ID", id));
        drive(helper, id, "gt-rs-hidden-room", () -> {
            ToolResult d = mech("{\"mechanism\":\"piston_door\",\"at\":\"" + id + ":inside_2\",\"new_opening\":true,"
                    + "\"width\":1,\"controls\":[{\"kind\":\"button\",\"at\":\"" + id + ":inside\",\"hidden\":true,"
                    + "\"toggle\":true}]}");
            if (d.isError()) {
                return "the hidden room's door was not built: " + d.text();
            }
            String mid = near(helper.getLevel(), anchor.offset(11, 1, 6));
            MechanismStore.Entry e = MechanismStore.all(helper.getLevel()).stream().filter(x -> x.id().equals(mid))
                    .findFirst().orElse(null);
            boolean inPartition = e != null && e.journal().stream()
                    .anyMatch(pl -> pl.pos().getX() == anchor.getX() + 11 && pl.pos().getY() == anchor.getY() + 1
                            && pl.pos().getZ() > anchor.getZ() && pl.pos().getZ() < anchor.getZ() + 12);
            return inPartition ? "" : "the door was not cut in the partition: " + d.text();
        });
    }

    /**
     * A hotel room's door from the front desk (t026): the desk button is in the lobby, so the room's side gets a
     * button too and a guest in the room is never shut in. A door in an inner wall has a room each way.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress5", timeoutTicks = 6000)
    public static void aRoomsInnerDoorOpensFromBothSides(GameTestHelper helper) {
        String id = "gt_rs_hotel_room";
        BlockPos anchor = site(helper, 280, ("{\"id\":\"ID\",\"name\":\"Hotel\",\"note\":\"lobby and a room\","
                + "\"shapes\":[{\"kind\":\"box\",\"name\":\"walls\",\"dx\":0,\"dy\":0,\"dz\":0,\"width\":17,"
                + "\"height\":6,\"depth\":13,\"block\":\"minecraft:stone_bricks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"entrance\",\"dx\":4,\"dy\":1,\"dz\":0,\"width\":1,\"height\":2,"
                + "\"depth\":1,\"block\":\"minecraft:oak_door\"},"
                + "{\"kind\":\"box\",\"name\":\"room_wall\",\"dx\":11,\"dy\":1,\"dz\":1,\"width\":1,\"height\":4,"
                + "\"depth\":11,\"block\":\"minecraft:stone_bricks\"},"
                + "{\"kind\":\"box\",\"name\":\"room_door\",\"dx\":11,\"dy\":1,\"dz\":6,\"width\":1,\"height\":2,"
                + "\"depth\":1,\"block\":\"minecraft:oak_door\"}],"
                + "\"spots\":[{\"name\":\"inside_2\",\"dx\":13,\"dy\":1,\"dz\":6,\"facing\":\"west\"}]}")
                .replace("ID", id));
        drive(helper, id, "gt-rs-hotel-room", () -> {
            ToolResult d = mech("{\"mechanism\":\"iron_door\",\"at\":\"" + id + ":inside_2\",\"controls\":"
                    + "[{\"kind\":\"button\",\"at\":\"" + id + ":inside\"}]}");
            if (d.isError()) {
                return "the room's door was not built: " + d.text();
            }
            String mid = near(helper.getLevel(), anchor.offset(11, 1, 6));
            MechanismStore.Entry e = MechanismStore.all(helper.getLevel()).stream().filter(x -> x.id().equals(mid))
                    .findFirst().orElse(null);
            if (e == null) {
                return "no mechanism at the room's door: " + d.text();
            }
            boolean inPartition = e.journal().stream().anyMatch(pl -> pl.pos().getX() == anchor.getX() + 11);
            if (!inPartition) {
                return "the door was not put in the room's wall: " + d.text();
            }
            int wallX = anchor.getX() + 11;
            boolean lobby = e.controls().stream().anyMatch(b -> b.getX() < wallX);
            boolean room = e.controls().stream().anyMatch(b -> b.getX() > wallX);
            return lobby && room ? "" : "a switch on each side of the room's door, got " + e.controls() + ": " + d.text();
        });
    }

    /**
     * A water trap in front of a house, set off by a plate (t138, t137): a hatch of iron trapdoors flush in the ground,
     * a pit under it with water at the bottom and walls all round, and the plate on the way in, never on the hatch.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress6", timeoutTicks = 6000)
    public static void aTrapFloorInFrontOfAHouseDropsIntoWater(GameTestHelper helper) {
        String id = "gt_rs_trap_house";
        BlockPos anchor = site(helper, 320, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-trap-house", () -> {
            ToolResult d = mech("{\"mechanism\":\"trap_floor\",\"at\":\"" + id + ":front\",\"under\":\"water\","
                    + "\"controls\":[{\"kind\":\"pressure_plate\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                return "the trap was not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            String mid = near(level, anchor.offset(6, -1, -1));
            MechanismStore.Entry e = MechanismStore.all(level).stream().filter(x -> x.id().equals(mid)).findFirst()
                    .orElse(null);
            if (e == null) {
                return "no mechanism by the house: " + d.text();
            }
            java.util.List<BlockPos> doors = new java.util.ArrayList<>();
            for (MechanismWorld.Placed pl : e.journal()) {
                if (level.getBlockState(pl.pos()).is(Blocks.IRON_TRAPDOOR)) {
                    doors.add(pl.pos());
                }
            }
            if (doors.size() != 4) {
                return "four trapdoors, got " + doors.size() + ": " + d.text();
            }
            for (BlockPos t : doors) {
                if (level.getBlockState(t).getValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN)) {
                    return "a trapdoor is open at rest at " + t;
                }
                if (!level.getBlockState(t.below(4)).is(Blocks.WATER)) {
                    return "no water at the bottom of the pit under " + t + ": " + level.getBlockState(t.below(4));
                }
                for (int dy = 1; dy <= 3; dy++) {
                    if (!level.getBlockState(t.below(dy)).isAir()) {
                        return "the pit is not open under " + t + " at " + dy + " down";
                    }
                }
                if (t.getZ() >= anchor.getZ() + 1) {
                    return "the hatch runs into the house at " + t;
                }
            }
            // the water stays in the pit: nothing round the pool is open
            for (BlockPos t : doors) {
                for (net.minecraft.core.Direction dir : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    BlockPos n = t.below(4).relative(dir);
                    if (!doors.contains(n.above(4)) && !level.getBlockState(n).isSolid()) {
                        return "the pool's wall is open at " + n + ": " + level.getBlockState(n);
                    }
                }
            }
            if (e.controls().isEmpty()) {
                return "no plate: " + d.text();
            }
            for (BlockPos c : e.controls()) {
                for (BlockPos t : doors) {
                    if (c.getX() == t.getX() && c.getZ() == t.getZ()) {
                        return "the plate is on the hatch at " + c;
                    }
                }
                if (!level.getBlockState(c).getBlock().getDescriptionId().contains("pressure_plate")
                        && !level.getBlockState(c.above()).getBlock().getDescriptionId().contains("pressure_plate")) {
                    return "the control is " + level.getBlockState(c) + ", not a plate";
                }
            }
            return "";
        });
    }

    /**
     * Hidden stairs in a house (t078, t089): a hatch in the floor just inside the door, stairs down to a room dug under
     * the house, a switch up top and a button in the room, so nobody is shut in down there.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress7", timeoutTicks = 6000)
    public static void hiddenStairsGoDownToARoomWithAButtonAtTheBottom(GameTestHelper helper) {
        String id = "gt_rs_stairs_house";
        BlockPos anchor = site(helper, 360, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-stairs-house", () -> {
            ToolResult d = mech("{\"mechanism\":\"hidden_stairs\",\"at\":\"" + id + ":inside\",\"controls\":"
                    + "[{\"kind\":\"lever\",\"at\":\"" + id + ":inside\"}]}");
            if (d.isError()) {
                return "the stairs were not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            String mid = near(level, anchor.offset(6, 0, 3));
            MechanismStore.Entry e = MechanismStore.all(level).stream().filter(x -> x.id().equals(mid)).findFirst()
                    .orElse(null);
            if (e == null) {
                return "no mechanism in the house: " + d.text();
            }
            int doors = 0;
            int steps = 0;
            for (MechanismWorld.Placed pl : e.journal()) {
                var st = level.getBlockState(pl.pos());
                if (st.is(Blocks.IRON_TRAPDOOR)) {
                    doors++;
                    if (st.getValue(net.minecraft.world.level.block.TrapDoorBlock.OPEN)) {
                        return "the hatch is open at rest at " + pl.pos();
                    }
                }
                if (st.is(Blocks.STONE_BRICK_STAIRS)) {
                    steps++;
                }
            }
            if (doors != 2 || steps != 4) {
                return "a hatch of 2 and 4 steps, got " + doors + " and " + steps + ": " + d.text();
            }
            boolean up = e.controls().stream().anyMatch(c -> c.getY() >= anchor.getY());
            boolean down = e.controls().stream().anyMatch(c -> c.getY() < anchor.getY() - 2);
            return up && down ? "" : "a switch up top and a button in the room, got " + e.controls() + ": " + d.text();
        });
    }

    /**
     * A burglar alarm (t146, t148): a plate at the door sets it off, it keeps ringing and flashing after he steps off,
     * and a reset button inside stops it. The tool's own proof does exactly that; this checks it was built that way.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress8", timeoutTicks = 6000)
    public static void anAlarmKeepsGoingUntilItsResetIsPressed(GameTestHelper helper) {
        String id = "gt_rs_alarm_house";
        BlockPos anchor = site(helper, 300, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-alarm-house", () -> {
            ToolResult d = mech("{\"mechanism\":\"alarm\",\"at\":\"" + id + ":inside\",\"controls\":"
                    + "[{\"kind\":\"pressure_plate\",\"at\":\"" + id + ":front\",\"outside\":true}]}");
            if (d.isError()) {
                return "the alarm was not built: " + d.text();
            }
            if (!d.text().contains("stopped by its reset")) {
                return "the proof did not stop it with its reset: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            String mid = near(level, anchor.offset(6, 1, 3));
            MechanismStore.Entry e = MechanismStore.all(level).stream().filter(x -> x.id().equals(mid)).findFirst()
                    .orElse(null);
            if (e == null || e.controls().size() != 2) {
                return "a plate and a reset button, got " + (e == null ? "nothing" : e.controls()) + ": " + d.text();
            }
            return "";
        });
    }

    /**
     * A sorter in a house (t113: "my diamonds in one chest and the dirt in another"): things put in its way in go to
     * their own chests, anything else to the last; a frame changed to another item moves that chest's kind; and taking
     * it away gives back what was in its chests.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress9", timeoutTicks = 6000)
    public static void aSorterPutsEachThingInItsOwnChest(GameTestHelper helper) {
        String id = "gt_rs_sorter_house";
        BlockPos anchor = site(helper, 260, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-sorter-house", () -> {
            ToolResult d = mech("{\"mechanism\":\"sorter\",\"at\":\"" + id + ":inside\",\"items\":"
                    + "\"minecraft:diamond;dirt\",\"controls\":[]}");
            if (d.isError()) {
                return "the sorter was not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            MechanismStore.Entry e = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(x -> x.kind().equals("sorter")).min(java.util.Comparator.comparingDouble(
                            x -> x.journal().get(0).pos().distSqr(anchor))).orElse(null), 10_000L);
            if (e == null || e.logic().isEmpty()) {
                return "no sorter stored: " + d.text();
            }
            var s = e.logic().get(0).getAsJsonObject().getAsJsonObject("sorter");
            BlockPos in = MechanismLogic.pos(s.get("in")), rest = MechanismLogic.pos(s.get("rest"));
            BlockPos dia = MechanismLogic.pos(s.getAsJsonArray("chests").get(0));
            BlockPos dirt = MechanismLogic.pos(s.getAsJsonArray("chests").get(1));
            for (BlockPos p : List.of(in, rest, dia, dirt)) {
                if (count(level, p, null) != 0) {
                    return "the test left things in a chest at " + p.toShortString();
                }
            }
            put(level, in, "minecraft:diamond", 5);
            put(level, in, "minecraft:dirt", 30);
            put(level, in, "minecraft:stick", 2);
            nap(2500);
            if (count(level, dia, "minecraft:diamond") != 5 || count(level, dirt, "minecraft:dirt") != 30
                    || count(level, rest, "minecraft:stick") != 2 || count(level, in, null) != 0) {
                return "not sorted: diamonds " + count(level, dia, null) + ", dirt " + count(level, dirt, null)
                        + ", rest " + count(level, rest, null) + ", left in " + count(level, in, null);
            }
            // he changes the diamond chest's frame to sticks: sticks go there now
            AgentBridge.onServer(() -> {
                level.getEntitiesOfClass(net.minecraft.world.entity.decoration.ItemFrame.class,
                        new net.minecraft.world.phys.AABB(dia).inflate(1.5)).forEach(f -> {
                            if (f.getItem().is(net.minecraft.world.item.Items.DIAMOND)) {
                                f.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STICK));
                            }
                        });
                return null;
            }, 10_000L);
            put(level, in, "minecraft:stick", 3);
            nap(1500);
            if (count(level, dia, "minecraft:stick") != 3) {
                return "the frame did not change what the chest takes: " + count(level, dia, "minecraft:stick");
            }
            ToolResult rm = new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(
                    JsonParser.parseString("{\"id\":\"" + e.id() + "\"}").getAsJsonObject());
            if (rm.isError()) {
                return "remove: " + rm.text();
            }
            int dropped = AgentBridge.onServer(() -> level.getEntitiesOfClass(
                    net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(in).inflate(12))
                    .stream().mapToInt(x -> x.getItem().getCount()).sum(), 10_000L);
            int frames = AgentBridge.onServer(() -> level.getEntitiesOfClass(
                    net.minecraft.world.entity.decoration.ItemFrame.class, new net.minecraft.world.phys.AABB(in)
                            .inflate(12)).size(), 10_000L);
            if (dropped != 5 + 30 + 2 + 3 || frames != 0) {
                return "taken away: " + dropped + " things given back (want 40), " + frames + " frames left";
            }
            return "";
        });
    }

    /** A new carrot field with a lever: nothing is cut while it is off; on, the ripe ones go into the chest, replanted. */
    @GameTest(template = "empty_test", batch = "redstone_regress10", timeoutTicks = 5000)
    public static void aCarrotFieldWithALeverHarvestsIntoItsChest(GameTestHelper helper) {
        String id = "gt_rs_farm_house";
        BlockPos anchor = site(helper, 240, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-farm-house", () -> {
            ToolResult d = mech("{\"mechanism\":\"farm\",\"at\":\"" + id + ":front\",\"crop\":\"carrots\","
                    + "\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                return "the farm was not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            MechanismStore.Entry e = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(x -> x.kind().equals("farm")).min(java.util.Comparator.comparingDouble(
                            x -> x.journal().get(0).pos().distSqr(anchor))).orElse(null), 10_000L);
            if (e == null || e.logic().isEmpty()) {
                return "no farm stored: " + d.text();
            }
            var f = e.logic().get(0).getAsJsonObject().getAsJsonObject("farm");
            BlockPos chest = MechanismLogic.pos(f.get("chest"));
            if (!f.has("lever")) {
                return "the farm has no lever: " + f;
            }
            BlockPos lever = MechanismLogic.pos(f.get("lever"));
            List<BlockPos> plants = new java.util.ArrayList<>();
            f.getAsJsonArray("plants").forEach(p -> plants.add(MechanismLogic.pos(p)));
            if (plants.size() < 6 || count(level, chest, null) != 0) {
                return "plants " + plants.size() + ", chest " + count(level, chest, null) + ": " + d.text();
            }
            AgentBridge.onServer(() -> {
                for (int i = 0; i < 4; i++) {
                    FarmRun.ripen(level, plants.get(i), Farm.Crop.CARROTS);
                }
                return null;
            }, 10_000L);
            nap(1200);
            if (count(level, chest, null) != 0) {
                return "it harvested with its lever off";
            }
            AgentBridge.onServer(() -> {
                var ls = level.getBlockState(lever);
                level.setBlock(lever, ls.setValue(net.minecraft.world.level.block.state.properties
                        .BlockStateProperties.POWERED, true), 3);
                return null;
            }, 10_000L);
            nap(1500);
            int carrots = count(level, chest, "minecraft:carrot");
            boolean replanted = AgentBridge.onServer(() -> {
                return plants.subList(0, 4).stream().allMatch(p -> level.getBlockState(p).getBlock()
                        instanceof net.minecraft.world.level.block.CropBlock cb && !cb.isMaxAge(level.getBlockState(p)));
            }, 10_000L);
            if (carrots < 1 || !replanted) {
                return "lever on: " + carrots + " carrots in the chest, replanted " + replanted;
            }
            ToolResult rm = new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(
                    JsonParser.parseString("{\"id\":\"" + e.id() + "\"}").getAsJsonObject());
            if (rm.isError()) {
                return "remove: " + rm.text();
            }
            int given = AgentBridge.onServer(() -> level.getEntitiesOfClass(
                    net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(chest).inflate(3))
                    .stream().filter(x -> x.getItem().is(net.minecraft.world.item.Items.CARROT))
                    .mapToInt(x -> x.getItem().getCount()).sum(), 10_000L);
            boolean back = AgentBridge.onServer(() -> level.getBlockState(plants.get(0).below()).is(Blocks.DIRT)
                    && level.getBlockState(plants.get(0)).isAir() && level.getBlockState(chest).isAir(), 10_000L);
            if (given != carrots || !back) {
                return "taken away: " + given + " carrots given back of " + carrots + ", ground back " + back;
            }
            return "";
        });
    }

    /**
     * Sugar cane he planted by the water is kept as a farm: grown cane is cut into the chest, its bottom left. (Its own
     * batch: its site's ground, 40 blocks over the carrot field's, darkened that field until its crops dropped off.)
     */
    @GameTest(template = "empty_test", batch = "redstone_regress11", timeoutTicks = 5000)
    public static void hisOwnSugarCaneIsKeptAsAFarm(GameTestHelper helper) {
        String id = "gt_rs_farm_cane";
        BlockPos anchor = site(helper, 280, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-farm-cane", () -> {
            ServerLevel level = helper.getLevel();
            // his planting: a short row of cane on dirt beside a water channel, a little in front of the house
            List<BlockPos> canes = new java.util.ArrayList<>();
            AgentBridge.onServer(() -> {
                for (int i = 0; i < 4; i++) {
                    BlockPos g = anchor.offset(4 + i, -1, -4);
                    level.setBlock(g.north(), Blocks.WATER.defaultBlockState(), 3);
                    level.setBlock(g.above(), Blocks.SUGAR_CANE.defaultBlockState(), 3);
                    canes.add(g.above());
                }
                return null;
            }, 10_000L);
            ToolResult d = mech("{\"mechanism\":\"farm\",\"at\":\"" + id + ":front\",\"controls\":[]}");
            if (d.isError()) {
                return "the farm was not built: " + d.text();
            }
            MechanismStore.Entry e = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(x -> x.kind().equals("farm")).min(java.util.Comparator.comparingDouble(
                            x -> x.journal().get(0).pos().distSqr(anchor))).orElse(null), 10_000L);
            if (e == null) {
                return "no farm stored: " + d.text();
            }
            var f = e.logic().get(0).getAsJsonObject().getAsJsonObject("farm");
            if (!"SUGAR_CANE".equals(f.get("crop").getAsString()) || f.getAsJsonArray("plants").size() != 4) {
                return "his cane was not adopted: " + f;
            }
            BlockPos chest = MechanismLogic.pos(f.get("chest"));
            AgentBridge.onServer(() -> {
                for (BlockPos c : canes) {
                    level.setBlock(c.above(), Blocks.SUGAR_CANE.defaultBlockState(), 3);
                    level.setBlock(c.above(2), Blocks.SUGAR_CANE.defaultBlockState(), 3);
                }
                return null;
            }, 10_000L);
            nap(1500);
            int got = count(level, chest, "minecraft:sugar_cane");
            boolean bottoms = AgentBridge.onServer(() -> canes.stream().allMatch(c -> level.getBlockState(c)
                    .is(Blocks.SUGAR_CANE) && level.getBlockState(c.above()).isAir()), 10_000L);
            if (got != 8 || !bottoms) {
                return "grown cane: " + got + " in the chest (want 8), bottoms kept " + bottoms;
            }
            return "";
        });
    }

    /**
     * A song: Twinkle Twinkle on a row of bell note blocks in front of a house, played by a button; listened to every
     * tick, it is the tune, note for note, in order.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress12", timeoutTicks = 6000)
    public static void aSongPlaysItsTuneNoteForNoteWhenItsButtonIsPressed(GameTestHelper helper) {
        String id = "gt_rs_song";
        BlockPos anchor = site(helper, 320, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-song", () -> {
            // longer than the 80 ticks a grader once listened for (its length read as 0)
            String tune = "C4 C4 G4 G4 A4 A4 G4:2 F4 F4 E4 E4 D4 D4 C4:2 - G4 G4 F4 F4 E4 E4 D4:2 C4+E4+G4:2";
            ToolResult d = mech("{\"mechanism\":\"song\",\"at\":\"" + id + ":front\",\"tune\":\"" + tune
                    + "\",\"instrument\":\"bell\",\"controls\":[{\"kind\":\"button\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                return "the song was not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            MechanismStore.Entry e = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(x -> x.kind().equals("song")).min(java.util.Comparator.comparingDouble(
                            x -> x.journal().get(0).pos().distSqr(anchor))).orElse(null), 10_000L);
            if (e == null || e.controls().isEmpty()) {
                return "no song stored: " + d.text();
            }
            java.util.Map<BlockPos, Integer> blocks = AgentBridge.onServer(() -> {
                java.util.Map<BlockPos, Integer> m = new java.util.LinkedHashMap<>();
                for (MechanismWorld.Placed p : e.journal()) {
                    var s = level.getBlockState(p.pos());
                    if (s.is(Blocks.NOTE_BLOCK)) {
                        m.put(p.pos(), s.getValue(net.minecraft.world.level.block.state.properties
                                .BlockStateProperties.NOTE));
                    }
                }
                return m;
            }, 10_000L);
            if (blocks.size() != 6) {
                return "want 6 note blocks (C D E F G A), got " + blocks.size() + ": " + d.text();
            }
            Control button = new Control("button", LevelView.rs(e.controls().get(0)), List.of(), null, 0, false);
            SongWatch.Heard h = SongWatch.listen(level, blocks, 400, 30, () -> MechanismWorld.use(level, button, true));
            String wrong = SongWatch.matches(Tune.parse(tune), h);
            if (wrong != null) {
                return "pressed, the song: " + wrong + " (heard " + h.chords() + ")";
            }
            // the graders hear it too, start to end (they read its length from its marker)
            String graded = WorksGrader.plays(helper.getLevel().getServer(), level, new WorksGrader.Area(
                    anchor.getX() - 12, anchor.getY() - 4, anchor.getZ() - 12, anchor.getX() + 12, anchor.getY() + 8,
                    anchor.getZ() + 12));
            if (graded == null || !graded.startsWith("works")) {
                return "the grader: " + graded;
            }
            nap(300);
            ToolResult rm = new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(
                    JsonParser.parseString("{\"id\":\"" + e.id() + "\"}").getAsJsonObject());
            if (rm.isError()) {
                return "remove: " + rm.text();
            }
            boolean gone = AgentBridge.onServer(() -> blocks.keySet().stream().noneMatch(p -> level.getBlockState(p)
                    .is(Blocks.NOTE_BLOCK)), 10_000L);
            return gone ? "" : "removed, its note blocks are still there";
        });
    }

    /**
     * A looping song: its lever on, the tune plays over and over; off, it stops at once, and the graders hear both.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress13", timeoutTicks = 6000)
    public static void aLoopingSongPlaysWhileItsLeverIsOnAndStopsWhenOff(GameTestHelper helper) {
        String id = "gt_rs_loop";
        BlockPos anchor = site(helper, 340, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-loop", () -> {
            ToolResult d = mech("{\"mechanism\":\"song\",\"at\":\"" + id + ":front\",\"tune\":\"C4 E4 G4 -\","
                    + "\"loop\":true,\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                return "the song was not built: " + d.text();
            }
            ServerLevel level = helper.getLevel();
            MechanismStore.Entry e = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(x -> x.kind().equals("song")).min(java.util.Comparator.comparingDouble(
                            x -> x.journal().get(0).pos().distSqr(anchor))).orElse(null), 10_000L);
            if (e == null || e.controls().isEmpty()) {
                return "no song stored: " + d.text();
            }
            java.util.Map<BlockPos, Integer> blocks = AgentBridge.onServer(() -> {
                java.util.Map<BlockPos, Integer> m = new java.util.LinkedHashMap<>();
                for (MechanismWorld.Placed p : e.journal()) {
                    var s = level.getBlockState(p.pos());
                    if (s.is(Blocks.NOTE_BLOCK)) {
                        m.put(p.pos(), s.getValue(net.minecraft.world.level.block.state.properties
                                .BlockStateProperties.NOTE));
                    }
                }
                return m;
            }, 10_000L);
            Control lever = new Control("lever", LevelView.rs(e.controls().get(0)), List.of(), null, 0, false);
            // the tune is 16 ticks: 100 ticks on is five times round
            SongWatch.Heard on = SongWatch.listen(level, blocks, 100, 0, () -> MechanismWorld.use(level, lever, true));
            if (on.notes() < 12) {
                return "lever on for 100 ticks: heard " + on.notes() + " notes, want the tune over and over ("
                        + on.chords() + ")";
            }
            SongWatch.Heard off = SongWatch.listen(level, blocks, 60, 0, () -> MechanismWorld.use(level, lever, false));
            if (off.notes() > 1) {
                return "lever off: it played on, " + off.notes() + " notes (" + off.chords() + ")";
            }
            String graded = WorksGrader.plays(helper.getLevel().getServer(), level, new WorksGrader.Area(
                    anchor.getX() - 12, anchor.getY() - 4, anchor.getZ() - 12, anchor.getX() + 12, anchor.getY() + 8,
                    anchor.getZ() + 12));
            if (graded == null || !graded.startsWith("works") || !graded.contains("stopped")) {
                return "the grader: " + graded;
            }
            ToolResult rm = new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(
                    JsonParser.parseString("{\"id\":\"" + e.id() + "\"}").getAsJsonObject());
            return rm.isError() ? "remove: " + rm.text() : "";
        });
    }

    /**
     * Music while he is in the room: a looping song on a "player near" rule. The grader's stand-in walks up to its
     * sensor: the tune plays over and over; he leaves, it stops.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress14", timeoutTicks = 6000)
    public static void aLoopingSongPlaysWhileAPlayerIsNearAndStopsWhenHeLeaves(GameTestHelper helper) {
        String id = "gt_rs_near_song";
        BlockPos anchor = site(helper, 100, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-near-song", () -> {
            ToolResult d = mech("{\"mechanism\":\"song\",\"at\":\"" + id + ":front\",\"tune\":\"C4 E4 G4 -\","
                    + "\"loop\":true,\"controls\":[{\"kind\":\"logic\",\"at\":\"" + id + ":inside\","
                    + "\"when\":{\"if\":\"player_near\"}}]}");
            if (d.isError()) {
                return "the song was not built: " + d.text();
            }
            String graded = WorksGrader.plays(helper.getLevel().getServer(), helper.getLevel(), new WorksGrader.Area(
                    anchor.getX() - 12, anchor.getY() - 4, anchor.getZ() - 12, anchor.getX() + 12, anchor.getY() + 8,
                    anchor.getZ() + 12));
            if (graded == null || !graded.startsWith("works") || !graded.contains("stopped when he left")) {
                return "the grader: " + graded + " | " + d.text();
            }
            return "";
        });
    }

    static void nap(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
        }
    }

    static void put(ServerLevel level, BlockPos p, String item, int n) {
        AgentBridge.onServer(() -> {
            if (level.getBlockEntity(p) instanceof net.minecraft.world.Container c) {
                var st = new net.minecraft.world.item.ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM
                        .getValue(net.minecraft.resources.ResourceLocation.parse(item)), n);
                net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(null, c, st, null);
            }
            return null;
        }, 10_000L);
    }

    /** How many of {@code item} (null: anything) are in the container at {@code p}. */
    static int count(ServerLevel level, BlockPos p, String item) {
        return AgentBridge.onServer(() -> {
            int n = 0;
            if (level.getBlockEntity(p) instanceof net.minecraft.world.Container c) {
                for (int i = 0; i < c.getContainerSize(); i++) {
                    var st = c.getItem(i);
                    if (!st.isEmpty() && (item == null || net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(st.getItem()).toString().equals(item))) {
                        n += st.getCount();
                    }
                }
            }
            return n;
        }, 10_000L);
    }

    /** The id of the mechanism whose journal comes nearest {@code p} (one test's own, in a shared world). */
    static String near(ServerLevel level, BlockPos p) {
        String best = null;
        double d = Double.MAX_VALUE;
        for (MechanismStore.Entry e : MechanismStore.all(level)) {
            for (MechanismWorld.Placed pl : e.journal()) {
                double q = pl.pos().distSqr(p);
                if (q < d) {
                    d = q;
                    best = e.id();
                }
            }
        }
        return best;
    }

    /**
     * Two mechanisms, each with a clock asked at the same spot (t012: a school bell and its classroom doors): the second
     * logic must not share the first one's cell, or its own mechanism never fires and its proof takes it down.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress4", timeoutTicks = 6000)
    public static void twoClocksAskedAtOneSpotBothWork(GameTestHelper helper) {
        String id = "gt_rs_two_clocks";
        site(helper, 200, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-two-clocks", () -> {
            String clock = "\"controls\":[{\"kind\":\"logic\",\"at\":\"" + id
                    + ":inside\",\"when\":{\"if\":\"every\",\"seconds\":60,\"for_seconds\":5}}]";
            ToolResult a = mech("{\"mechanism\":\"note_blocks\",\"at\":\"" + id + ":inside\",\"instrument\":\"bell\","
                    + "\"notes\":[12,16]," + clock + "}");
            if (a.isError()) {
                return "the bell: " + a.text();
            }
            ToolResult b = mech("{\"mechanism\":\"lamps\",\"count\":2,\"at\":\"" + id + ":inside\"," + clock + "}");
            return b.isError() ? "the lamps on a second clock: " + b.text() : "";
        });
    }

    /** The same house, lamps only (no door wired first), to tell the two apart. */
    @GameTest(template = "empty_test", batch = "redstone_regress3", timeoutTicks = 4000)
    public static void lampsAloneInAHouseWithAnOverhang(GameTestHelper helper) {
        String id = "gt_rs_lamps_alone";
        site(helper, 140, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-lamps-alone", () -> {
            ToolResult l = mech("{\"mechanism\":\"lamps\",\"count\":6,\"at\":\"" + id + ":inside\",\"controls\":[{\"kind\":"
                    + "\"lever\",\"at\":\"" + id + ":inside\"}]}");
            return l.isError() ? "lamps: " + l.text() : "";
        });
    }

    /** A barn whose box takes in its fence, 4 blocks out: its own double doorway gets a piston door. */
    @GameTest(template = "empty_test", batch = "redstone_regress", timeoutTicks = 4000)
    public static void aBarnBehindItsFenceGetsItsDoor(GameTestHelper helper) {
        String id = "gt_rs_barn";
        ServerLevel level = helper.getLevel();
        BlockPos anchor = site(helper, 150, ("{\"id\":\"ID\",\"name\":\"Barn\",\"note\":\"gate\",\"shapes\":["
                + "{\"kind\":\"box\",\"name\":\"walls\",\"dx\":4,\"dy\":0,\"dz\":5,\"width\":13,\"height\":7,\"depth\":11,"
                + "\"block\":\"minecraft:spruce_planks\",\"hollow\":true},"
                + "{\"kind\":\"box\",\"name\":\"doors\",\"dx\":10,\"dy\":1,\"dz\":5,\"width\":2,\"height\":1,\"depth\":1,"
                + "\"block\":\"minecraft:oak_door\"},"
                + "{\"kind\":\"box\",\"name\":\"fence\",\"dx\":0,\"dy\":0,\"dz\":0,\"width\":21,\"height\":1,\"depth\":4,"
                + "\"block\":\"minecraft:oak_fence\",\"hollow\":true}]}").replace("ID", id));
        drive(helper, id, "gt-rs-barn", () -> {
            ToolResult d = mech("{\"mechanism\":\"piston_door\",\"at\":\"" + id + ":front\",\"controls\":[{\"kind\":"
                    + "\"button\",\"at\":\"" + id + ":front\",\"toggle\":true}]}");
            if (d.isError() || !d.text().contains("2 wide")) {
                return "barn door: " + d.text();
            }
            // shut at rest with its only switch outside: the button the tool adds so nobody is shut in must be IN the
            // barn, past a thick wall's mechanism (measured, t014: it landed outside the barn's side wall)
            String mid = near(level, anchor.offset(10, 1, 5));
            boolean inside = AgentBridge.onServer(() -> MechanismStore.all(level).stream()
                    .filter(e -> e.id().equals(mid)).flatMap(e -> e.controls().stream())
                    .anyMatch(c -> c.getX() > anchor.getX() + 4 && c.getX() < anchor.getX() + 16
                            && c.getZ() > anchor.getZ() + 5 && c.getZ() < anchor.getZ() + 15), 10_000L);
            return inside ? "" : "no switch of the barn door is inside the barn: " + d.text();
        });
    }

    /** A door built into a hall, then the hall rebuilt in place: the door must still be there and still work. */
    @GameTest(template = "empty_test", batch = "redstone_regress2", timeoutTicks = 5000)
    public static void aRebuildDoesNotOverwriteADoor(GameTestHelper helper) {
        String id = "gt_rs_rebuild";
        ServerLevel level = helper.getLevel();
        BlockPos anchor = site(helper, 120, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-rebuild", () -> {
            ToolResult d = mech("{\"mechanism\":\"piston_door\",\"on\":\"close\",\"at\":\"" + id + ":front\","
                    + "\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                return "door: " + d.text();
            }
            ToolResult b = new BuildStructureTool().call(JsonParser.parseString("{\"id\":\"" + id + "\",\"start_from\":\""
                    + id + "\",\"shapes\":[{\"kind\":\"box\",\"name\":\"lamp\",\"dx\":3,\"dy\":1,\"dz\":3,\"width\":1,"
                    + "\"height\":1,\"depth\":1,\"block\":\"minecraft:lantern\"}]}").getAsJsonObject());
            if (b.isError()) {
                return "rebuild: " + b.text();
            }
            for (int i = 0; i < 100 && AgentBridge.onServer(() -> Builder.isBuilding(id), 5_000L); i++) {
                try {
                    Thread.sleep(100);
                } catch (InterruptedException e) {
                    return "interrupted";
                }
            }
            // the door's pistons are still in the wall: the doorway at u=-2 from the door
            int pistons = AgentBridge.onServer(() -> {
                int n = 0;
                for (int x = -4; x <= 18; x++) {
                    for (int z = -2; z <= 4; z++) {
                        for (int y = 0; y <= 3; y++) {
                            if (level.getBlockState(anchor.offset(x, y, z)).is(Blocks.STICKY_PISTON)) {
                                n++;
                            }
                        }
                    }
                }
                return n;
            }, 5_000L);
            return pistons >= 2 ? "" : "after the rebuild only " + pistons + " sticky pistons are left";
        });
    }

    /** Pay an emerald into the barrel and the door opens (the logic bridge's ticker), then shuts again. */
    @GameTest(template = "empty_test", batch = "redstone_regress2", timeoutTicks = 5000)
    public static void payAnEmeraldAndTheDoorOpens(GameTestHelper helper) {
        String id = "gt_rs_paid";
        ServerLevel level = helper.getLevel();
        site(helper, 160, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-paid", () -> {
            ToolResult d = mech("{\"mechanism\":\"iron_door\",\"at\":\"" + id + ":front\",\"controls\":[{\"kind\":"
                    + "\"logic\",\"at\":\"" + id + ":front\",\"when\":{\"if\":\"paid\",\"item\":\"minecraft:emerald\","
                    + "\"count\":1,\"for_seconds\":60}}]}");
            if (d.isError()) {
                return "door: " + d.text();
            }
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("barrel at (-?\\d+) (-?\\d+) (-?\\d+)").matcher(d.text());
            if (!m.find()) {
                return "no barrel reported: " + d.text();
            }
            BlockPos barrel = new BlockPos(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)),
                    Integer.parseInt(m.group(3)));
            java.util.regex.Matcher dm = java.util.regex.Pattern.compile("doorway at (-?\\d+) (-?\\d+) (-?\\d+)").matcher(d.text());
            dm.find();
            BlockPos door = new BlockPos(Integer.parseInt(dm.group(1)), Integer.parseInt(dm.group(2)),
                    Integer.parseInt(dm.group(3)));
            boolean shutFirst = AgentBridge.onServer(() -> !level.getBlockState(door).getValue(
                    net.minecraft.world.level.block.DoorBlock.OPEN), 5_000L);
            AgentBridge.onServer(() -> {
                if (level.getBlockEntity(barrel) instanceof net.minecraft.world.Container c) {
                    c.setItem(0, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.EMERALD, 1));
                }
                return null;
            }, 5_000L);
            boolean opened = false;
            for (int i = 0; i < 100 && !opened; i++) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    return "interrupted";
                }
                opened = AgentBridge.onServer(() -> level.getBlockState(door).getValue(
                        net.minecraft.world.level.block.DoorBlock.OPEN), 5_000L);
            }
            int left = AgentBridge.onServer(() -> level.getBlockEntity(barrel) instanceof net.minecraft.world.Container c
                    ? c.getItem(0).getCount() : -1, 5_000L);
            if (!shutFirst) {
                return "the door was open before anyone paid";
            }
            if (!opened) {
                return "paying did not open the door";
            }
            // one paid emerald, taken; and the door shuts again when its time is up
            boolean shutAgain = false;
            for (int i = 0; i < 400 && !shutAgain; i++) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    return "interrupted";
                }
                shutAgain = AgentBridge.onServer(() -> !level.getBlockState(door).getValue(
                        net.minecraft.world.level.block.DoorBlock.OPEN), 5_000L);
            }
            if (left != 0) {
                return "paying should take the emerald; " + left + " left";
            }
            return shutAgain ? "" : "the door stayed open after its paid time";
        });
    }

    /** A second door asked for in the first one's new doorway is refused, never built over it (t096 in v2). */
    @GameTest(template = "empty_test", batch = "redstone_regress_overlap", timeoutTicks = 4000)
    public static void aSecondDoorOverTheFirstIsRefused(GameTestHelper helper) {
        String id = "gt_rs_overlap";
        site(helper, 120, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-overlap", () -> {
            String ask = "{\"mechanism\":\"piston_door\",\"at\":\"" + id + ":west\",\"new_opening\":true,MAT"
                    + "\"controls\":[{\"kind\":\"button\",\"at\":\"" + id + ":inside\"}]}";
            ToolResult first = mech(ask.replace("MAT", ""));
            if (first.isError()) {
                return "first door: " + first.text();
            }
            ToolResult second = mech(ask.replace("MAT", "\"material\":\"minecraft:bricks\","));
            String err = !second.isError() || !second.text().contains("is already there")
                    ? "second door over the first: " + second.text() : "";
            new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                    "{\"id\":\"" + BuildMechanismGameTest.builtId(first.text()) + "\"}").getAsJsonObject());
            return err;
        });
    }

    /** A shower aimed at the floor still holds its water after its proof: it is turned to face open air (t022). */
    @GameTest(template = "empty_test", batch = "redstone_regress_shower", timeoutTicks = 4000)
    public static void aShowerAimedAtTheFloorKeepsItsBucket(GameTestHelper helper) {
        String id = "gt_rs_shower";
        BlockPos anchor = site(helper, 120, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-shower", () -> {
            ToolResult r = mech("{\"mechanism\":\"dispensers\",\"at\":\"" + id + ":inside\",\"items\":"
                    + "\"minecraft:water_bucket*1\",\"aim\":\"down\",\"controls\":[{\"kind\":\"pressure_plate\",\"at\":\""
                    + id + ":inside\"}]}");
            if (r.isError()) {
                return "shower: " + r.text();
            }
            boolean held = AgentBridge.onServer(() -> {
                for (BlockPos p : BlockPos.betweenClosed(anchor.offset(-4, -2, -4), anchor.offset(16, 9, 16))) {
                    if (helper.getLevel().getBlockEntity(p) instanceof net.minecraft.world.Container c) {
                        for (int k = 0; k < c.getContainerSize(); k++) {
                            if (c.getItem(k).is(net.minecraft.world.item.Items.WATER_BUCKET)) {
                                return true;
                            }
                        }
                    }
                }
                return false;
            }, 10_000L);
            new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                    "{\"id\":\"" + BuildMechanismGameTest.builtId(r.text()) + "\"}").getAsJsonObject());
            return held ? "" : "after its proof no dispenser holds the water bucket: " + r.text();
        });
    }

    /**
     * The routing fix (plan §13 step 1): devices driven one feed each, nothing routed between them. Twelve lamps in
     * one house beside its iron door (v3: 1 of 12 fitted), inverted lamps (v3: failed their own proof), and a timer
     * driving several note blocks (a multi-device mechanism from a logic rule).
     */
    @GameTest(template = "empty_test", batch = "redstone_regress_driven", timeoutTicks = 6000)
    public static void devicesDrivenOneFeedEach(GameTestHelper helper) {
        String id = "gt_rs_driven";
        site(helper, 120, HOUSE.replace("ID", id));
        drive(helper, id, "gt-rs-driven", () -> {
            String err = "";
            ToolResult d = mech("{\"mechanism\":\"iron_door\",\"at\":\"" + id + ":front\",\"controls\":[{\"kind\":"
                    + "\"button\",\"at\":\"" + id + ":front\"}]}");
            if (d.isError()) {
                err += "door: " + d.text() + " || ";
            }
            ToolResult l = mech("{\"mechanism\":\"lamps\",\"count\":12,\"at\":\"" + id + ":inside\",\"controls\":"
                    + "[{\"kind\":\"lever\",\"at\":\"" + id + ":inside\"}]}");
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+) lamp\\(s\\)").matcher(l.text());
            if (l.isError() || !m.find() || Integer.parseInt(m.group(1)) < 6) {
                err += "12 lamps: " + l.text() + " || ";
            }
            if (!l.isError()) {
                new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                        "{\"id\":\"" + BuildMechanismGameTest.builtId(l.text()) + "\"}").getAsJsonObject());
            }
            ToolResult inv = mech("{\"mechanism\":\"lamps\",\"count\":4,\"inverted\":true,\"at\":\"" + id
                    + ":inside\",\"controls\":[{\"kind\":\"lever\",\"at\":\"" + id + ":inside\"}]}");
            if (inv.isError()) {
                err += "inverted lamps: " + inv.text() + " || ";
            } else {
                new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                        "{\"id\":\"" + BuildMechanismGameTest.builtId(inv.text()) + "\"}").getAsJsonObject());
            }
            ToolResult bell = mech("{\"mechanism\":\"note_blocks\",\"at\":\"" + id + ":inside\",\"instrument\":\"bell\","
                    + "\"notes\":[\"12\",\"16\",\"19\"],\"controls\":[{\"kind\":\"logic\",\"at\":\"" + id
                    + ":inside\",\"when\":{\"if\":\"every\",\"seconds\":30,\"for_seconds\":2}}]}");
            if (bell.isError()) {
                err += "timed bells: " + bell.text() + " || ";
            } else {
                new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                        "{\"id\":\"" + BuildMechanismGameTest.builtId(bell.text()) + "\"}").getAsJsonObject());
            }
            if (!d.isError()) {
                new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                        "{\"id\":\"" + BuildMechanismGameTest.builtId(d.text()) + "\"}").getAsJsonObject());
            }
            return err;
        });
    }

    /**
     * Spike B: a child moves a switch with ordinary Minecraft. He breaks the door's lever (in creative it comes to his
     * hand, named for the door), puts it down three blocks away, and pulls it there: the door shuts. The old place is
     * empty and the mechanism's record names the new one.
     */
    @GameTest(template = "empty_test", batch = "redstone_regress_move", timeoutTicks = 6000)
    public static void aChildMovesTheDoorsLever(GameTestHelper helper) {
        String id = "gt_rs_move";
        site(helper, 120, HOUSE.replace("ID", id));
        ServerLevel level = helper.getLevel();
        ServerPlayer p = MockPlayerNetwork.inLevel(helper);
        BuildSpotsGameTest.bind(level, p, "a test wish", "gt-rs-move");
        AtomicReference<String> out = new AtomicReference<>();
        AtomicReference<Boolean> started = new AtomicReference<>(false);
        helper.succeedWhen(() -> {
            helper.assertFalse(Builder.isBuilding(id), Component.literal("waiting for the building"));
            if (!started.get()) {
                started.set(true);
                BuildSpotsGameTest.offThread(() -> AgentContext.with("gt-rs-move", () -> {
                    try {
                        out.set(moveTheLever(level, p, id));
                    } catch (Throwable t) {
                        out.set("threw " + t);
                    }
                    return null;
                }));
            }
            helper.assertTrue(out.get() != null, Component.literal("waiting for the steps"));
            if (!out.get().isEmpty()) {
                throw helper.assertionException(out.get());
            }
        });
    }

    static String moveTheLever(ServerLevel level, ServerPlayer p, String id) throws Exception {
        ToolResult r = mech("{\"mechanism\":\"piston_door\",\"on\":\"close\",\"at\":\"" + id + ":front\",\"controls\":"
                + "[{\"kind\":\"lever\",\"at\":\"" + id + ":front\"}]}");
        if (r.isError()) {
            return "door: " + r.text();
        }
        String mid = BuildMechanismGameTest.builtId(r.text());
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("a lever at (-?\\d+) (-?\\d+) (-?\\d+)(: [^\\n]+)?")
                .matcher(r.text());
        if (!m.find()) {
            return "no lever in: " + r.text();
        }
        if (m.group(4) == null) {
            return "the reply does not say where the lever is: " + r.text();
        }
        BlockPos old = new BlockPos(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        MechanismStore.Entry entry = AgentBridge.onServer(() -> MechanismStore.get(level, mid), 10_000L);
        BlockPos doorway = null;
        for (MechanismWorld.Placed pl : entry.journal()) {
            int dy = pl.pos().getY() - old.getY();
            if (dy >= 0 && dy <= 2 && Math.abs(pl.pos().getX() - old.getX()) <= 6 && Math.abs(pl.pos().getZ() - old.getZ()) <= 6
                    && level.getBlockState(pl.pos()).isAir()) {
                doorway = pl.pos();       // an open doorway cell (the door rests open: a switch shuts it)
                break;
            }
        }
        if (doorway == null) {
            return "no open doorway cell found";
        }
        BlockPos doorCell = doorway;
        // he breaks the lever: in creative it comes to his hand, named for the door
        String broke = AgentBridge.onServer(() -> {
            p.setGameMode(net.minecraft.world.level.GameType.CREATIVE);
            p.getInventory().clearContent();
            p.snapTo(old.getX() + 0.5, old.getY(), old.getZ() - 1.5, 0f, 30f);
            p.gameMode.destroyBlock(old);
            if (!level.getBlockState(old).isAir()) {
                return "the lever is still there after breaking it";
            }
            for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
                var st = p.getInventory().getItem(i);
                var d = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
                if (st.is(net.minecraft.world.item.Items.LEVER) && d != null && d.contains(MechanismSwitches.KEY)) {
                    p.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, st.copy());
                    return "";
                }
            }
            return "no switch item reached his hand";
        }, 10_000L);
        if (!broke.isEmpty()) {
            return broke;
        }
        // he puts it down on the ground three blocks along
        BlockPos ground = old.offset(-3, -1, 0);
        String placed = AgentBridge.onServer(() -> {
            p.snapTo(ground.getX() + 0.5, ground.getY() + 1, ground.getZ() - 1.5, 0f, 40f);
            var hit = new net.minecraft.world.phys.BlockHitResult(net.minecraft.world.phys.Vec3.atCenterOf(ground)
                    .add(0, 0.5, 0), net.minecraft.core.Direction.UP, ground, false);
            p.gameMode.useItemOn(p, level, p.getMainHandItem(), net.minecraft.world.InteractionHand.MAIN_HAND, hit);
            return level.getBlockState(ground.above()).is(Blocks.LEVER) ? "" : "no lever was placed: "
                    + level.getBlockState(ground.above());
        }, 10_000L);
        if (!placed.isEmpty()) {
            return placed;
        }
        BlockPos now = ground.above();
        // he pulls it there, and the door shuts
        AgentBridge.onServer(() -> {
            var st = level.getBlockState(now);
            ((net.minecraft.world.level.block.LeverBlock) st.getBlock()).pull(st, level, now, null);
            return null;
        }, 10_000L);
        boolean shut = false;
        for (int i = 0; i < 60 && !shut; i++) {
            Thread.sleep(100);
            shut = AgentBridge.onServer(() -> !level.getBlockState(doorCell).isAir(), 5_000L);
        }
        if (!shut) {
            return "the moved lever was pulled and the door did not shut";
        }
        MechanismStore.Entry after = AgentBridge.onServer(() -> MechanismStore.get(level, mid), 10_000L);
        if (!after.controls().contains(now)) {
            return "the mechanism's record does not name the new place: " + after.controls();
        }
        new com.moddingfromamod.agent.tools.RemoveMechanismTool().call(JsonParser.parseString(
                "{\"id\":\"" + mid + "\"}").getAsJsonObject());
        boolean gone = AgentBridge.onServer(() -> level.getBlockState(now).isAir(), 10_000L);
        return gone ? "" : "taking the door out left the moved lever behind";
    }
}
