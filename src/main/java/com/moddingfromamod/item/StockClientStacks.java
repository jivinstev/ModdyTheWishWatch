package com.moddingfromamod.item;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import com.moddingfromamod.datapack.VanillaCarrier;
import io.netty.buffer.Unpooled;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.component.ItemContainerContents;
import net.minecraft.world.item.component.UseRemainder;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Every stack Moddy hands out is one a stock 1.21.8 client can read.</b>
 *
 * <p>A stock client knows only Minecraft's own registry entries. A stack whose item, whose data component type, or
 * whose nested item (a container's, a bundle's, a crossbow's, a use remainder) is one the mod registered is written
 * to the network by a numeric id the client does not have. The client fails to decode the whole packet and
 * disconnects: "Failed to decode packet 'clientbound/minecraft:container_set_content'", caused by "No value with id
 * 1419". Every stock client that sees the stack (in his hand, on the floor, in a display) goes with it, and the
 * holder cannot rejoin while it is in his inventory.
 *
 * <p>Measured on 2026-12-09: the Magician's "magic wand that shoots sparkly fireworks" was a hand-written
 * {@code author_datapack} whose give line named {@code moddingfromamod:wish_item} directly. {@code make_item}'s lines
 * resolve that id to the vanilla carrier ({@code datapack.ItemBase#id}); a hand-written line never passed through
 * it. The text is now corrected at {@code wish.CommandDialect}; this class is the guard on the STACK, for whatever
 * text or code slips past that:
 *
 * <ul>
 *   <li>{@link #problems} says what a stock client could not read, for a check and a test;</li>
 *   <li>{@link #clean} makes a stack it can read: the mod's wish item rides the carrier whenever the carrier route is
 *       on (for every player, as {@code make_item}'s stacks already do), and for a stock client any other mod item
 *       becomes the carrier, and mod component types and unreadable nested stacks are dropped;</li>
 *   <li>{@code item.delivery.WishDelivery#give} cleans every stack before it lands, and {@code wish.reveal.Fx#item}
 *       every stack it shows;</li>
 *   <li>{@link #onJoin} cleans a stock client's inventory, ender chest and Wish Bag before the first inventory packet
 *       is sent, so a player already stuck with such a stack gets back in. A client with the mod is left alone on
 *       join: it reads every stack the server has.</li>
 * </ul>
 */
@EventBusSubscriber
public final class StockClientStacks {

    private static final Logger LOG = LoggerFactory.getLogger("mfam-stock-stacks");

    /** The only namespace a stock client's registries hold. */
    public static final String VANILLA = Identifier.DEFAULT_NAMESPACE;

    /**
     * <b>The most bytes one stack may take on the wire.</b> A client refuses a packet over 8 MiB uncompressed, and
     * the inventory packet carries 46 slots and the cursor: 8 MiB / 47 is about 178 KiB, so 128 KiB leaves room. A
     * bigger stack is shrunk to its look ({@link #lookOnly}).
     */
    public static final int MAX_STACK_BYTES = 128 * 1024;

    private StockClientStacks() {
    }

    // ── the check ────────────────────────────────────────────────────────────────────────────

    /** Everything about this stack a stock client could not read, or empty. Size is not checked without registries. */
    public static List<String> problems(ItemStack stack, RegistryAccess registries) {
        List<String> out = new ArrayList<>();
        collect(stack, "", out);
        if (out.isEmpty() && registries != null && !stack.isEmpty()) {
            int bytes = wireBytes(stack, registries);
            if (bytes < 0) {
                out.add("the stack does not encode for the network");
            } else if (bytes > MAX_STACK_BYTES) {
                out.add("the stack takes " + bytes + " bytes on the wire (most is " + MAX_STACK_BYTES + ")");
            }
        }
        return out;
    }

    private static void collect(ItemStack stack, String where, List<String> out) {
        if (stack == null || stack.isEmpty()) {
            return;
        }
        Identifier item = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!VANILLA.equals(item.getNamespace())) {
            out.add(where + "item " + item + " is not in a stock client's registry");
        }
        for (Map.Entry<DataComponentType<?>, Optional<?>> e : stack.getComponentsPatch().entrySet()) {
            Identifier type = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(e.getKey());
            if (type == null || !VANILLA.equals(type.getNamespace())) {
                out.add(where + "component " + type + " is not in a stock client's registry");
            }
        }
        int i = 0;
        for (ItemStack inner : nested(stack)) {
            collect(inner, where + "inside[" + (i++) + "] ", out);
        }
    }

    /** The stacks this stack carries in its components, in order. */
    private static List<ItemStack> nested(ItemStack stack) {
        List<ItemStack> out = new ArrayList<>();
        ItemContainerContents container = stack.get(DataComponents.CONTAINER);
        if (container != null) {
            container.nonEmptyItems().forEach(t -> out.add(t.create()));
        }
        BundleContents bundle = stack.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            bundle.itemCopyStream().forEach(out::add);
        }
        ChargedProjectiles charged = stack.get(DataComponents.CHARGED_PROJECTILES);
        if (charged != null) {
            out.addAll(charged.itemCopies());
        }
        UseRemainder remainder = stack.get(DataComponents.USE_REMAINDER);
        if (remainder != null) {
            out.add(remainder.convertInto().create());
        }
        return out;
    }

    /** How many bytes the stack takes in an inventory packet to a stock client, or -1 if it does not encode. */
    public static int wireBytes(ItemStack stack, RegistryAccess registries) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries, ConnectionType.OTHER);
        try {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
            return buf.readableBytes();
        } catch (RuntimeException e) {
            return -1;
        } finally {
            buf.release();
        }
    }

    /**
     * The stack as a stock client would read it: encoded and decoded through the network codec, as an inventory
     * packet to a client without the mod carries it. A GameTest's round trip.
     */
    public static ItemStack roundTrip(ItemStack stack, RegistryAccess registries) {
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), registries, ConnectionType.OTHER);
        try {
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, stack);
            return ItemStack.OPTIONAL_STREAM_CODEC.decode(buf);
        } finally {
            buf.release();
        }
    }

    // ── the cleaning ─────────────────────────────────────────────────────────────────────────

    /** Is this the mod's own wish item (the one the carrier route stands in for)? */
    static boolean isModWishItem(ItemStack stack) {
        return !stack.isEmpty() && ModItems.WISH_ITEM.get() == stack.getItem();
    }

    /**
     * A stack this player's client can read. The same instance when nothing needs changing; otherwise a new stack
     * of the same count, and {@code stack} is left as it was.
     *
     * @param stockClient true when a client without the mod will see it (the receiver's, or anyone's for a stack
     *                    shown in the world)
     */
    public static ItemStack clean(ItemStack stack, boolean stockClient, RegistryAccess registries) {
        if (stack == null || stack.isEmpty()) {
            return stack;
        }
        boolean wishItem = VanillaCarrier.enabled() && isModWishItem(stack);
        if (!wishItem && (!stockClient || problems(stack, registries).isEmpty())) {
            return stack;
        }
        ItemStack out = stack;
        if (wishItem || (stockClient && !VANILLA.equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace()))) {
            out = onCarrier(stack);
        }
        if (stockClient) {
            out = withoutModParts(out, registries);
            if (registries != null && wireBytes(out, registries) > MAX_STACK_BYTES) {
                out = lookOnly(out);
            }
        }
        return out;
    }

    /** The same stack on the vanilla carrier: every component kept, its picture named, as {@code make_item} mints it. */
    static ItemStack onCarrier(ItemStack stack) {
        int max = stack.getMaxStackSize();
        ItemStack out = stack.transmuteCopy(Items.LEATHER_HORSE_ARMOR, stack.getCount());
        // The wish item's behaviour answers on the carrier only through the right-click bridge, which asks for
        // WishItem.CARRIER (VanillaCarrierAbilities.isCarrier): stamp it, as make_item's give line does, or the item
        // lands readable and does nothing. Only for a wish item that carries wish data; any other mod item is a keepsake.
        if (isModWishItem(stack) && out.has(DataComponents.CUSTOM_DATA)) {
            net.minecraft.world.item.component.CustomData.update(DataComponents.CUSTOM_DATA, out,
                    tag -> tag.putBoolean(WishItem.CARRIER, true));
        }
        if (out.getMaxStackSize() < max && !out.has(DataComponents.MAX_DAMAGE)) {
            out.set(DataComponents.MAX_STACK_SIZE, Math.min(99, max));
        }
        CustomModelData cmd = out.get(DataComponents.CUSTOM_MODEL_DATA);
        if (cmd != null && com.moddingfromamod.compat.ModelData.itemModelOf(out) == null) {
            String model = com.moddingfromamod.pack.NativeItemModels.forNumber(com.moddingfromamod.compat.ModelData.id(cmd));
            if (model != null) {
                out.set(DataComponents.ITEM_MODEL, Identifier.parse(model));
            }
        }
        return out;
    }

    /** A copy with no mod component type and every nested stack cleaned for a stock client. */
    private static ItemStack withoutModParts(ItemStack stack, RegistryAccess registries) {
        ItemStack out = stack;
        for (Map.Entry<DataComponentType<?>, Optional<?>> e : stack.getComponentsPatch().entrySet()) {
            Identifier type = BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(e.getKey());
            if (type == null || !VANILLA.equals(type.getNamespace())) {
                out = out == stack ? stack.copy() : out;
                out.remove(e.getKey());
            }
        }
        ItemContainerContents container = out.get(DataComponents.CONTAINER);
        if (container != null) {
            List<ItemStack> was = container.allItemsCopyStream().toList();
            List<ItemStack> now = cleanAll(was, registries);
            if (now != null) {
                out = out == stack ? stack.copy() : out;
                out.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(now));
            }
        }
        BundleContents bundle = out.get(DataComponents.BUNDLE_CONTENTS);
        if (bundle != null) {
            List<ItemStack> was = new ArrayList<>();
            bundle.itemCopyStream().forEach(was::add);
            List<ItemStack> now = cleanAll(was, registries);
            if (now != null) {
                out = out == stack ? stack.copy() : out;
                out.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(templates(now)));
            }
        }
        ChargedProjectiles charged = out.get(DataComponents.CHARGED_PROJECTILES);
        if (charged != null) {
            List<ItemStack> now = cleanAll(charged.itemCopies(), registries);
            if (now != null) {
                out = out == stack ? stack.copy() : out;
                out.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.ofNonEmpty(now));
            }
        }
        UseRemainder remainder = out.get(DataComponents.USE_REMAINDER);
        if (remainder != null) {
            ItemStack was = remainder.convertInto().create();
            ItemStack now = clean(was, true, registries);
            if (now != was) {
                out = out == stack ? stack.copy() : out;
                if (now.isEmpty()) {
                    out.remove(DataComponents.USE_REMAINDER);
                } else {
                    out.set(DataComponents.USE_REMAINDER, new UseRemainder(ItemStackTemplate.fromNonEmptyStack(now)));
                }
            }
        }
        return out;
    }

    /** The non-empty stacks as templates, the form a bundle holds on this version. */
    private static List<ItemStackTemplate> templates(List<ItemStack> stacks) {
        List<ItemStackTemplate> out = new ArrayList<>(stacks.size());
        for (ItemStack s : stacks) {
            if (!s.isEmpty()) {
                out.add(ItemStackTemplate.fromNonEmptyStack(s));
            }
        }
        return out;
    }

    /** Each stack cleaned for a stock client, or null when none changed. */
    private static List<ItemStack> cleanAll(List<ItemStack> stacks, RegistryAccess registries) {
        List<ItemStack> out = new ArrayList<>(stacks.size());
        boolean changed = false;
        for (ItemStack s : stacks) {
            ItemStack c = clean(s, true, registries);
            changed |= c != s;
            out.add(c);
        }
        return changed ? out : null;
    }

    /** Only what a stack LOOKS like: its item, count, name, lore, picture, colour and glint. For an oversized one. */
    static ItemStack lookOnly(ItemStack stack) {
        ItemStack out = new ItemStack(stack.getItem(), stack.getCount());
        copy(stack, out, DataComponents.CUSTOM_NAME);
        copy(stack, out, DataComponents.ITEM_NAME);
        copy(stack, out, DataComponents.LORE);
        copy(stack, out, DataComponents.ITEM_MODEL);
        copy(stack, out, DataComponents.CUSTOM_MODEL_DATA);
        copy(stack, out, DataComponents.DYED_COLOR);
        copy(stack, out, DataComponents.ENCHANTMENT_GLINT_OVERRIDE);
        copy(stack, out, DataComponents.MAX_STACK_SIZE);
        return out;
    }

    private static <T> void copy(ItemStack from, ItemStack to, DataComponentType<T> type) {
        T value = from.get(type);
        if (value != null) {
            to.set(type, value);
        }
    }

    // ── a player already holding one ─────────────────────────────────────────────────────────

    /**
     * Does a client without the mod play as this player? The item pack's question ({@code Send.drawsArtFromJar}): a
     * client that draws Moddy's art from its own jar has the mod's registries too.
     */
    public static boolean isStockClient(ServerPlayer player) {
        if (player == null || com.moddingfromamod.net.Send.drawsArtFromJar(player)) {
            return false;
        }
        var server = player.level().getServer();
        // The integrated server's own host plays in the game the mod runs in (the item pack's D32).
        return server == null || server.isDedicatedServer() || !server.isSingleplayerOwner(player.nameAndId());
    }

    /** Is anyone on this server playing on a stock client? Who sees a stack shown in the world. */
    public static boolean anyStockClient(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return false;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (isStockClient(p)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Clean everything he carries: his inventory (armour and offhand included), his ender chest and his Wish Bag.
     *
     * @return how many stacks changed
     */
    public static int cleanPlayer(ServerPlayer player, boolean stockClient) {
        RegistryAccess registries = player.level().registryAccess();
        int n = cleanContainer(player.getInventory(), stockClient, registries)
                + cleanContainer(player.getEnderChestInventory(), stockClient, registries);
        var server = player.level().getServer();
        if (server != null) {
            n += com.moddingfromamod.bag.WishBagService.restyle(server, player.getUUID(),
                    s -> clean(s, stockClient, registries));
        }
        return n;
    }

    private static int cleanContainer(Container container, boolean stockClient, RegistryAccess registries) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) {
            ItemStack was = container.getItem(i);
            ItemStack now = clean(was, stockClient, registries);
            if (now != was) {
                container.setItem(i, now);
                n++;
            }
        }
        return n;
    }

    /**
     * <b>On join, before his inventory is sent.</b> NeoForge posts this event with the joining player inside
     * {@code PlayerList.placeNewPlayer}, after his save is loaded and his connection is known, and before
     * {@code initInventoryMenu} sends his inventory and {@code addNewPlayer} shows his held item to everyone else.
     * The join's own "player logged in" event is too late: the inventory packet that disconnects him has gone. A
     * resync ({@code /reload}) posts it with no player, and is left alone. Only a stock client's stacks change.
     */
    @SubscribeEvent
    public static void onJoin(OnDatapackSyncEvent event) {
        ServerPlayer player = event.getPlayer();
        if (player == null || !isStockClient(player)) {
            return;                 // a resync, or a client with the mod: it reads every stack the server has
        }
        try {
            int n = cleanPlayer(player, true);
            if (n > 0) {
                LOG.warn("{} stack(s) {} carried were changed so his client can read them",
                        n, player.getScoreboardName());
            }
        } catch (RuntimeException e) {
            // A join must never fail on this; the worst case is the disconnect this exists to prevent.
            LOG.error("could not check {}'s stacks on join", player.getScoreboardName(), e);
        }
    }
}
