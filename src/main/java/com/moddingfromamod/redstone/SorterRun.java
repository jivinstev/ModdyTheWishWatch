package com.moddingfromamod.redstone;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.phys.AABB;

/**
 * A sorter ({@link Sorter}) at work: one stack at a time out of the way in, into the chest whose item frame shows it, or
 * the last chest when none does. Stored as one of its mechanism's logic entries:
 * {@code {"sorter":{"in":[x,y,z],"chests":[[x,y,z],…],"items":["minecraft:diamond",…],"rest":[x,y,z],"front":"north"}}}.
 */
public final class SorterRun {

    /** The tag on a sorter's item frames, so taking the sorter away takes them too. */
    public static final String FRAME_TAG = "moddy_mechanism_frame";

    private SorterRun() {
    }

    public static boolean is(JsonObject logic) {
        return logic.has("sorter");
    }

    /** One step: moves at most one stack. Server thread. */
    public static void step(ServerLevel level, JsonObject s) {
        BlockPos in = MechanismLogic.pos(s.get("in"));
        if (!level.isLoaded(in) || !(level.getBlockEntity(in) instanceof Container src)) {
            return;
        }
        for (int i = 0; i < src.getContainerSize(); i++) {
            ItemStack st = src.getItem(i);
            if (st.isEmpty()) {
                continue;
            }
            BlockPos to = target(level, s, BuiltInRegistries.ITEM.getKey(st.getItem()).toString());
            if (!level.isLoaded(to) || !(level.getBlockEntity(to) instanceof Container dst)) {
                continue;
            }
            ItemStack left = HopperBlockEntity.addItem(src, dst, st.copy(), null);
            if (left.getCount() != st.getCount()) {
                src.setItem(i, left);
                src.setChanged();
                return;
            }
        }
    }

    /** The chest an item goes to: the first whose frame (or, with no frame item, its own kind) is that item. */
    static BlockPos target(ServerLevel level, JsonObject s, String item) {
        JsonArray chests = s.getAsJsonArray("chests");
        JsonArray items = s.getAsJsonArray("items");
        Direction front = Direction.byName(s.get("front").getAsString());
        for (int i = 0; i < chests.size(); i++) {
            BlockPos c = MechanismLogic.pos(chests.get(i));
            String kind = shown(level, c, front);
            if (kind == null) {
                kind = items.get(i).getAsString();
            }
            if (kind.equals(item)) {
                return c;
            }
        }
        return MechanismLogic.pos(s.get("rest"));
    }

    /** What the frame on the front of {@code chest} shows, or null when there is no frame or it is empty. */
    static String shown(ServerLevel level, BlockPos chest, Direction front) {
        if (front == null) {
            return null;
        }
        BlockPos at = chest.relative(front);
        List<ItemFrame> fs = level.getEntitiesOfClass(ItemFrame.class, new AABB(at),
                f -> f.getPos().equals(at) && f.getDirection() == front);
        for (ItemFrame f : fs) {
            if (!f.getItem().isEmpty()) {
                return BuiltInRegistries.ITEM.getKey(f.getItem().getItem()).toString();
            }
        }
        return null;
    }

    /** Hangs a frame showing {@code item} on the front of {@code chest}. Server thread. */
    public static void hang(ServerLevel level, BlockPos chest, Direction front, String item) {
        ItemFrame f = new ItemFrame(level, chest.relative(front), front);
        f.setItem(new ItemStack(BuiltInRegistries.ITEM.getValue(ResourceLocation.parse(item))), false);
        f.addTag(FRAME_TAG);
        level.addFreshEntity(f);
    }

    /** Takes down the frames hung round {@code positions} (a sorter being taken away). Server thread. */
    public static void unhang(ServerLevel level, List<BlockPos> positions) {
        for (BlockPos p : positions) {
            level.getEntitiesOfClass(ItemFrame.class, new AABB(p).inflate(1), f -> f.getTags().contains(FRAME_TAG))
                    .forEach(f -> f.discard());
        }
    }

    static JsonArray arr(BlockPos p) {
        JsonArray a = new JsonArray();
        a.add(p.getX());
        a.add(p.getY());
        a.add(p.getZ());
        return a;
    }

    /** The logic entry for a placed sorter. */
    public static JsonObject json(List<BlockPos> chests, List<String> items, BlockPos in, BlockPos rest, Direction front) {
        JsonObject s = new JsonObject();
        s.add("in", arr(in));
        JsonArray cs = new JsonArray();
        chests.forEach(c -> cs.add(arr(c)));
        s.add("chests", cs);
        JsonArray is = new JsonArray();
        items.forEach(is::add);
        s.add("items", is);
        s.add("rest", arr(rest));
        s.addProperty("front", front.getSerializedName());
        JsonObject o = new JsonObject();
        o.add("sorter", s);
        return o;
    }

    /** True when every element of a logic array names a rule (no sorter): for readers that only know rules. */
    public static boolean rule(JsonElement l) {
        return l.isJsonObject() && l.getAsJsonObject().has("rule");
    }
}
