package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import com.mojang.math.Transformation;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.mixin.DisplayPoseInvoker;
import com.moddingfromamod.vanilla.DisplayRig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>A wished creature built from parts falls apart into them when it dies</b> (#3057 in the design tracker; sizes,
 * timing and motion are {@link ShatterPlan}'s).
 *
 * <p><b>Any death.</b> It is keyed on the creature leaving the world because it was killed, never on who killed it: a
 * player's sword, a fall, lava, {@code /kill}, or another mod's damage (the Wither Storm's tractor beam kills the mobs it
 * swallows with {@code hurt(…, Float.MAX_VALUE)}). A death is noted when it happens ({@link #onDeath}); the shatter plays
 * when the body leaves, after vanilla's twenty death ticks in which the rig topples ({@code RigFlop}), so the topple is
 * the first beat. A creature that leaves {@code DISCARDED} shatters only if it died first (a mod that removes the body
 * at once); one discarded without dying (despawned, unwished, taken away) does not. A creature that dies in a chunk
 * that then unloads, or that changes dimension, plays nothing: its parts are reaped as before.
 *
 * <p><b>Drops are untouched</b>: the mob dies normally, so its loot table and experience are vanilla's. The parts are
 * the rig's own displays, taken over the moment it leaves (before {@code VanillaRigBridge} reaps them): untagged from the
 * creature, tagged {@link Fx#TAG} and {@link #TAG}, flown apart, shrunk away and removed. Only displays, particles and
 * sounds, so every client sees it; nothing breaks or places a block.
 *
 * <p><b>Speed</b>: at most {@link ShatterPlan#MAX_PARTS_GIANT} parts per creature, and only as many as the shared
 * {@link FxBudget} grants; the others go at once in the poof. A part moves every {@link ShatterPlan#STEP} ticks (the
 * client glides between). The server stopping removes every part at once; a part saved with an unloading chunk is
 * refused when it loads ({@code WishOrbs.onJoin}, by {@link Fx#TAG}).
 *
 * <p>The kill switch: {@code reveal.shatter off} (or {@code -Dmoddingfromamod.reveal.shatter=off}): the parts go the
 * moment the creature is removed, as before.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class ShatterDeath {

    private static final Logger LOGGER = LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    public static final String KNOB = com.moddingfromamod.config.SettingsCatalog.SHATTER;
    public static final String PROPERTY = "moddingfromamod.reveal.shatter";

    /** Every shattering part's own tag, beside {@link Fx#TAG}: {@code moddy_shatter_fx_<n>}. */
    public static final String TAG = "moddy_shatter_fx";

    /** A death counts for a DISCARDED body this long after it (ticks). */
    static final int DIED_WITHIN = 100;

    private static volatile Boolean forTest;

    /** Creatures that died, and the game tick they died at. */
    private static final Map<UUID, Long> DIED = new ConcurrentHashMap<>();

    private static final List<Shatter> RUNNING = new ArrayList<>();

    /** The last shatter of each creature (for tests), by its carrier's id. */
    private static final Map<UUID, Shatter> LAST = new ConcurrentHashMap<>();

    private static final AtomicInteger SEQ = new AtomicInteger();

    private ShatterDeath() {
    }

    public static boolean on() {
        Boolean t = forTest;
        if (t != null) {
            return t;
        }
        String p = System.getProperty(PROPERTY);
        if (p != null) {
            return "on".equalsIgnoreCase(p.trim()) || "true".equalsIgnoreCase(p.trim());
        }
        return !"off".equals(com.moddingfromamod.config.ModdySettings.get(KNOB).orElse("on"));
    }

    /** Test seam: on or off, whatever the setting says. */
    public static void onForTest(boolean on) {
        forTest = on;
    }

    /** Test seam: back to the default (the setting decides). */
    public static void resetForTest() {
        forTest = null;
    }

    /** A part in flight. */
    private static final class Piece {
        final Entity display;
        final ShatterPlan.Part motion;
        final double floorY;
        final Vector3f translation;
        final Quaternionf left;
        final Vector3f scale;
        final Quaternionf right;
        final double[] axis;
        final double spin;
        final int release;
        boolean fadeStarted;

        Piece(Entity display, ShatterPlan.Part motion, double floorY, Transformation t, double[] axis, double spin,
              int release) {
            this.display = display;
            this.motion = motion;
            this.floorY = floorY;
            this.translation = new Vector3f(t.getTranslation());
            this.left = new Quaternionf(t.getLeftRotation());
            this.scale = new Vector3f(t.getScale());
            this.right = new Quaternionf(t.getRightRotation());
            this.axis = axis;
            this.spin = spin;
            this.release = release;
        }
    }

    /** One creature falling apart. */
    public static final class Shatter {
        final ServerLevel level;
        final String tag;
        final ShatterPlan.Tier tier;
        final ShatterPlan.Medium medium;
        final double cx, cy, cz, extent;
        final PillarPalette palette;
        final List<Piece> pieces = new ArrayList<>();
        final int granted;
        int age;
        boolean done;

        Shatter(ServerLevel level, ShatterPlan.Tier tier, ShatterPlan.Medium medium, double cx, double cy, double cz,
                double extent, PillarPalette palette, int granted) {
            this.level = level;
            this.tag = TAG + "_" + SEQ.incrementAndGet();
            this.tier = tier;
            this.medium = medium;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.extent = extent;
            this.palette = palette;
            this.granted = granted;
        }

        /** Its parts' own tag (Gate B counts them). */
        public String tag() {
            return tag;
        }

        public ShatterPlan.Tier tier() {
            return tier;
        }

        /** How many parts fly. */
        public int parts() {
            return pieces.size();
        }

        public boolean done() {
            return done;
        }
    }

    /** The last shatter of this creature, or null (for tests). */
    public static Shatter lastFor(UUID carrier) {
        return carrier == null ? null : LAST.get(carrier);
    }

    /** How many shatters are playing. */
    public static synchronized int running() {
        return RUNNING.size();
    }

    // ---- the hooks ------------------------------------------------------------------------------------------

    /** Note the death, whoever caused it (another mod's damage included). Not when another listener cancelled it. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onDeath(LivingDeathEvent event) {
        LivingEntity e = event.getEntity();
        if (e.level() instanceof ServerLevel level && e.getTags().contains(DisplayRig.RIG_TAG)) {
            DIED.put(e.getUUID(), level.getGameTime());
        }
    }

    /**
     * The body leaves: take its parts before {@code VanillaRigBridge.onLeave} reaps them (this listener runs first,
     * {@code HIGH}). Killed, or discarded right after dying: shatter. Anything else (unloaded, changed dimension,
     * despawned): nothing, and the bridge reaps as it always did.
     */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLeave(EntityLeaveLevelEvent event) {
        Entity e = event.getEntity();
        if (event.getLevel().isClientSide() || !(event.getLevel() instanceof ServerLevel level)
                || !(e instanceof LivingEntity living) || !e.getTags().contains(DisplayRig.RIG_TAG)) {
            return;
        }
        Long died = DIED.remove(e.getUUID());
        Entity.RemovalReason why = e.getRemovalReason();
        boolean killed = why == Entity.RemovalReason.KILLED
                || (why == Entity.RemovalReason.DISCARDED && died != null
                        && level.getGameTime() - died <= DIED_WITHIN);
        if (!killed || !on()) {
            return;
        }
        try {
            shatter(level, living);
        } catch (RuntimeException ex) {
            LOGGER.warn("[shatter] could not shatter {}; its parts are reaped as before", e.getUUID(), ex);
        }
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer().getTickCount());
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stopAll();
    }

    /** What {@link #stopAll} does, for one shatter only (a test beside others in its batch). */
    public static synchronized void stopForTest(Shatter s) {
        if (s != null && RUNNING.remove(s)) {
            finish(s, false);
        }
    }

    /** Remove every part now (the server stops; a test). */
    public static synchronized void stopAll() {
        for (Shatter s : RUNNING) {
            finish(s, false);
        }
        RUNNING.clear();
        DIED.clear();
    }

    // ---- the shatter ----------------------------------------------------------------------------------------

    /** Take over the creature's parts and start them flying. Server thread. Returns the shatter, or null. */
    static synchronized Shatter shatter(ServerLevel level, LivingEntity carrier) {
        UUID id = carrier.getUUID();
        String owner = DisplayRig.RIG_OWNER_PREFIX + id;
        double cx = carrier.getX(), cy = carrier.getY(), cz = carrier.getZ();
        double reach = 8 + Math.max(carrier.getBbWidth(), carrier.getBbHeight());
        List<Display> found = new ArrayList<>(level.getEntitiesOfClass(Display.class,
                new AABB(cx - reach, cy - reach, cz - reach, cx + reach, cy + reach, cz + reach),
                d -> d.getTags().contains(owner) && !(d instanceof Display.TextDisplay)));
        if (found.isEmpty()) {
            return null;
        }
        // where each part is, round the creature's feet, and how big
        record Seen(Display d, Transformation t, double ox, double oy, double oz, double size) {
        }
        List<Seen> seen = new ArrayList<>();
        double extent = Math.max(carrier.getBbWidth(), carrier.getBbHeight());
        double top = 0.01;
        for (Display d : found) {
            Transformation t = DisplayPoseInvoker.moddingfromamod$createTransformation(d.getEntityData());
            Vector3f tr = t.getTranslation();
            Vector3f sc = t.getScale();
            double a = Math.toRadians(-d.getYRot());
            double ox = tr.x() * Math.cos(a) + tr.z() * Math.sin(a) + (d.getX() - cx);
            double oz = -tr.x() * Math.sin(a) + tr.z() * Math.cos(a) + (d.getZ() - cz);
            double oy = tr.y() + (d.getY() - cy);
            double big = Math.max(Math.abs(sc.x()), Math.max(Math.abs(sc.y()), Math.abs(sc.z())));
            extent = Math.max(extent, Math.max(2 * Math.sqrt(ox * ox + oz * oz), oy + big));
            top = Math.max(top, oy + big / 2);
            seen.add(new Seen(d, t, ox, oy, oz, Math.abs(sc.x() * sc.y() * sc.z())));
        }
        ShatterPlan.Tier tier = ShatterPlan.classify(extent);
        int want = ShatterPlan.keep(tier, seen.size());
        int granted = FxBudget.SHARED.grantDisplays(want);
        seen.sort(Comparator.comparingDouble(Seen::size).reversed());   // the largest parts fly
        ShatterPlan.Medium medium = carrier.isInWater() ? ShatterPlan.Medium.WATER : ShatterPlan.Medium.AIR;
        double ground = groundBelow(level, carrier.blockPosition());
        Shatter s = new Shatter(level, tier, medium, cx, cy + top / 2, cz, extent, paletteOf(carrier), granted);
        for (int i = 0; i < seen.size(); i++) {
            Seen v = seen.get(i);
            Display d = v.d();
            d.removeTag(owner);
            for (String t : List.copyOf(d.getTags())) {
                if (t.startsWith(DisplayRig.RIG_INDEX_PREFIX)) {
                    d.removeTag(t);
                }
            }
            if (i >= granted) {
                d.discard();             // over the cap: gone in the poof
                continue;
            }
            d.addTag(Fx.TAG);
            d.addTag(s.tag);
            // eased for longer than the gap between two steps, so a part never halts between them (FxGlide)
            ((DisplayPoseInvoker) d).moddingfromamod$setPosRotInterpolationDuration(FxGlide.easeFor(ShatterPlan.STEP));
            ShatterPlan.Part m = new ShatterPlan.Part(d.getX(), d.getY(), d.getZ(),
                    ShatterPlan.launch(tier, v.ox(), v.oy(), v.oz(), i + 1));
            // the part's own centre sits oy over the display's feet: it rests when that centre is on the ground
            double floor = ground - v.oy() + 0.1;
            s.pieces.add(new Piece(d, m, Math.min(floor, d.getY()), v.t(), ShatterPlan.axis(i + 1),
                    ShatterPlan.spin(tier, i + 1), ShatterPlan.releaseTick(tier, v.oy() / Math.max(top, 0.01))));
        }
        RUNNING.add(s);
        LAST.put(id, s);
        if (LAST.size() > 64) {
            LAST.clear();   // only a test reads it, right after; never a growing map
            LAST.put(id, s);
        }
        start(s, level.getBlockState(BlockPos.containing(cx, ground - 0.5, cz)));
        LOGGER.info("[shatter] {} ({}, {} parts of {}, budget {}) at {},{},{}", id.toString().substring(0, 8),
                tier.name().toLowerCase(java.util.Locale.ROOT), s.pieces.size(), seen.size(), granted,
                (int) Math.floor(cx), (int) Math.floor(cy), (int) Math.floor(cz));
        return s;
    }

    /** The first beat: the poof, its sound, and for a giant the dust ring. */
    private static void start(Shatter s, BlockState groundState) {
        ServerLevel level = s.level;
        int poof = switch (s.tier) {
            case TINY -> 12;
            case MEDIUM -> 24;
            case GIANT -> 36;
        };
        TravelRing.particles(level, ParticleTypes.POOF, s.cx, s.cy, s.cz, poof, s.extent * 0.25, s.extent * 0.25,
                s.extent * 0.25, 0.04);
        switch (s.tier) {
            case TINY -> {
                sound(level, s, SoundEvents.AMETHYST_CLUSTER_BREAK, 1.2f, 1.4f);
                sound(level, s, SoundEvents.CHICKEN_EGG, 1.0f, 1.2f);
            }
            case MEDIUM -> {
                sound(level, s, SoundEvents.IRON_GOLEM_DEATH, 1.6f, 0.9f);
                sound(level, s, SoundEvents.ARMOR_STAND_BREAK, 1.2f, 0.8f);
            }
            case GIANT -> {
                sound(level, s, SoundEvents.IRON_GOLEM_DEATH, 2.5f, 0.6f);
                sound(level, s, SoundEvents.GENERIC_EXPLODE.value(), 0.6f, 0.7f);   // only the sound: nothing breaks
                if (groundState != null && !groundState.isAir()) {
                    double r = Math.max(1.5, s.extent * 0.6);
                    BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, groundState);
                    for (int i = 0; i < 24; i++) {
                        double a = i / 24.0 * 2 * Math.PI;
                        TravelRing.particles(level, dust, s.cx + r * Math.cos(a), s.cy - s.extent * 0.25 + 0.1,
                                s.cz + r * Math.sin(a), 3, 0.2, 0.05, 0.2, 0.05);
                    }
                    TravelRing.particles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, s.cx, s.cy - s.extent * 0.25, s.cz, 8,
                            r * 0.5, 0.1, r * 0.5, 0.01);
                }
            }
        }
    }

    /** One tick of every shatter. Public for tests. */
    public static synchronized void tick(long now) {
        for (var it = RUNNING.iterator(); it.hasNext(); ) {
            Shatter s = it.next();
            boolean over;
            try {
                over = step(s);
            } catch (RuntimeException e) {
                LOGGER.warn("[shatter] a step threw; removing its parts", e);
                over = true;
            }
            if (over) {
                finish(s, true);
                it.remove();
            }
        }
    }

    private static boolean step(Shatter s) {
        int a = s.age++;
        if (s.tier == ShatterPlan.Tier.GIANT && a > 0 && a % ShatterPlan.STAGE_TICKS == 0
                && a <= (ShatterPlan.STAGES - 1) * ShatterPlan.STAGE_TICKS) {
            sound(s.level, s, SoundEvents.STONE_BREAK, 1.6f, 0.6f + 0.1f * (a / ShatterPlan.STAGE_TICKS));
            TravelRing.particles(s.level, ParticleTypes.POOF, s.cx, s.cy, s.cz, 10, s.extent * 0.3, s.extent * 0.3,
                    s.extent * 0.3, 0.03);
        }
        if (a % ShatterPlan.STEP != 0) {
            return a >= ShatterPlan.endTick(s.tier);
        }
        boolean bounced = false;
        for (Piece p : s.pieces) {
            Entity d = p.display;
            if (d.isRemoved()) {
                continue;               // its chunk unloaded under it: the saved copy is refused when it loads
            }
            int life = a - p.release;
            if (life < 0) {
                continue;               // a giant's lower stages wait
            }
            if (ShatterPlan.fading(s.tier, life)) {
                if (!p.fadeStarted) {
                    p.fadeStarted = true;
                    pose(d, p.translation, p.left, new Vector3f(), p.right, ShatterPlan.FADE);
                }
            } else {
                bounced |= ShatterPlan.step(p.motion, s.medium, p.floorY, ShatterPlan.STEP);
                Quaternionf turn = new Quaternionf().fromAxisAngleRad((float) p.axis[0], (float) p.axis[1],
                        (float) p.axis[2], (float) (p.spin * (life + ShatterPlan.STEP)));
                pose(d, p.translation, turn.mul(p.left), p.scale, p.right, FxGlide.easeFor(ShatterPlan.STEP));
            }
            d.snapTo(p.motion.x, p.motion.y, p.motion.z, d.getYRot(), d.getXRot());
        }
        if (bounced) {
            sound(s.level, s, SoundEvents.STONE_HIT, 0.8f, s.tier == ShatterPlan.Tier.TINY ? 1.5f : 0.9f);
        }
        return a >= ShatterPlan.endTick(s.tier);
    }

    private static void finish(Shatter s, boolean sparkle) {
        if (s.done) {
            return;
        }
        s.done = true;
        int left = 0;
        for (Piece p : s.pieces) {
            Entity d = p.display;
            if (sparkle && !d.isRemoved()) {
                TravelRing.particles(s.level, new DustParticleOptions(s.palette.halo() & 0xFFFFFF, 1.0f), d.getX(),
                        d.getY() + p.translation.y(), d.getZ(), 2, 0.1, 0.1, 0.1, 0);
            }
            if (!d.isRemoved()) {
                d.discard();
            }
            left++;
        }
        FxBudget.SHARED.giveBack(s.granted);
        if (sparkle && left > 0) {
            TravelRing.particles(s.level, ParticleTypes.POOF, s.cx, s.cy, s.cz, 6, s.extent * 0.3, 0.1,
                    s.extent * 0.3, 0.01);
        }
    }

    private static void pose(Entity d, Vector3f translation, Quaternionf left, Vector3f scale, Quaternionf right,
                             int ease) {
        var p = (DisplayPoseInvoker) d;
        p.moddingfromamod$setTransformation(new Transformation(new Vector3f(translation), left, scale,
                new Quaternionf(right)));
        p.moddingfromamod$setTransformationInterpolationDuration(ease);
        p.moddingfromamod$setTransformationInterpolationDelay(0);
    }

    /** The top of the first block under {@code at} that something could rest on (or {@code at}'s own y). */
    private static double groundBelow(ServerLevel level, BlockPos at) {
        BlockPos.MutableBlockPos p = at.mutable();
        for (int i = 0; i < 48 && p.getY() > level.getMinY(); i++) {
            var shape = level.getBlockState(p).getCollisionShape(level, p);
            if (!shape.isEmpty()) {
                return p.getY() + shape.max(net.minecraft.core.Direction.Axis.Y);
            }
            p.move(0, -1, 0);
        }
        return at.getY();
    }

    /** The owner's colour for the last sparkle: the wisher's, a world's crimson, else the first slot. */
    private static PillarPalette paletteOf(LivingEntity carrier) {
        String owner = carrier.getPersistentData().getStringOr(com.moddingfromamod.mob.PetBehaviours.OWNER, "");
        try {
            return owner.isEmpty() ? PillarPalette.CYAN : WishOrbs.paletteOf(UUID.fromString(owner));
        } catch (IllegalArgumentException e) {
            return PillarPalette.CYAN;
        }
    }

    private static void sound(ServerLevel level, Shatter s, SoundEvent e, float vol, float pitch) {
        level.playSound(null, s.cx, s.cy, s.cz, e, SoundSource.NEUTRAL, vol, pitch);
    }
}
