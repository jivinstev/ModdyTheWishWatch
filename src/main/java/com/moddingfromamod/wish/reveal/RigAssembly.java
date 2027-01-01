package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntUnaryOperator;

import com.mojang.math.Transformation;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.mixin.DisplayPoseInvoker;
import com.moddingfromamod.vanilla.DisplayRig;
import com.moddingfromamod.vanilla.VanillaRigAnimator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.AABB;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityLeaveLevelEvent;
import org.joml.Vector3f;

/**
 * <b>A Moddy creature is built in front of him from its own parts</b>: the creature handoff's half for a creature on
 * a display rig (a Magician sculpt, an Apprentice body such as the rock golem). The rig already stands, so nothing is
 * spawned: its own displays are taken over for a moment and flown ({@link AssemblyPlan}): they appear around the spot, orbit it, lock on bottom first, and the creature
 * is finished with a flash and its name as a title, then comes to life.
 *
 * <p><b>Nothing is drawn that is not the creature.</b> Every part in the air is one of the rig's own displays, at its
 * own size, colour and tilt; only its position and yaw move. So there is no new display (the shared {@link FxBudget}
 * spends nothing on it) and nothing to reap: a part is always the rig's.
 *
 * <p><b>It always goes back.</b> While it is built the rig is held ({@link VanillaRigAnimator#hold}) and its carrier
 * has no AI; every exit (the finish, a cut, a stop, the server stopping, the creature being killed) puts every part
 * back where it stood, as it was, and lets the rig go. A creature whose chunk unloads mid-flight is only let go (an
 * entity must not move while its chunk is being unloaded); its parts come back where the rig's driver puts them on its
 * first tick (it moves every part to the carrier), because only position and yaw moved.
 *
 * <p>Where it is built is where the creature stands: on the ground for a walker, in the air for a flier (whose rig
 * flaps when it is let go), in the water for a swimmer. That spot is the wish's, aimed along his gaze when he wished.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
final class RigAssembly {

    /** How far from the pillar's foot a creature of this wish may stand. */
    static final double REACH = 8;
    /** A rig older than this (ticks) stood before the wish: not this wish's creature. */
    static final int FRESH_TICKS = 100;
    /** How far up a part waits, out of sight, between the commit and its appearing. */
    static final double AWAY = 200;
    /** How far the title is seen. */
    static final double TITLE_REACH = Titles.REACH;

    /** Every rig being built now, by its carrier: a leaving carrier puts its parts back at once. */
    private static final Map<UUID, RigAssembly> BUILDING = new ConcurrentHashMap<>();
    /** Carriers already built once: a second handoff near them leaves them be. Bounded. */
    private static final java.util.Set<UUID> BUILT = ConcurrentHashMap.newKeySet();

    /** One part: its display and where it stood. */
    static final class Piece {
        final Display display;
        final double hx, hy, hz;
        final float yaw, pitch;
        final float tx, tz;
        final double oy;
        final int glide;
        /** Its place in the lock order, 0 the lowest: it locks on its own tick. */
        int rank;
        boolean locked;

        Piece(Display d) {
            display = d;
            hx = d.getX();
            hy = d.getY();
            hz = d.getZ();
            yaw = d.getYRot();
            pitch = d.getXRot();
            Transformation t = DisplayPoseInvoker.moddingfromamod$createTransformation(d.getEntityData());
            Vector3f tr = t.getTranslation();
            tx = tr.x();
            tz = tr.z();
            oy = tr.y();
            glide = ((DisplayPoseInvoker) d).moddingfromamod$getPosRotInterpolationDuration();
        }

        void moveTo(double x, double y, double z, float yRot, int ease) {
            if (display.isRemoved()) {
                return;
            }
            DisplayPoseInvoker p = (DisplayPoseInvoker) display;
            if (p.moddingfromamod$getPosRotInterpolationDuration() != ease) {
                p.moddingfromamod$setPosRotInterpolationDuration(ease);
            }
            display.snapTo(x, y, z, yRot, pitch);
        }

        void putBack() {
            moveTo(hx, hy, hz, yaw, 0);
            if (!display.isRemoved()) {
                ((DisplayPoseInvoker) display).moddingfromamod$setPosRotInterpolationDuration(glide);
            }
        }

        /** Where the part's centre is when it stands. */
        double[] centre() {
            double[] o = AssemblyPlan.offsetAt(tx, tz, yaw);
            return new double[]{hx + o[0], hy + oy, hz + o[1]};
        }
    }

    /** One creature being built. */
    static final class Built {
        final Mob carrier;
        final boolean hadNoAi;
        final List<Piece> pieces = new ArrayList<>();
        final double cx, cy, cz;
        final double extent, top;
        final boolean giant;
        final int orbit;
        final String name;
        boolean landed;
        /** Its parts have appeared (before that they wait out of sight, and appear without gliding in). */
        boolean shown;

        Built(Mob carrier, List<Display> displays) {
            this.carrier = carrier;
            this.hadNoAi = carrier.isNoAi();
            cx = carrier.getX();
            cy = carrier.getY();
            cz = carrier.getZ();
            double ext = Math.max(carrier.getBbWidth(), carrier.getBbHeight()), tp = 0.01;
            for (Display d : displays) {
                Piece p = new Piece(d);
                pieces.add(p);
                double[] c = p.centre();
                Vector3f sc = DisplayPoseInvoker.moddingfromamod$createTransformation(d.getEntityData()).getScale();
                double big = Math.max(Math.abs(sc.x()), Math.max(Math.abs(sc.y()), Math.abs(sc.z())));
                ext = Math.max(ext, Math.max(2 * Math.hypot(c[0] - cx, c[2] - cz), c[1] - cy + big));
                tp = Math.max(tp, c[1] - cy + big / 2);
            }
            extent = ext;
            top = tp;
            giant = AssemblyPlan.giant(ext);
            // bottom first: the legs lock before the head
            List<Piece> order = new ArrayList<>(pieces);
            order.sort(Comparator.comparingDouble(p -> p.centre()[1]));
            for (int r = 0; r < order.size(); r++) {
                order.get(r).rank = r;
            }
            orbit = AssemblyPlan.orbitTicks(pieces.size());
            name = nameOf(carrier);
        }

        double radius() {
            return giant ? Math.max(2.0, extent * 0.5 + 1.0) : AssemblyPlan.radius(extent);
        }
    }

    final ServerLevel level;
    final double fx, fy, fz;
    final IntUnaryOperator particles;
    final List<Built> built = new ArrayList<>();
    /** A rig was taken over (its timing holds even if the creature then leaves). */
    boolean claimed;
    /** The latest finish of any rig taken over, in orbit ticks. */
    int done;
    boolean over;
    /** Whose wish builds it (set by its handoff), so a friendly creature knows whom to come to. */
    UUID owner;

    RigAssembly(ServerLevel level, double fx, double fy, double fz, IntUnaryOperator particles) {
        this.level = level;
        this.fx = fx;
        this.fy = fy;
        this.fz = fz;
        this.particles = particles;
    }

    /** The finish, in orbit ticks: the latest of the rigs taken over. */
    int done() {
        return done;
    }

    /** Was a creature built here (its clock is the handoff's)? */
    boolean any() {
        return claimed;
    }

    /** How many of the rigs' parts are being flown (for tests). */
    int parts() {
        int n = 0;
        for (Built b : built) {
            n += b.pieces.size();
        }
        return n;
    }

    /**
     * Take over every fresh rig standing near the pillar that nobody is building: hide its parts until they appear.
     * Called each tick until the first lock, so a creature that stands up mid-orbit joins it.
     */
    int claim() {
        if (over) {
            return 0;
        }
        int took = 0;
        AABB box = new AABB(fx - REACH, fy - REACH, fz - REACH, fx + REACH, fy + REACH, fz + REACH);
        for (Mob m : level.getEntitiesOfClass(Mob.class, box, e -> e.getTags().contains(DisplayRig.RIG_TAG)
                && e.isAlive() && (PRE.containsKey(e.getUUID()) || e.tickCount <= FRESH_TICKS)
                && !BUILDING.containsKey(e.getUUID()) && !BUILT.contains(e.getUUID()))) {
            Waiting w = PRE.remove(m.getUUID());
            Built b = w != null ? w.built : takeOver(m);
            if (b == null) {
                continue;
            }
            built.add(b);
            claimed = true;
            done = Math.max(done, AssemblyPlan.done(b.pieces.size()));
            BUILDING.put(m.getUUID(), this);
            if (BUILT.size() > 256) {
                BUILT.clear();
            }
            BUILT.add(m.getUUID());
            took++;
        }
        return took;
    }

    /** Hold a rig still and send its parts out of sight, remembering where each stood; null when it has none. */
    private static Built takeOver(Mob m) {
        DisplayRig rig = VanillaRigAnimator.rigOf(m);
        if (rig == null) {
            return null;
        }
        List<Display> ds = new ArrayList<>();
        for (Entity e : rig.displays()) {
            if (e instanceof Display d && !(d instanceof Display.TextDisplay) && !d.isRemoved()) {
                ds.add(d);
            }
        }
        if (ds.isEmpty()) {
            return null;
        }
        Built b = new Built(m, ds);
        VanillaRigAnimator.hold(m.getUUID());
        m.setNoAi(true);
        m.setDeltaMovement(0, 0, 0);
        m.getNavigation().stop();
        for (Piece p : b.pieces) {
            p.moveTo(p.hx, p.hy + AWAY, p.hz, p.yaw, 0);
        }
        return b;
    }

    // ---- a creature that stands up under a pillar waits, unseen, for its handoff ---------------------------------

    /** How long a creature that stood up under a pillar waits for its handoff before it is shown anyway (ticks). */
    static final int WAIT_TICKS = 100;

    /** A rig taken out of sight the moment it stood under a pillar, and the tick it is shown anyway. */
    private record Waiting(Built built, long until) {
    }

    /** Rigs waiting for their handoff, by carrier. */
    private static final Map<UUID, Waiting> PRE = new ConcurrentHashMap<>();

    /** Creatures with a cue waiting for an arrival that has not begun ({@link #due}), until the next tick's start. */
    private static final Map<UUID, Mob> PROMISED = new ConcurrentHashMap<>();

    /** Under a standing pillar, or beside a creature handoff that can still build it (a served creature). */
    private static List<WishOrbs.Standing> tops() {
        List<WishOrbs.Standing> tops = new ArrayList<>(WishOrbs.standing());
        tops.addAll(Reveals.claiming());
        return tops;
    }

    private static AABB reach(WishOrbs.Standing t) {
        double foot = t.foot();
        return new AABB(t.x() - REACH, foot - REACH, t.z() - REACH, t.x() + REACH, foot + REACH, t.z() + REACH);
    }

    /** A rig that has just stood up and nobody has taken over yet. */
    private static boolean fresh(Entity e) {
        return e.getTags().contains(DisplayRig.RIG_TAG) && e.isAlive() && e.tickCount <= 2
                && !PRE.containsKey(e.getUUID()) && !BUILDING.containsKey(e.getUUID()) && !BUILT.contains(e.getUUID());
    }

    /**
     * Has this creature stood up under a pillar in this very tick, so that the next one takes it out of sight
     * ({@link #onServerTickPre})? Its arrival is ahead of it: a wish that made it a pet in the same tick once had it
     * come to him with hearts while its parts were still flying in.
     */
    static boolean due(Entity e) {
        if (!(e instanceof Mob) || !fresh(e) || !PillarLook.evolved()) {
            return false;
        }
        for (WishOrbs.Standing t : tops()) {
            if (t.level() == e.level() && reach(t).intersects(e.getBoundingBox())) {
                return true;
            }
        }
        return false;
    }

    /** A cue waits for {@code e}'s arrival: if that turns out never to begin, the next tick's start ends it. */
    static void promise(Entity e) {
        if (e instanceof Mob m && due(m)) {
            PROMISED.put(m.getUUID(), m);
        }
    }

    /** Every promised creature that was not taken over after all has arrived: what waits for it plays now. */
    private static void keepPromises() {
        for (Mob m : new ArrayList<>(PROMISED.values())) {
            PROMISED.remove(m.getUUID());
            if (!PRE.containsKey(m.getUUID()) && !BUILDING.containsKey(m.getUUID())) {
                ArrivalCues.arrived(m);
            }
        }
    }

    /**
     * <b>Before anything is sent of it.</b> A creature a wish makes stands up between two ticks (a command, a tool
     * call); the first thing a client is sent of it is where its parts stand, on the next tick. The handoff that builds
     * it starts on that tick's end, so for a tick the whole creature stood there and then vanished into its parts (it
     * was filmed: two frames of the rock golem). So at the very start of the tick, a rig that has just stood up near a
     * standing evolved pillar (a wish whose moment has not played yet: the pillar goes when it does) is taken out of
     * sight at once, and the handoff takes it from there. Shown anyway after {@link #WAIT_TICKS}.
     */
    @SubscribeEvent
    public static void onServerTickPre(net.neoforged.neoforge.event.tick.ServerTickEvent.Pre event) {
        long now = event.getServer().getTickCount();
        if (!PRE.isEmpty()) {
            for (var it = PRE.entrySet().iterator(); it.hasNext(); ) {
                Waiting w = it.next().getValue();
                if (now >= w.until() || w.built().carrier.isRemoved()) {
                    putBack(w.built());
                    it.remove();
                }
            }
        }
        if (PillarLook.evolved()) {
            for (WishOrbs.Standing t : tops()) {
                for (Mob m : t.level().getEntitiesOfClass(Mob.class, reach(t), RigAssembly::fresh)) {
                    Built b = takeOver(m);
                    if (b != null) {
                        PRE.put(m.getUUID(), new Waiting(b, now + WAIT_TICKS));
                    }
                }
            }
        }
        keepPromises();
    }

    /** The server stopping: every waiting creature is shown again before it is saved. */
    @SubscribeEvent
    public static void onServerStopping(net.neoforged.neoforge.event.server.ServerStoppingEvent event) {
        for (Waiting w : PRE.values()) {
            putBack(w.built());
        }
        PRE.clear();
        PROMISED.clear();
    }

    /** Is this carrier out of sight, waiting for its handoff? (tests) */
    static boolean waiting(UUID carrier) {
        return carrier != null && PRE.containsKey(carrier);
    }

    /** One orbit tick, {@code k} from 1 (the parts appear) to {@link AssemblyPlan#done()} (the finish). */
    void step(int k) {
        if (over) {
            return;
        }
        float click = -1;
        for (Built b : built) {
            int n = b.pieces.size();
            double r = b.radius(), h = AssemblyPlan.height(b.top, b.giant);
            for (int i = 0; i < n; i++) {
                Piece p = b.pieces.get(i);
                if (p.locked) {
                    continue;
                }
                int lock = AssemblyPlan.lockTick(p.rank, n);
                if (b.giant && k == lock - AssemblyPlan.FALL) {
                    p.moveTo(p.hx, p.hy, p.hz, p.yaw, AssemblyPlan.FALL);     // it falls in from above
                    continue;
                }
                if (k >= lock) {
                    p.locked = true;
                    if (!b.giant) {
                        p.moveTo(p.hx, p.hy, p.hz, p.yaw, AssemblyPlan.GLIDE);
                    }
                    double[] c = p.centre();
                    TravelRing.particles(level, ParticleTypes.END_ROD, c[0], c[1] + 0.5, c[2],
                            particles.applyAsInt(30), 0.2, 0.2, 0.2, 0.25);
                    click = Math.max(click, AssemblyPlan.pitch(p.rank, n));
                    if (b.giant && !b.landed) {
                        b.landed = true;
                        dustRing(b);
                    }
                    continue;
                }
                if (b.giant && k > lock - AssemblyPlan.FALL) {
                    continue;                                                   // falling
                }
                double[] o = AssemblyPlan.orbit(k, i, n, b.orbit, r, h);
                double[] off = AssemblyPlan.offsetAt(p.tx, p.tz, o[3]);
                p.moveTo(b.cx + o[0] - off[0], b.cy + o[1] - p.oy, b.cz + o[2] - off[1], (float) o[3],
                        b.shown ? AssemblyPlan.GLIDE : 0);
            }
            b.shown = true;
        }
        if (click > 0) {
            level.playSound(null, fx, fy, fz, SoundEvents.ANVIL_PLACE, SoundSource.PLAYERS, 1f, click);
        }
        for (Built b : built) {
            if (k < b.orbit) {
                TravelRing.particles(level, ParticleTypes.ENCHANT, b.cx, b.cy + 1.5, b.cz, particles.applyAsInt(20),
                        2, 1, 2, 0.6);
            }
        }
    }

    /** The finish: a flash, its name as a title, and it comes to life. */
    void finish() {
        finish(null);
    }

    /** As {@link #finish()}, for {@code owner}'s wish (his own title is never replaced by another's, {@link Titles}). */
    void finish(UUID owner) {
        if (owner != null) {
            this.owner = owner;
        }
        if (over) {
            return;
        }
        for (Built b : built) {
            TravelRing.particles(level, ParticleTypes.END_ROD, b.cx, b.cy + 1.5, b.cz, particles.applyAsInt(120),
                    0.5, 1, 0.5, 0.4);
            level.playSound(null, b.cx, b.cy, b.cz, SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 2f, 0.8f);
            if (b.top >= RingPlan.ASSEMBLY_TALL) {
                // a tall creature put together "lands": the shared shockwave ring (#3065), in his colour
                ShockRing.at(level, b.cx, b.cy, b.cz, RingPlan.assemblyRadius(b.extent),
                        owner == null ? null : WishOrbs.paletteOf(owner), owner);
            }
        }
        String name = built.isEmpty() ? null : built.get(0).name;
        Titles.send(level, fx, fy, fz, CreatureTitle.of(name), -1, owner);
        end();
    }

    /** Every part back where it stood and every rig let go. Safe to call twice. */
    void end() {
        if (over) {
            return;
        }
        over = true;
        for (Built b : built) {
            putBack(b, true, owner);
        }
        built.clear();
    }

    private static void putBack(Built b) {
        putBack(b, true, null);
    }

    /**
     * Let the rig go; with {@code move}, every part goes back where it stood first. Without (the carrier unloading or
     * changing dimension) the parts are left where they are: they are going with their chunk, and moving an entity
     * while the game walks a chunk's entities to unload them breaks that walk (a ConcurrentModificationException in
     * {@code PersistentEntitySectionManager}, which crashed a Gate B run). Only position and yaw ever moved, and the
     * rig's driver puts every part back on the carrier when it is loaded again.
     */
    private static void putBack(Built b, boolean move) {
        putBack(b, move, null);
    }

    private static void putBack(Built b, boolean move, UUID owner) {
        if (move) {
            for (Piece p : b.pieces) {
                p.putBack();
            }
        }
        if (!b.carrier.isRemoved()) {
            b.carrier.setNoAi(b.hadNoAi);
        }
        VanillaRigAnimator.release(b.carrier.getUUID());
        BUILDING.remove(b.carrier.getUUID());
        ArrivalCues.arrived(b.carrier, owner);      // its arrival is over: what waited for it plays now
    }

    private void dustRing(Built b) {
        double r = Math.max(1.5, b.extent * 0.6);
        var ground = level.getBlockState(BlockPos.containing(b.cx, b.cy - 0.5, b.cz));
        if (!ground.isAir()) {
            BlockParticleOption dust = new BlockParticleOption(ParticleTypes.BLOCK, ground);
            for (int i = 0; i < 24; i++) {
                double a = i / 24.0 * 2 * Math.PI;
                TravelRing.particles(level, dust, b.cx + r * Math.cos(a), b.cy + 0.1, b.cz + r * Math.sin(a),
                        particles.applyAsInt(3), 0.2, 0.05, 0.2, 0.05);
            }
        }
        TravelRing.particles(level, ParticleTypes.CAMPFIRE_COSY_SMOKE, b.cx, b.cy, b.cz, particles.applyAsInt(8),
                r * 0.5, 0.1, r * 0.5, 0.01);
        level.playSound(null, b.cx, b.cy, b.cz, SoundEvents.STONE_BREAK, SoundSource.PLAYERS, 2f, 0.6f);
    }

    /** The creature's name: one he gave it, else its species'. */
    static String nameOf(Mob carrier) {
        if (carrier.hasCustomName() && carrier.getCustomName() != null) {
            return carrier.getCustomName().getString();
        }
        var sp = VanillaRigAnimator.builtFrom(carrier.getUUID());
        return sp == null ? null : sp.name();
    }

    /** Is this carrier being built right now? (tests) */
    static boolean building(UUID carrier) {
        return carrier != null && BUILDING.containsKey(carrier);
    }

    /** A carrier leaving mid-build (killed, unloaded, taken away): its parts go back first, before anyone takes them. */
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void onLeave(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide()) {
            return;
        }
        Entity e = event.getEntity();
        // killed: put the parts back now, so its death removes them where the creature stood, not in mid-air; any
        // other way out (an unload above all) only lets the rig go, and touches no entity
        boolean move = e.getRemovalReason() == Entity.RemovalReason.KILLED;
        Waiting w = PRE.remove(e.getUUID());
        if (w != null) {
            putBack(w.built(), move);
        }
        RigAssembly a = BUILDING.get(e.getUUID());
        if (a == null) {
            return;
        }
        for (var it = a.built.iterator(); it.hasNext(); ) {
            Built b = it.next();
            if (b.carrier.getUUID().equals(e.getUUID())) {
                putBack(b, move);
                it.remove();
            }
        }
    }
}
