package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.ModdingFromAModMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * <b>A real mob summoned for a wish waits, hidden, for the creature handoff's lock</b>.
 *
 * <p>A wish can summon plain mobs ({@code summon minecraft:pig}), run by {@code run_command} (a Builder make, the
 * Magician) or by a served wish's plan at its reveal's climax. In the evolved look the mob must not stand there before
 * the handoff's shards have orbited and closed in; it appears at the lock and takes over with its own AI. Every kind
 * of mob is treated the same. So while a wish's summon runs, its pillar arms a watch at
 * its spot: a mob of a type the commands summon that joins fresh within {@link #REACH} blocks is hidden (invisible,
 * no AI, silent) and handed to the creature handoff ({@link Reveals#arrived}), which shows it at the lock.
 *
 * <p><b>A hidden mob is never left hidden.</b> The handoff shows it when it locks or ends for any reason; a mob still
 * hidden {@link #MAX_HIDDEN} ticks later is shown anyway; one saved hidden with its chunk (or a server stop) carries
 * {@link #HIDDEN_TAG} and is shown when it loads again. With the classic pillar ({@code reveal.pillar=classic}) nothing
 * is armed and nothing is hidden.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class SummonWatch {

    /** How far from the wish's spot a summoned mob is still the wish's. */
    static final double REACH = 6;
    /** The longest a mob is kept hidden, whatever else happens (10 s). */
    static final int MAX_HIDDEN = 200;
    /** On a mob hidden for its assembly, so a copy saved that way is shown when it loads. */
    public static final String HIDDEN_TAG = "moddy_wish_assembling";

    /** One wish's armed watch: where, which mob types, whose. */
    record Watch(UUID wishId, UUID owner, ServerLevel level, double x, double y, double z, List<String> types) {
    }

    private static final Map<UUID, Watch> ARMED = new ConcurrentHashMap<>();
    /** Each hidden mob: its world and the tick by which it is shown anyway. */
    private record Hidden(ServerLevel level, long until, java.util.UUID owner) {
    }

    private static final Map<UUID, Hidden> HIDDEN = new ConcurrentHashMap<>();

    private SummonWatch() {
    }

    /** The vanilla mob types {@code commands} summon, one per summon ({@link PillarLook#summoned}). */
    public static List<String> summoned(List<String> commands) {
        return PillarLook.summoned(commands);
    }

    /**
     * Arm the watch for {@code wishId} at a spot while its {@code commands} run (any thread). Nothing is armed for the
     * classic pillar, or when the commands summon no vanilla mob.
     */
    public static void arm(UUID wishId, UUID owner, ServerLevel level, double x, double y, double z, List<String> commands) {
        List<String> types = summoned(commands);
        if (wishId == null || level == null || types.isEmpty() || !PillarLook.evolved()) {
            return;
        }
        ARMED.put(wishId, new Watch(wishId, owner, level, x, y, z, List.copyOf(types)));
    }

    /** A served wish's reveal is about to start: what its plan summons, and the watch for when it runs. */
    public static void expect(UUID wishId, UUID owner, ServerLevel level, double x, double y, double z, List<String> commands) {
        List<String> types = summoned(commands);
        if (wishId == null || types.isEmpty() || !PillarLook.evolved()) {
            return;
        }
        arm(wishId, owner, level, x, y, z, commands);
    }

    public static void disarm(UUID wishId) {
        if (wishId != null) {
            ARMED.remove(wishId);
        }
    }

    /**
     * {@code run_command} for a wish whose evolved pillar is up: the watch is armed for the call, at the pillar's spot.
     * Any thread; returns what {@code call} returns.
     */
    public static <T> T during(com.moddingfromamod.marshal.WishRun run, String tool, com.google.gson.JsonObject args,
                               java.util.function.Supplier<T> call) {
        boolean handOver = "give_items".equals(tool);
        // Cheapest first, and never a pillar class without a world: a unit test's tool call (no server) must not load
        // WishOrbs, whose blocks need a bootstrapped game.
        var server = com.moddingfromamod.agent.AgentBridge.serverOrNull();
        if (run == null || args == null || server == null
                || !(handOver || ("run_command".equals(tool) && args.has("command")))
                || !WishOrbs.shown(run.wishId())) {
            return call.get();
        }
        var spot = run.anchor();
        ServerLevel level = spot == null || server == null ? null : WishOrbs.levelOf(server, spot.dimension());
        if (level == null) {
            return call.get();
        }
        List<String> commands = new ArrayList<>();
        var c = args.get("command");
        if (c != null && c.isJsonArray()) {
            c.getAsJsonArray().forEach(e -> commands.add(e.isJsonPrimitive() ? e.getAsString() : ""));
        } else if (c != null && c.isJsonPrimitive()) {
            commands.add(c.getAsString());
        }
        boolean armed = false;
        if (!ARMED.containsKey(run.wishId())) {
            arm(run.wishId(), run.playerId(), level, spot.x() + 0.5, spot.y(), spot.z() + 0.5, commands);
            armed = ARMED.containsKey(run.wishId());
        }
        // A GIVE under the pillar (the Magician's mod sword with its own data, the Apprentice's 64 rockets through
        // give_items): what it put in his inventory, or else his Wish Bag, is what the item handoff pops out, whole.
        Snapshot before = (handOver || gives(commands)) && !server.isSameThread() && PillarLook.evolved()
                ? inventory(run.playerId()) : null;
        try {
            return call.get();
        } finally {
            if (armed) {
                ARMED.remove(run.wishId());
            }
            if (before != null) {
                server.execute(() -> {
                    var p = server.getPlayerList().getPlayer(run.playerId());
                    int slot = p == null ? -1 : gainedSlot(before.inventory(), p.getInventory());
                    net.minecraft.world.item.ItemStack got = slot < 0 ? net.minecraft.world.item.ItemStack.EMPTY
                            : gained(before.inventory(), p.getInventory());
                    boolean bag = false;
                    if (got.isEmpty() && p != null
                            && com.moddingfromamod.bag.WishBagService.size(server, p.getUUID()) > before.bag()) {
                        var contents = com.moddingfromamod.bag.WishBagService.contents(server, p.getUUID());
                        got = contents.isEmpty() ? got : contents.get(0).copy();
                        bag = !got.isEmpty();
                    }
                    // POP, SPIN, THEN GIVE: the stack is taken back out of his inventory (or bag)
                    // the moment it lands there and held by the item handoff, which gives it when it reaches his
                    // hands; whatever ends the handoff first (a cut, his leaving, a server stop) gives it too.
                    if (!got.isEmpty() && Reveals.given(run.wishId(), run.playerId(), got)) {
                        int took = bag ? com.moddingfromamod.bag.WishBagService.take(server, p.getUUID(), got, got.getCount())
                                : takeBack(p.getInventory(), slot, got);
                        if (took > 0) {
                            p.inventoryMenu.broadcastChanges();
                            Reveals.hold(run.wishId(), new Reveals.Held(run.playerId(), got.copyWithCount(took), slot, bag));
                        }
                    }
                });
            }
        }
    }

    /** Does a command list hand something over ({@code give}, {@code execute … run give}, a made item's give)? Pure. */
    static boolean gives(List<String> commands) {
        for (String c : commands) {
            String t = c == null ? "" : c.strip();
            if (t.startsWith("/")) {
                t = t.substring(1);
            }
            // a made item's own hand-over ({@code wishdatapack <id> give}) is a give too: its handoff pops the real thing
            if (t.startsWith("give ") || t.contains(" run give ")
                    || (t.startsWith("wishdatapack ") && t.endsWith(" give"))) {
                return true;
            }
        }
        return false;
    }

    /** His inventory and his Wish Bag's size, before a hand-over. */
    private record Snapshot(List<net.minecraft.world.item.ItemStack> inventory, int bag) {
    }

    /** A copy of {@code player}'s inventory and bag size, read on the server thread; null when it cannot be read. */
    private static Snapshot inventory(UUID player) {
        try {
            return com.moddingfromamod.agent.AgentBridge.onServer(() -> {
                var server = com.moddingfromamod.agent.AgentBridge.serverOrNull();
                var p = server == null || player == null ? null : server.getPlayerList().getPlayer(player);
                if (p == null) {
                    return null;
                }
                List<net.minecraft.world.item.ItemStack> out = new ArrayList<>();
                var inv = p.getInventory();
                for (int i = 0; i < inv.getContainerSize(); i++) {
                    out.add(inv.getItem(i).copy());
                }
                return new Snapshot(out, com.moddingfromamod.bag.WishBagService.size(server, player));
            });
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** The slot of the first stack that grew since {@code before}, or -1. */
    static int gainedSlot(List<net.minecraft.world.item.ItemStack> before, net.minecraft.world.Container inv) {
        for (int i = 0; i < inv.getContainerSize() && i < before.size(); i++) {
            var was = before.get(i);
            var is = inv.getItem(i);
            if (is.isEmpty()) {
                continue;
            }
            int grew = was.isEmpty() || !net.minecraft.world.item.ItemStack.isSameItemSameComponents(was, is)
                    ? is.getCount() : is.getCount() - was.getCount();
            if (grew > 0) {
                return i;
            }
        }
        return -1;
    }

    /** Take {@code got}'s count of it back out of {@code slot}; how many were taken. */
    static int takeBack(net.minecraft.world.Container inv, int slot, net.minecraft.world.item.ItemStack got) {
        if (slot < 0 || slot >= inv.getContainerSize()) {
            return 0;
        }
        var is = inv.getItem(slot);
        if (is.isEmpty() || !net.minecraft.world.item.ItemStack.isSameItemSameComponents(is, got)) {
            return 0;
        }
        int n = Math.min(is.getCount(), got.getCount());
        is.shrink(n);
        if (is.isEmpty()) {
            inv.setItem(slot, net.minecraft.world.item.ItemStack.EMPTY);
        }
        inv.setChanged();
        return n;
    }

    /** The first stack that grew since {@code before}: all of what it gained, its components kept. */
    static net.minecraft.world.item.ItemStack gained(List<net.minecraft.world.item.ItemStack> before,
                                                     net.minecraft.world.Container inv) {
        for (int i = 0; i < inv.getContainerSize() && i < before.size(); i++) {
            var was = before.get(i);
            var is = inv.getItem(i);
            if (is.isEmpty()) {
                continue;
            }
            int grew = was.isEmpty() || !net.minecraft.world.item.ItemStack.isSameItemSameComponents(was, is)
                    ? is.getCount() : is.getCount() - was.getCount();
            if (grew > 0) {
                return is.copyWithCount(grew);
            }
        }
        return net.minecraft.world.item.ItemStack.EMPTY;
    }

    @SubscribeEvent
    public static void onJoin(EntityJoinLevelEvent event) {
        Entity e = event.getEntity();
        if (event.loadedFromDisk()) {
            if (Fx.has(e, HIDDEN_TAG)) {
                show(e);      // saved while it waited for its assembly: never left hidden
            }
            return;
        }
        if (ARMED.isEmpty() || !(e instanceof Mob) || event.getLevel().isClientSide()) {
            return;
        }
        String type = Fx.typeId(e);
        for (Watch w : ARMED.values()) {
            if (w.level() != event.getLevel() || !w.types().contains(type)) {
                continue;
            }
            double dx = e.getX() - w.x(), dy = e.getY() - w.y(), dz = e.getZ() - w.z();
            if (dx * dx + dy * dy + dz * dz > REACH * REACH) {
                continue;
            }
            // a creature with an entrance of its own (a mod boss's spawn animation, a warden emerging) is never hidden:
            // its arrival plays round it while its own animation runs
            boolean own = Fx.ownEntrance(e);
            if (Reveals.arrived(w.wishId(), w.owner(), e, own) && !own) {
                hide((Mob) e, w.level(), w.owner());
            }
            return;
        }
    }

    /**
     * Hide a mob until its assembly locks. The invisibility is an EFFECT, not only the flag: a new mob's first tick
     * recomputes the flag from its effects ({@code LivingEntity.updateInvisibilityStatus}) and would show it again at
     * once (filmed: the snow golem stood in the middle of its own orbiting parts). The effect also wears off by itself
     * after {@link #MAX_HIDDEN}, whatever else fails.
     */
    static void hide(Mob m, ServerLevel level) {
        hide(m, level, null);
    }

    /** As {@link #hide(Mob, ServerLevel)}, for {@code owner}'s wish. */
    static void hide(Mob m, ServerLevel level, java.util.UUID owner) {
        m.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.INVISIBILITY,
                MAX_HIDDEN + 20, 0, false, false));
        m.setInvisible(true);
        m.setNoAi(true);
        m.setSilent(true);
        m.addTag(HIDDEN_TAG);
        HIDDEN.put(m.getUUID(), new Hidden(level, level.getGameTime() + MAX_HIDDEN, owner));
    }

    /** Show a mob that was hidden for its assembly (a no-op for one that was not). */
    static void show(Entity e) {
        if (e == null || !Fx.has(e, HIDDEN_TAG)) {
            return;
        }
        e.removeTag(HIDDEN_TAG);
        if (e instanceof Mob m) {
            m.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
            // at rest: with its AI off it did not move, but the game went on adding every push of a mob beside it to its
            // speed, and all of it at once would throw the two apart
            m.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
            m.setNoAi(false);
        }
        e.setInvisible(false);
        e.setSilent(false);
        Hidden h = HIDDEN.remove(e.getUUID());
        ArrivalCues.arrived(e, h == null ? null : h.owner());      // its arrival is over: an effect that waited for it plays now
    }

    /**
     * Let a hidden mob be seen while it stays held (no AI, silent, still this handoff's): an entrance shows it rising
     * before it lands and takes over ({@link #show}).
     */
    static void unveil(Entity e) {
        if (e instanceof Mob m && Fx.has(e, HIDDEN_TAG)) {
            m.removeEffect(net.minecraft.world.effect.MobEffects.INVISIBILITY);
            m.setInvisible(false);
        }
    }

    /** Is this mob hidden for its assembly now (Gate B)? */
    public static boolean hidden(Entity e) {
        return e != null && Fx.has(e, HIDDEN_TAG) && e.isInvisible();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (HIDDEN.isEmpty() || event.getServer().getTickCount() % 10 != 0) {
            return;
        }
        for (var en : new ArrayList<>(HIDDEN.entrySet())) {
            Hidden h = en.getValue();
            if (h.level().getGameTime() >= h.until()) {
                Entity e = h.level().getEntity(en.getKey());
                if (e != null) {
                    show(e);
                }
                HIDDEN.remove(en.getKey());
            }
        }
    }

    /** World stop or start: every hidden mob still here is shown, and every watch disarmed. */
    public static void clear() {
        for (var en : new ArrayList<>(HIDDEN.entrySet())) {
            Entity e = en.getValue().level().getEntity(en.getKey());
            if (e != null) {
                show(e);
            }
        }
        HIDDEN.clear();
        ARMED.clear();
    }
}
