package com.moddingfromamod.world;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.compat.ChatEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>A player is never stuck dying on his own base</b>. A player's island was covered in lava;
 * every respawn put him back in it and he died again before he could open the watch. Three parts, on any
 * world with bases (an island module's islands; nothing here names a module):
 * <ol>
 *   <li><b>A grace</b> after every respawn on his own base: {@value #GRACE_TICKS} ticks of Fire Resistance
 *       and Resistance II, and his fire put out: long enough to open the watch.</li>
 *   <li><b>A rescue pad</b> when his home is unsafe and nowhere near is safe either
 *       ({@link #rescuePad}): a 3×3 of glass in clear air above his home, on his own base. Placed only into
 *       air, never over a block.</li>
 *   <li><b>The automatic save</b>: {@link RespawnLoop#DEATHS} deaths on his base inside two minutes, and at the next
 *       respawn Moddy saves him, with nothing for him to run: moved at once (no ring: he did not ask) to the safe
 *       spot by his home ({@link WorldModuleHost#goHome}, the pad when there is none), protected for what kept
 *       killing him ({@link RespawnLoop#protectionFor}), and told so, with a one-click way back to where he last
 *       died ({@code /moddy back}: his choice, so that trip rides the Go somewhere ring). Not again for
 *       {@link RespawnLoop#SAVE_COOLDOWN_MS} ms after a save.</li>
 * </ol>
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class RespawnGuard {

    private static final Logger LOGGER = LoggerFactory.getLogger("mfam-respawn");

    /** Ten seconds. */
    public static final int GRACE_TICKS = 200;
    /** How far above his home the pad is looked for. */
    static final int PAD_REACH_UP = 48;

    static final RespawnLoop LOOP = new RespawnLoop();
    /** Who is owed a save at his next respawn, and for what. */
    private static final Map<UUID, RespawnLoop.Cause> OWED = new ConcurrentHashMap<>();
    /** Where he last died on his base: where "take me back" leads after a save (what he was doing, not his home). */
    private static final Map<UUID, DiedAt> DIED_AT = new ConcurrentHashMap<>();

    private record DiedAt(String dimension, double x, double y, double z, float yaw, float pitch) {
    }

    /** What he is told when Moddy saved him, and the button's words (a test reads both). */
    public static final String SAVED_LINE = "You kept getting hurt, so I brought you somewhere safe. ";
    public static final String TAKE_ME_BACK = "[Take me back]";
    /** The wish words that do the same, said in the line. */
    public static final String BACK_WORDS = "take me back";
    public static final String PAD_LINE = "Your island isn't safe right now, so Moddy made you a glass platform above it.";

    private RespawnGuard() {
    }

    // ── the grace ──────────────────────────────────────────────────────────────────────────────

    /** Fire out, fireproof and tougher for {@value #GRACE_TICKS} ticks. Shown, so he can see why. */
    public static void grace(ServerPlayer p) {
        p.clearFire();
        p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, GRACE_TICKS, 0, false, true));
        p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, GRACE_TICKS, 1, false, true));
    }

    /**
     * After a respawn (WorldModuleHost.onRespawn, once he has been sent home): a grace when he is on his
     * own base, and the automatic save when one is owed.
     */
    public static void afterRespawn(ServerPlayer p, Bases b) {
        Base base = b == null ? null : b.baseOf(p.getUUID());
        if (base == null || !base.holds(p.level().dimension().identifier().toString(), p.getX(), p.getZ())) {
            return;
        }
        grace(p);
        RespawnLoop.Cause owed = OWED.remove(p.getUUID());
        if (owed != null) {
            save(p, b, owed);
        }
    }

    /**
     * <b>Moddy saves him</b>: where he last died on his base is remembered as the way back (where he stands when
     * no death was seen), he is moved at once to the safe spot by
     * his home (no ring: an automatic save is not a trip he asked for), protected for {@code cause}, and told. Public
     * for a GameTest. Returns true when there was a home to save him to.
     */
    public static boolean save(ServerPlayer p, Bases b, RespawnLoop.Cause cause) {
        Base base = b == null ? null : b.baseOf(p.getUUID());
        var server = p.level().getServer();
        if (base == null || server == null) {
            return false;
        }
        DiedAt at = DIED_AT.remove(p.getUUID());
        if (at != null) {
            com.moddingfromamod.wish.WishGo.cameFrom(p, at.dimension(), at.x(), at.y(), at.z(), at.yaw(), at.pitch());
        } else {
            com.moddingfromamod.wish.WishGo.cameFrom(p);
        }
        WorldModuleHost.goHome(p, b, server.overworld(), base.x() + 0.5, base.homeY(), base.z() + 0.5);
        protect(p, cause);
        tellSaved(p);
        LOGGER.info("respawn guard: {} died {} times on their base in {} s ({}); saved them",
                p.getScoreboardName(), RespawnLoop.DEATHS, RespawnLoop.WINDOW_MS / 1000, cause);
        return true;
    }

    /** What keeps him safe after a save, for what kept killing him ({@link RespawnLoop#protectionFor}). */
    static void protect(ServerPlayer p, RespawnLoop.Cause cause) {
        RespawnLoop.Protection pr = RespawnLoop.protectionFor(cause);
        p.clearFire();
        p.setDeltaMovement(0, 0, 0);
        p.resetFallDistance();
        p.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, pr.fireTicks(), 0, false, true));
        // Resistance V is no damage at all; the grace's Resistance II carries on underneath when it ends
        p.addEffect(new MobEffectInstance(MobEffects.RESISTANCE, pr.shieldTicks(), 4, false, true));
        if (pr.slowFallTicks() > 0) {
            p.addEffect(new MobEffectInstance(MobEffects.SLOW_FALLING, pr.slowFallTicks(), 0, false, true));
        }
        if (pr.breathTicks() > 0) {
            p.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, pr.breathTicks(), 0, false, true));
        }
    }

    /**
     * The line that says what happened, with the way back: a button that runs {@code /moddy back} (the watch's
     * "Take me back" tile does the same, on every edition), and the words to wish. Then a world's own help lines
     * (an island module's "Want to start over?"). Public for a GameTest and a world module's.
     */
    public static void tellSaved(ServerPlayer p) {
        String back = "/" + com.moddingfromamod.wish.ChildCommands.MODDY + " "
                + com.moddingfromamod.wish.ChildCommands.BACK;
        MutableComponent link = Component.literal(TAKE_ME_BACK).withStyle(Style.EMPTY
                .withColor(ChatFormatting.GREEN).withUnderlined(true)
                .withClickEvent(ChatEvents.click(ClickEvent.Action.RUN_COMMAND, back))
                .withHoverEvent(ChatEvents.hoverText(Component.literal("Back to where you were"))));
        p.sendSystemMessage(Component.literal(SAVED_LINE).withStyle(ChatFormatting.GOLD).append(link)
                .append(Component.literal(" (or wish \"" + BACK_WORDS + "\")").withStyle(ChatFormatting.GRAY)));
        WorldModuleHost.sayHelp(p);                                              //: or start over (a module's)
    }

    /** A death ON his base counts toward the loop. Public so a GameTest drives the event's path. */
    public static void died(ServerPlayer p, Bases b, long nowMs, RespawnLoop.Cause cause) {
        Base base = b == null ? null : b.baseOf(p.getUUID());
        if (base == null || !base.holds(p.level().dimension().identifier().toString(), p.getX(), p.getZ())) {
            return;
        }
        DIED_AT.put(p.getUUID(), new DiedAt(p.level().dimension().identifier().toString(), p.getX(), p.getY(), p.getZ(),
                p.getYRot(), p.getXRot()));
        if (LOOP.died(p.getUUID(), nowMs, cause)) {
            OWED.put(p.getUUID(), LOOP.loopCause(p.getUUID()));
        }
    }

    /** What killed him, as the save reads it. */
    static RespawnLoop.Cause causeOf(DamageSource source) {
        if (source == null) {
            return RespawnLoop.Cause.OTHER;
        }
        if (source.is(DamageTypeTags.IS_FIRE)) {
            return RespawnLoop.Cause.FIRE;
        }
        if (source.is(DamageTypeTags.IS_FALL) || source.is(DamageTypes.FELL_OUT_OF_WORLD)) {
            return RespawnLoop.Cause.FALL;
        }
        if (source.is(DamageTypeTags.IS_DROWNING)) {
            return RespawnLoop.Cause.DROWNING;
        }
        return RespawnLoop.Cause.OTHER;
    }

    @SubscribeEvent
    public static void onDeath(LivingDeathEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            died(p, WorldModuleHost.liveBases(), System.currentTimeMillis(), causeOf(event.getSource()));
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        LOOP.forget(event.getEntity().getUUID());
        OWED.remove(event.getEntity().getUUID());
        DIED_AT.remove(event.getEntity().getUUID());
    }

    /** Forget a test's player. */
    public static void forgetForTest(UUID id) {
        LOOP.forget(id);
        OWED.remove(id);
        DIED_AT.remove(id);
    }

    /** Is a save owed to {@code id} at his next respawn? (a GameTest reads it) */
    public static boolean owed(UUID id) {
        return id != null && OWED.containsKey(id);
    }

    // ── the rescue pad ─────────────────────────────────────────────────────────────────────────

    /**
     * A 3×3 glass pad in clear air above {@code (x, y, z)}: the first height (up to {@value #PAD_REACH_UP}
     * above) where a 5×5 column five blocks tall holds nothing but air — so no lava can flow onto it from
     * beside or above. Glass goes only into air. Returns where to stand, or null when no such air exists.
     */
    public static BlockPos rescuePad(ServerLevel level, double x, double y, double z) {
        int cx = (int) Math.floor(x), cz = (int) Math.floor(z);
        int top = Math.min(level.getMaxY() - 3, (int) Math.floor(y) + PAD_REACH_UP);
        for (int py = (int) Math.floor(y) + 3; py <= top; py++) {
            if (!clearAir(level, cx, py - 1, cz)) {
                continue;
            }
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    level.setBlockAndUpdate(new BlockPos(cx + dx, py - 1, cz + dz), Blocks.GLASS.defaultBlockState());
                }
            }
            LOGGER.info("respawn guard: a rescue pad at {} {} {}", cx, py - 1, cz);
            return new BlockPos(cx, py, cz);
        }
        return null;
    }

    /** A 5×5 column from {@code y0} up five blocks: all air, no fluid. */
    private static boolean clearAir(ServerLevel level, int cx, int y0, int cz) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int dy = 0; dy < 5; dy++) {
                    BlockState s = level.getBlockState(new BlockPos(cx + dx, y0 + dy, cz + dz));
                    if (!s.isAir() || !s.getFluidState().isEmpty()) {
                        return false;
                    }
                }
            }
        }
        return true;
    }
}
