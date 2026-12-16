package com.moddingfromamod.redstone;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.entity.HopperBlockEntity;

/**
 * A farm ({@link Farm}) at work: whatever is ripe is cut, a crop replanted, and what it gives goes into the farm's
 * chest (what does not fit lands on top of it). With a lever, only while the lever is on. Stored as one of its
 * mechanism's logic entries: {@code {"farm":{"crop":"WHEAT","plants":[[x,y,z],…],"chest":[x,y,z],"lever":[x,y,z]}}}
 * ({@code lever} only when it has one).
 */
public final class FarmRun {

    private FarmRun() {
    }

    public static boolean is(JsonObject logic) {
        return logic.has("farm");
    }

    /** One step: cuts what is ripe now. Server thread. Returns how many plants it cut. */
    public static int step(ServerLevel level, JsonObject f) {
        BlockPos chest = MechanismLogic.pos(f.get("chest"));
        if (!level.isLoaded(chest)) {
            return 0;
        }
        if (f.has("lever")) {
            BlockPos lp = MechanismLogic.pos(f.get("lever"));
            BlockState ls = level.getBlockState(lp);
            if (!level.isLoaded(lp) || !ls.hasProperty(BlockStateProperties.POWERED)
                    || !ls.getValue(BlockStateProperties.POWERED)) {
                return 0;
            }
        }
        Farm.Crop crop = Farm.Crop.valueOf(f.get("crop").getAsString());
        List<ItemStack> got = new ArrayList<>();
        int cut = 0;
        for (var pe : f.getAsJsonArray("plants")) {
            BlockPos p = MechanismLogic.pos(pe);
            if (!level.isLoaded(p)) {
                continue;
            }
            if (harvest(level, p, crop, got)) {
                cut++;
            }
        }
        if (!got.isEmpty()) {
            store(level, chest, got);
        }
        return cut;
    }

    /** Cuts the plant at {@code p} when it is ripe, adding what it gives to {@code got}. */
    static boolean harvest(ServerLevel level, BlockPos p, Farm.Crop crop, List<ItemStack> got) {
        BlockState s = level.getBlockState(p);
        switch (crop.way) {
            case CROP -> {
                if (!(s.getBlock() instanceof CropBlock cb) || !cb.isMaxAge(s)) {
                    return false;
                }
                List<ItemStack> drops = new ArrayList<>(Block.getDrops(s, level, p, null));
                // one seed goes back in the ground
                take(drops, cb.asItem());
                got.addAll(drops);
                level.setBlock(p, cb.getStateForAge(0), Block.UPDATE_ALL);
                return true;
            }
            case STALK -> {
                Block stalk = crop == Farm.Crop.BAMBOO ? Blocks.BAMBOO : Blocks.SUGAR_CANE;
                if (level.getBlockState(p.above()).getBlock() != stalk) {
                    return false;
                }
                int top = 1;
                while (top < 24 && level.getBlockState(p.above(top + 1)).getBlock() == stalk) {
                    top++;
                }
                // from the top down, so nothing above a cut block breaks loose and falls
                for (int y = top; y >= 1; y--) {
                    BlockPos q = p.above(y);
                    got.addAll(Block.getDrops(level.getBlockState(q), level, q, null));
                    level.setBlock(q, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                }
                return true;
            }
            case GOURD -> {
                Block fruit = crop == Farm.Crop.MELON ? Blocks.MELON : Blocks.PUMPKIN;
                boolean any = false;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos q = p.relative(d);
                    BlockState qs = level.getBlockState(q);
                    if (qs.getBlock() == fruit) {
                        got.addAll(Block.getDrops(qs, level, q, null));
                        level.setBlock(q, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
                        any = true;
                    }
                }
                return any;
            }
            default -> {
                return false;
            }
        }
    }

    static void take(List<ItemStack> drops, Item item) {
        for (ItemStack st : drops) {
            if (st.is(item)) {
                st.shrink(1);
                return;
            }
        }
    }

    static void store(ServerLevel level, BlockPos chest, List<ItemStack> got) {
        Container dst = level.getBlockEntity(chest) instanceof Container c ? c : null;
        for (ItemStack st : got) {
            if (st.isEmpty()) {
                continue;
            }
            ItemStack left = dst == null ? st : HopperBlockEntity.addItem(null, dst, st, null);
            if (!left.isEmpty()) {
                Containers.dropItemStack(level, chest.getX() + .5, chest.getY() + 2.2, chest.getZ() + .5, left);
            }
        }
    }

    /** The logic entry for a placed farm. */
    public static JsonObject json(Farm.Crop crop, List<BlockPos> plants, BlockPos chest, BlockPos lever) {
        JsonObject f = new JsonObject();
        f.addProperty("crop", crop.name());
        JsonArray ps = new JsonArray();
        plants.forEach(p -> ps.add(SorterRun.arr(p)));
        f.add("plants", ps);
        f.add("chest", SorterRun.arr(chest));
        if (lever != null) {
            f.add("lever", SorterRun.arr(lever));
        }
        JsonObject o = new JsonObject();
        o.add("farm", f);
        return o;
    }

    /** Makes the plant at {@code p} ripe (a test or a grader standing in for time). Server thread. */
    public static void ripen(ServerLevel level, BlockPos p, Farm.Crop crop) {
        BlockState s = level.getBlockState(p);
        switch (crop.way) {
            case CROP -> {
                if (s.getBlock() instanceof CropBlock cb) {
                    level.setBlock(p, cb.getStateForAge(cb.getMaxAge()), Block.UPDATE_ALL);
                }
            }
            case STALK -> {
                Block stalk = crop == Farm.Crop.BAMBOO ? Blocks.BAMBOO : Blocks.SUGAR_CANE;
                if (crop == Farm.Crop.BAMBOO && s.getBlock() != Blocks.BAMBOO) {
                    level.setBlock(p, Blocks.BAMBOO.defaultBlockState(), Block.UPDATE_ALL);
                }
                if (level.getBlockState(p.above()).isAir()) {
                    level.setBlock(p.above(), stalk.defaultBlockState(), Block.UPDATE_ALL);
                }
            }
            case GOURD -> {
                Block fruit = crop == Farm.Crop.MELON ? Blocks.MELON : Blocks.PUMPKIN;
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos q = p.relative(d);
                    BlockState below = level.getBlockState(q.below());
                    if (level.getBlockState(q).isAir() && (below.is(Blocks.DIRT) || below.is(Blocks.GRASS_BLOCK)
                            || below.is(Blocks.FARMLAND))) {
                        level.setBlock(q, fruit.defaultBlockState(), Block.UPDATE_ALL);
                        return;
                    }
                }
            }
            default -> {
            }
        }
    }
}
