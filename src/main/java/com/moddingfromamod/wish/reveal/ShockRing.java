package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * <b>The shared dust shockwave ring</b> (private #3065): one ring of dust and pieces of the ground for any heavy moment
 * (a stomp, a landing, a strike), sized only by its radius ({@link RingPlan}). One second: a thud and a puff of the
 * ground at the spot, pieces of the ground block thrown up and out that drop onto the rim and sink away, and a circle
 * of dust running out to the radius. Part of a wish, a thin seam of the wisher's colour runs in the wave; a ring nobody
 * wished is plain dust. In water it is splashes and bubbles, in mid-air a ring of puffs and a gust, with no pieces. No
 * block changes.
 *
 * <p><b>For other callers</b>: {@link #at} (server thread). The ground is found under the spot, so a caller may pass a
 * creature's feet or a point a little above the ground. Two rings closer than {@link RingPlan#MERGE_DISTANCE} and
 * started within {@link RingPlan#MERGE_TICKS} are one (the bigger radius). Its pieces are taken from
 * {@link FxBudget#SHARED} all at once or not at all (refused, the ring is dust only), its particles through a handoff's
 * own allowance; whatever ends it (done, a stop, its wisher leaving, a server stop) leaves nothing. A handoff can also
 * step one itself as part of its own moment (the boss entrance's landing does).
 *
 * <p>Its callers in Core, each a general path: a boss entrance's landing ({@code Handoffs.Entrance}); any creature a
 * wish brought in landing heavily ({@link #onFall}: at least {@link RingPlan#LANDING_FALL} down and
 * {@link RingPlan#LANDING_WIDTH} wide, in its wisher's colour); a meteor's impact ({@code DisplayBodyMotion}, beside its
 * strike); every Moddy creature's slam ({@code RigAbilities.slamLands}, {@code WishMobEntity}), plain dust; and a tall
 * Moddy creature put together by its handoff ({@link RigAssembly}).
 */
@net.neoforged.fml.common.EventBusSubscriber(modid = com.moddingfromamod.ModdingFromAModMod.MODID)
public final class ShockRing extends Reveals.Anim {

    enum Surface { GROUND, WATER, AIR }

    final double x, z;
    double y;
    double radius;
    final RingPlan.Size size;
    /** The wisher's colour, or null for plain dust. */
    final PillarPalette pal;
    final PillarLook.Budget budget = new PillarLook.Budget();
    Surface surface = Surface.AIR;
    BlockState ground;
    final List<Entity> pieces = new ArrayList<>();
    final List<double[]> dirs = new ArrayList<>();
    boolean taken;
    long startedTick = -1;

    ShockRing(ServerLevel level, String tag, double x, double y, double z, double radius, PillarPalette pal) {
        super(level, tag);
        this.x = x;
        this.y = y;
        this.z = z;
        this.radius = RingPlan.radius(radius);
        this.size = RingPlan.size(radius);
        this.pal = pal;
    }

    /** Rings started on their own ({@link #at}), for merging. */
    private static final List<ShockRing> LIVE = new java.util.concurrent.CopyOnWriteArrayList<>();

    /**
     * <b>A shockwave ring at (x, y, z)</b> of {@code radius} blocks (kept to 2..20), in {@code pal}'s colour when it is
     * part of a wish (null: plain dust); {@code owner} is whose wish (null: nobody's), so his leaving ends it. Server
     * thread. A ring within {@link RingPlan#MERGE_DISTANCE} of one started under {@link RingPlan#MERGE_TICKS} ago joins
     * it instead (returns false); else true, and it starts on the next reveal tick.
     */
    public static boolean at(ServerLevel level, double x, double y, double z, double radius, PillarPalette pal, UUID owner) {
        if (level == null) {
            return false;
        }
        long now = level.getServer().getTickCount();
        for (ShockRing r : LIVE) {
            if (r.level == level && r.startedTick >= 0
                    && RingPlan.merges(Math.hypot(r.x - x, r.z - z), now - r.startedTick)) {
                r.radius = Math.max(r.radius, RingPlan.radius(radius));
                return false;
            }
        }
        ShockRing r = new ShockRing(level, Fx.TAG + "_ring", x, y, z, radius, pal);
        r.owner = owner;
        r.startedTick = now;
        LIVE.add(r);
        Reveals.startSoon(r);
        return true;
    }

    /** When each creature last landed with a ring (game time), so the same one never rings twice in a second. */
    private static final java.util.Map<UUID, Long> LANDED = new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * <b>A wished creature lands heavily</b>: any creature a wish brought in (a summoned mob, an event's crowd, a Moddy
     * creature), never a player or a wild mob, at least {@link RingPlan#LANDING_WIDTH} wide (its box, or its parts
     * together), falling at least {@link RingPlan#LANDING_FALL} blocks. Sized from its width and the fall; in its
     * wisher's colour when he is known, else plain dust.
     */
    @net.neoforged.bus.api.SubscribeEvent
    public static void onFall(net.neoforged.neoforge.event.entity.living.LivingFallEvent event) {
        var e = event.getEntity();
        if (!(e.level() instanceof ServerLevel level) || e instanceof net.minecraft.world.entity.player.Player
                || event.getDistance() < RingPlan.LANDING_FALL || !PillarLook.evolved()) {
            return;
        }
        double[] size = Fx.size(e);
        if (!RingPlan.lands(size[0], event.getDistance()) || !wished(e)) {
            return;
        }
        long now = level.getGameTime();
        Long last = LANDED.get(e.getUUID());
        if (last != null && now - last < RingPlan.LANDING_GAP) {
            return;
        }
        if (LANDED.size() > 1024) {
            LANDED.clear();
        }
        LANDED.put(e.getUUID(), now);
        UUID owner = wisherOf(e);
        at(level, e.getX(), e.getY(), e.getZ(), RingPlan.landingRadius(size[0], event.getDistance()),
                owner == null ? null : WishOrbs.paletteOf(owner), owner);
    }

    /** Did a wish bring this creature in (a mob a wish summoned or an event brought, or a Moddy creature)? */
    static boolean wished(Entity e) {
        return com.moddingfromamod.mob.WishMobLimit.wishOf(e.getUUID()) != null
                || Fx.has(e, com.moddingfromamod.vanilla.DisplayRig.RIG_TAG)
                || e instanceof com.moddingfromamod.entity.WishMobEntity;
    }

    /** Whose wish brought it: the child its limits are held to, its pet owner, or the wish's own wisher; else null. */
    static UUID wisherOf(Entity e) {
        if (e instanceof net.minecraft.world.entity.LivingEntity l) {
            UUID fit = com.moddingfromamod.wish.LiveFit.fitOwnerOf(l);
            if (fit != null) {
                return fit;
            }
        }
        String pet = com.moddingfromamod.mob.PetBehaviours.ownerStored(e);
        if (!pet.isEmpty()) {
            try {
                return UUID.fromString(pet);
            } catch (IllegalArgumentException ignored) {
                // not a uuid: fall through
            }
        }
        String wish = com.moddingfromamod.mob.WishMobLimit.wishOf(e.getUUID());
        if (wish != null) {
            for (var run : com.moddingfromamod.marshal.Marshal.global().all()) {
                if (run.wishId().toString().equals(wish)) {
                    return run.playerId();
                }
            }
        }
        return null;
    }

    /** How many rings started by {@link #at} are playing (tests). */
    static int live() {
        return LIVE.size();
    }

    private int p(int want) {
        return budget.take(level.getServer().getTickCount(), want);
    }

    /** What the ring stands on: the first thing under the spot within six blocks. */
    private void findGround() {
        BlockPos at = BlockPos.containing(x, y + 0.5, z);
        for (int k = 0; k < 7; k++, at = at.below()) {
            if (!level.hasChunkAt(at)) {
                break;
            }
            BlockState s = level.getBlockState(at);
            if (s.getFluidState().is(net.minecraft.tags.FluidTags.WATER)) {
                surface = Surface.WATER;
                y = at.getY() + 1;
                return;
            }
            if (!s.isAir() && !s.getCollisionShape(level, at).isEmpty()) {
                surface = Surface.GROUND;
                ground = s;
                y = at.getY() + s.getCollisionShape(level, at).max(net.minecraft.core.Direction.Axis.Y);
                return;
            }
        }
        surface = Surface.AIR;
    }

    @Override
    boolean step(int age) {
        if (age == 0) {
            if (startedTick < 0) {
                startedTick = level.getServer().getTickCount();
            }
            findGround();
            impact();
        }
        if (age >= 1 && age <= RingPlan.WAVE_END) {
            wave(age);
        }
        posePieces(age);
        return age >= RingPlan.END;
    }

    private void impact() {
        level.playSound(null, x, y, z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS,
                RingPlan.thudVolume(radius), RingPlan.thudPitch(radius));
        double spread = Math.max(0.5, radius * 0.15);
        switch (surface) {
            case GROUND -> {
                level.playSound(null, x, y, z, SoundEvents.GRAVEL_BREAK, SoundSource.PLAYERS, 2f, 0.6f);
                Fx.crumbs(level, ground, x, y + 0.2, z, p(16), spread, 0.2, spread);
                Fx.particles(level, ParticleTypes.POOF, x, y + 0.2, z, p(size.pieces), spread, 0.1, spread, 0.05);
                spawnPieces();
            }
            case WATER -> {
                level.playSound(null, x, y, z, SoundEvents.GENERIC_SPLASH, SoundSource.PLAYERS, 2f, 0.6f);
                Fx.particles(level, ParticleTypes.SPLASH, x, y + 0.2, z, p(16), spread, 0.3, spread, 0);
                Fx.particles(level, ParticleTypes.BUBBLE, x, y - 0.3, z, p(size.pieces), spread, 0.2, spread, 0.05);
            }
            case AIR -> {
                level.playSound(null, x, y, z, SoundEvents.ENDER_DRAGON_FLAP, SoundSource.PLAYERS, 2f, 0.5f);
                Fx.particles(level, ParticleTypes.POOF, x, y, z, p(16 + size.pieces), spread, 0.2, spread, 0.08);
            }
        }
        for (int i = 0; i < size.blasts; i++) {
            Fx.particles(level, ParticleTypes.EXPLOSION, x, y + 0.5, z, p(3), spread, 0.3, spread, 0);
        }
    }

    /** The pieces of the ground: each stands on its own rim point and its shape flies in from the middle. */
    private void spawnPieces() {
        if (ground == null || !FxBudget.SHARED.takeDisplays(size.pieces)) {
            return;           // refused: dust only
        }
        taken = true;
        int n = size.pieces;
        for (int i = 0; i < n; i++) {
            double a = RingPlan.pieceAngle(i, n);
            double dx = Math.cos(a), dz = Math.sin(a);
            Entity d = Fx.block(level, ground, x + dx * radius, y, z + dz * radius, Fx.FAR, tag);
            if (d == null) {
                FxBudget.SHARED.giveBack(1);
                continue;
            }
            parts.add(d);
            pieces.add(d);
            dirs.add(new double[] {dx, dz});
            Fx.cubeAt(d, new Vector3f((float) (dx * (0.3 - 1) * radius), 0.1f, (float) (dz * (0.3 - 1) * radius)),
                    0.01f, 0.01f, 0.01f, new Quaternionf(), 0);
        }
    }

    private void posePieces(int age) {
        float s = RingPlan.pieceSize(size);
        for (int i = 0; i < pieces.size(); i++) {
            Entity d = pieces.get(i);
            double[] dir = dirs.get(i);
            Quaternionf spin = new Quaternionf().rotationXYZ(0.6f * i, (float) Math.atan2(dir[1], dir[0]), 0.4f * i);
            if (age == 1) {
                double back = RingPlan.apexOut(radius) - radius;
                Fx.cubeAt(d, new Vector3f((float) (dir[0] * back), (float) RingPlan.apexUp(radius), (float) (dir[1] * back)),
                        s, s, s, spin, RingPlan.RISE_END - 1);
            } else if (age == RingPlan.RISE_END) {
                Fx.cubeAt(d, new Vector3f(0f, s / 2f, 0f), s, s, s, spin, RingPlan.DROP_END - RingPlan.RISE_END);
            } else if (age == RingPlan.DROP_END) {
                Fx.cubeAt(d, new Vector3f(0f, -s * 0.6f, 0f), s * 0.8f, s * 0.8f, s * 0.8f, spin,
                        RingPlan.END - RingPlan.DROP_END);
            }
        }
    }

    private void wave(int t) {
        double r = RingPlan.waveRadius(radius, t);
        int n = size.points;
        int budgetFor = p(RingPlan.waveParticles(size, pal != null));
        int sent = 0;
        for (int i = 0; i < n && sent < budgetFor; i++) {
            double a = Math.PI * 2 * i / n + t * 0.05;
            double cx = Math.cos(a), cz = Math.sin(a);
            double px = x + cx * r, pz = z + cz * r;
            switch (surface) {
                case WATER -> Fx.fling(level, i % 2 == 0 ? ParticleTypes.SPLASH : ParticleTypes.BUBBLE, px, y + 0.1, pz,
                        cx, 0.4, cz, 0.3);
                case GROUND, AIR -> Fx.fling(level, ParticleTypes.POOF, px, y + 0.15, pz, cx, 0.08, cz, 0.25);
            }
            sent++;
            if (surface == Surface.GROUND && i % size.pillarEvery == 0 && sent < budgetFor) {
                Fx.dustPillar(level, ground, px, y + 0.1, pz, 1, 0.1, 0.1, 0.1);
                sent++;
            }
        }
        if (pal != null) {
            int seam = Math.min(RingPlan.seamPoints(size), budgetFor - sent);
            for (int i = 0; i < seam; i++) {
                double a = Math.PI * 2 * (i + 0.5) / Math.max(1, seam) + t * 0.05;
                Fx.dust(level, pal.halo(), 1.4f, x + Math.cos(a) * r, y + 0.25, z + Math.sin(a) * r, 1, 0.15, 0.05, 0.15);
            }
        }
        if (t == 1 && surface == Surface.GROUND) {
            level.playSound(null, x, y, z, SoundEvents.ROOTED_DIRT_BREAK, SoundSource.PLAYERS, 2f, 0.5f);
        }
    }

    @Override
    void end() {
        if (taken) {
            FxBudget.SHARED.giveBack(pieces.size());
        }
        pieces.clear();
        dirs.clear();
        taken = false;
        LIVE.remove(this);
        super.end();
    }

    static void clearLive() {
        LIVE.clear();
        LANDED.clear();
    }
}
