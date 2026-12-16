package com.moddingfromamod.redstone;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Marker;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * <b>A child moves a switch with ordinary Minecraft.</b> A switch of a mechanism driven by the redstone engine has no
 * wire, only its marker ({@link RedstoneScript}), so it can move: breaking it drops (in creative, hands him) a lever,
 * button or plate named for its mechanism and carrying it; placing that item anywhere within {@value #REACH} blocks of
 * the mechanism makes the new block the switch (the marker moves with it, and the mechanism's record learns the new
 * place, so taking the mechanism out still finds it). A wired mechanism's switch breaks as any block does.
 */
@EventBusSubscriber
public final class MechanismSwitches {

    /** The item's custom data: {@code {moddy_switch: {mech: <id>, n: <index>}}}. */
    public static final String KEY = "moddy_switch";
    /** How far from its mechanism a moved switch may go (the engine works where chunks are loaded; he stands there). */
    public static final int REACH = 48;
    static final Pattern IN_TAG = Pattern.compile("^rs\\.m\\.([a-z0-9_]+)\\.in\\.(\\d+)$");

    private record Pending(String mech, int n, long tick) {
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    private MechanismSwitches() {
    }

    /** What a child calls a mechanism of this kind. */
    public static String label(String kind) {
        return switch (kind) {
            case "piston_door", "iron_door", "iron door" -> "door";
            case "lamps" -> "lights";
            case "dispensers" -> "dispensers";
            case "droppers" -> "droppers";
            case "note_blocks" -> "bells";
            case "song" -> "song";
            case "gate" -> "gate";
            case "trap_floor", "trap floor" -> "trap";
            case "hidden_stairs", "hidden stairs" -> "hidden stairs";
            case "alarm" -> "alarm";
            case "sorter" -> "sorter";
            case "farm" -> "farm";
            default -> kind.replace('_', ' ');
        };
    }

    /** The switch item: the block he broke, named for its mechanism, carrying which mechanism and which switch. */
    public static ItemStack stack(BlockState switchBlock, String mech, int n, String label) {
        ItemStack s = new ItemStack(switchBlock.getBlock().asItem());
        s.set(DataComponents.CUSTOM_NAME, Component.literal("Switch for the " + label)
                .setStyle(Style.EMPTY.withColor(ChatFormatting.GOLD).withItalic(false)));
        s.set(DataComponents.LORE, new ItemLore(List.of(Component.literal("Put it down anywhere near the " + label
                + " to move its switch there.").setStyle(Style.EMPTY.withColor(ChatFormatting.GRAY).withItalic(false)))));
        CompoundTag inner = new CompoundTag();
        inner.putString("mech", mech);
        inner.putInt("n", n);
        CompoundTag tag = new CompoundTag();
        tag.put(KEY, inner);
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        return s;
    }

    /** The switch's marker at {@code pos} (a driven mechanism's switch), or null. */
    static Marker switchMarker(ServerLevel level, BlockPos pos) {
        for (Marker m : level.getEntitiesOfClass(Marker.class, new AABB(pos),
                x -> x.getTags().contains(RedstoneScript.IN) && !x.getTags().contains(RedstoneScript.SCRIPT))) {
            return m;
        }
        return null;
    }

    /** {mech id, index} from a switch marker's tags, or null. */
    static Object[] which(Marker m) {
        for (String t : m.getTags()) {
            Matcher x = IN_TAG.matcher(t);
            if (x.matches()) {
                return new Object[] {x.group(1), Integer.parseInt(x.group(2))};
            }
        }
        return null;
    }

    static boolean isSwitch(BlockState s) {
        return s.getBlock() instanceof LeverBlock || s.getBlock() instanceof ButtonBlock
                || s.getBlock() instanceof BasePressurePlateBlock;
    }

    @SubscribeEvent
    public static void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || event.getPlayer() == null) {
            return;
        }
        BlockPos pos = event.getPos().immutable();
        BlockState st = event.getState();
        if (!isSwitch(st)) {
            return;
        }
        Marker m = switchMarker(level, pos);
        Object[] w = m == null ? null : which(m);
        if (w == null) {
            return;                                // not a driven mechanism's switch: an ordinary block
        }
        String mech = (String) w[0];
        MechanismStore.Entry e = MechanismStore.get(level, mech);
        if (e == null) {
            return;
        }
        event.setCanceled(true);                   // our drop instead of the plain one
        level.levelEvent(2001, pos, Block.getId(st));
        level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
        String label = label(e.kind());
        ItemStack s = stack(st, mech, (Integer) w[1], label);
        Player p = event.getPlayer();
        if (p.isCreative() && p instanceof net.minecraft.server.level.ServerPlayer sp) {
            // his own doing, as breaking any block is: the hotbar, his inventory, then his feet; no undo, no Moddy line
            com.moddingfromamod.item.delivery.WishDelivery.give(sp, s, "",
                    com.moddingfromamod.item.delivery.DeliveryPlan.Kind.BEHAVIOUR, false);
        } else {
            Block.popResource(level, pos, s);
        }
        p.displayClientMessage(Component.literal("You took the switch for the " + label + ". Put it down anywhere near the "
                + label + " to move it there."), false);
    }

    /** The right-click that places a switch item: remembered for the placement that follows in the same tick. */
    @SubscribeEvent
    public static void onUse(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        CustomData data = event.getItemStack().get(DataComponents.CUSTOM_DATA);
        if (data == null || !data.contains(KEY)) {
            return;
        }
        CompoundTag inner = data.copyTag().getCompoundOrEmpty(KEY);
        PENDING.put(event.getEntity().getUUID(), new Pending(inner.getStringOr("mech", ""), inner.getIntOr("n", -1),
                level.getGameTime()));
    }

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ServerPlayer p)) {
            return;
        }
        Pending pd = PENDING.remove(p.getUUID());
        if (pd == null || level.getGameTime() - pd.tick() > 2 || pd.n() < 0 || !isSwitch(event.getPlacedBlock())) {
            return;
        }
        MechanismStore.Entry e = MechanismStore.get(level, pd.mech());
        if (e == null) {
            p.displayClientMessage(Component.literal("That switch's mechanism is gone, so it is an ordinary switch now."),
                    false);
            return;
        }
        String label = label(e.kind());
        BlockPos at = event.getPos().immutable();
        double nearest = Double.MAX_VALUE;
        for (MechanismWorld.Placed pl : e.journal()) {
            nearest = Math.min(nearest, pl.pos().distSqr(at));
        }
        if (nearest > (double) REACH * REACH) {
            event.setCanceled(true);
            p.displayClientMessage(Component.literal("That is too far from the " + label + ". Put its switch within "
                    + REACH + " blocks of it."), false);
            return;
        }
        Marker m = null;
        String tag = RedstoneScript.inTag(pd.mech(), pd.n());
        for (var x : level.getAllEntities()) {
            if (x instanceof Marker mk && mk.getTags().contains(tag)) {
                m = mk;
                break;
            }
        }
        if (m == null) {
            event.setCanceled(true);
            p.displayClientMessage(Component.literal("Go back near the " + label + " and put its switch down there."),
                    false);
            return;
        }
        m.setPos(at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5);
        MechanismStore.moveControl(level, pd.mech(), pd.n(), at, event.getBlockSnapshot().getState());
        p.displayClientMessage(Component.literal("That is the switch for the " + label + " now."), false);
    }
}
