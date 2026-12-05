package com.moddingfromamod.wish;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.ModdingFromAModMod;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.Snowball;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;

/**
 * <b>A held wish is thrown</b> (#203 step 4, {@code hotbar.throw}, on by default since it was measured on Java and a Bedrock phone): a use in the air throws it, and it is
 * made where it lands. The server throws it (a snowball carrying the wish's own picture, which a stock client draws
 * in flight as it draws any thrown item), the landing goes through the aim rules a look does ({@link WishThrowPlan},
 * {@link WishAimer#landNext}) and the wish fires through the very path a use takes ({@link WishHotbar#fire}).
 *
 * <p>A throw is the wish only while it is in flight from THIS server's run ({@link #IN_FLIGHT}): one that falls out of
 * the world, or is unloaded with its chunk, is lost and the use comes back, and a thrown wish found again after a
 * restart lands as a plain snowball would, making nothing (so nothing is ever made twice). A use on a block is the
 * spawn-egg form, made at that face ({@link WishHotbar#onUseOnBlock}).
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class WishThrow {

    private WishThrow() {
    }

    /** The setting: {@code on} throws a held wish; off (the default) makes it where he looks, as before. */
    public static final String KNOB = com.moddingfromamod.config.SettingsCatalog.HOTBAR_THROW;

    /**
     * The system property that sets it on a server, where the setting has no line in the server's file:
     * {@code -Dmoddingfromamod.hotbar.throw=off} (a dev run's {@code -Ptestprops="hotbar.throw=off"}). It wins over the
     * setting.
     */
    public static final String PROPERTY = "moddingfromamod.hotbar.throw";

    /** A thrown wish's tag, and what it carries. */
    static final String TAG = "mfam_thrown_wish";
    static final String RECIPE = "mfam_throw_recipe";
    static final String OWNER = "mfam_throw_owner";
    static final String LIBRARY = "mfam_throw_library";

    /** How hard it is thrown: a snowball's own speed. */
    static final float SPEED = 1.5f;

    private static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger("mfam-throw");

    /** Each thrower's last landing (the log line's twin, which a GameTest reads). */
    static final java.util.Map<UUID, WishAim.Hit> LAST_LANDING = new ConcurrentHashMap<>();

    /** The throws in flight in this run (entity ids). */
    private static final Set<UUID> IN_FLIGHT = ConcurrentHashMap.newKeySet();

    private static volatile Boolean forTest;

    /** Is throwing on? ON when unset; a server turns it off with {@code -Dmoddingfromamod.hotbar.throw=off}. */
    public static boolean on() {
        Boolean t = forTest;
        if (t != null) {
            return t;
        }
        String p = System.getProperty(PROPERTY);
        if (p != null) {
            return "on".equalsIgnoreCase(p.trim()) || "true".equalsIgnoreCase(p.trim());
        }
        return "on".equals(com.moddingfromamod.config.ModdySettings.get(KNOB).orElse("on"));
    }

    /** Test seam: on, off, or null for the setting. */
    public static void onForTest(Boolean on) {
        forTest = on;
    }

    /** What a throw did: the click (as a use's), and the thrown wish when it flew. */
    public record Thrown(WishHotbar.Used used, Projectile wish) {
    }

    /** Throw the held wish {@code stack}: refused as a use would be (resting, another player's), else it flies. */
    public static Thrown toss(ServerPlayer player, ItemStack stack) {
        WishHotbar.Used no = WishHotbar.gate(player, stack);
        if (no != null) {
            return new Thrown(no, null);
        }
        player.getCooldowns().addCooldown(stack, WishHotbar.REST_TICKS);   // a second click inside the throw is none
        ServerLevel level = player.level();
        Snowball ball = new Snowball(level, player, stack.copyWithCount(1));
        ball.shootFromRotation(player, player.getXRot(), player.getYRot(), 0.0f, SPEED, 1.0f);
        ball.addTag(TAG);
        CompoundTag d = ball.getPersistentData();
        d.putString(RECIPE, WishHotbar.recipeOf(stack));
        d.putString(OWNER, player.getStringUUID());
        boolean library = WishHotbar.fromLibrary(stack);
        d.putBoolean(LIBRARY, library);
        IN_FLIGHT.add(ball.getUUID());
        level.addFreshEntity(ball);
        level.playSound(null, player.getX(), player.getY(), player.getZ(), SoundEvents.SNOWBALL_THROW,
                SoundSource.PLAYERS, 0.5f, 0.4f / (level.getRandom().nextFloat() * 0.4f + 0.8f));
        if (library) {
            stack.shrink(1);   // a library stack spends its use at the throw; it comes back if nothing is made
        }
        return new Thrown(WishHotbar.Used.WISHED, ball);
    }

    /**
     * It landed on {@code at}: the wish is made there, for its thrower, as a use would make it. The answer of the fire,
     * or null when nothing was fired (not a throw of this run, or its thrower has gone).
     */
    public static WishService.Outcome land(Projectile wish, WishAim.Hit at) {
        boolean ours = IN_FLIGHT.remove(wish.getUUID());
        wish.discard();
        ServerPlayer thrower = ours ? thrower(wish) : null;
        if (thrower == null) {
            return null;
        }
        String recipe = wish.getPersistentData().getStringOr(RECIPE, "");
        LAST_LANDING.put(thrower.getUUID(), at);
        WishService.Outcome o = WishHotbar.fire(thrower, recipe, at);
        LOG.info("thrown wish {} for {} landed on {},{},{}: {}", recipe, thrower.getScoreboardName(), at.x(), at.y(),
                at.z(), o);
        if (WishThrowPlan.giveBack(wish.getPersistentData().getBooleanOr(LIBRARY, false), WishHotbar.spends(o))) {
            giveBack(thrower, wish);
        }
        return o;
    }

    /** It never landed: the thrower is told, and a library stack gets its use back. True when it was one in flight. */
    static boolean lost(Projectile wish) {
        if (!IN_FLIGHT.remove(wish.getUUID())) {
            return false;
        }
        ServerPlayer thrower = thrower(wish);
        if (thrower != null) {
            thrower.sendSystemMessage(Component.literal(WishThrowPlan.LOST));
            if (wish.getPersistentData().getBooleanOr(LIBRARY, false)) {
                giveBack(thrower, wish);
            }
        }
        return true;
    }

    /** Is this throw in flight in this run? */
    public static boolean inFlight(Entity e) {
        return IN_FLIGHT.contains(e.getUUID());
    }

    private static ServerPlayer thrower(Projectile wish) {
        String owner = wish.getPersistentData().getStringOr(OWNER, "");
        var server = wish.level().getServer();
        try {
            return owner.isEmpty() || server == null ? null : server.getPlayerList().getPlayer(UUID.fromString(owner));
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /**
     * The use back on its own stack (or a free slot). It is a library use, not a wished thing, so it never goes through
     * a hand-over: with no stack of it and no free slot it is not put anywhere, and the bag refills the library as it
     * always does.
     */
    private static void giveBack(ServerPlayer thrower, Projectile wish) {
        if (!(wish instanceof Snowball s)) {
            return;
        }
        ItemStack use = s.getItem().copyWithCount(1);
        var inv = thrower.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack here = inv.getItem(i);
            if (ItemStack.isSameItemSameComponents(here, use) && here.getCount() < here.getMaxStackSize()) {
                here.grow(1);
                inv.setChanged();
                return;
            }
        }
        int free = inv.getFreeSlot();
        if (free >= 0) {
            inv.setItem(free, use);
        }
    }

    @SubscribeEvent
    public static void onImpact(ProjectileImpactEvent event) {
        Projectile p = event.getProjectile();
        if (p.level().isClientSide() || !p.entityTags().contains(TAG)) {
            return;
        }
        event.setCanceled(true);   // never a snowball's own hit (it hurts a blaze); the wish is what lands
        HitResult r = event.getRayTraceResult();
        WishAim.Hit at;
        if (r instanceof BlockHitResult b) {
            var f = b.getDirection();
            at = WishThrowPlan.onBlock(b.getBlockPos().getX(), b.getBlockPos().getY(), b.getBlockPos().getZ(),
                    f.getStepX(), f.getStepY(), f.getStepZ());
        } else if (r instanceof EntityHitResult e) {
            at = WishThrowPlan.onEntity(e.getEntity().getX(), e.getEntity().getY(), e.getEntity().getZ());
        } else {
            at = WishThrowPlan.onEntity(p.getX(), p.getY(), p.getZ());
        }
        land(p, at);
    }

    /** Out of the world, or unloaded with its chunk, before it landed: lost. */
    @SubscribeEvent
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (!event.getLevel().isClientSide() && event.getEntity() instanceof Projectile p && p.entityTags().contains(TAG)) {
            lost(p);
        }
    }
}
