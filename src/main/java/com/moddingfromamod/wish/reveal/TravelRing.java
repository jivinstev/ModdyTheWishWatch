package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.moddingfromamod.ModdingFromAModMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Go somewhere, in the game: the pillar folds into a ring that drops over the wisher, who is gone; at the landing a
 * ring drops and he is standing inside it</b> (#3072 in the design tracker; the timing and the landing rules are
 * {@link TravelPlan}'s).
 *
 * <p><b>Every trip Moddy takes a player on comes through {@link #go(ServerPlayer, Target)}</b>: a wish's
 * {@code take_me_to} (a place, a dimension, a mod's structure, another player, one of his creatures, something he
 * made), a ready-made Go somewhere ({@code wishvisit}: a watch button, a saved or served wish, which folds its own
 * pillar like a typed one), "take me to my wish" and "take me back" ({@code WishGo}), and the Go Home item. A trip
 * that is not a wish's folds no pillar: the ring forms over him, in his {@link PillarPalette} colour. Moddy's
 * automatic save from a death loop ({@code world/RespawnGuard}) is not a trip he asked for: it is instant, no ring. Vanilla's own teleports (a pearl, a portal, an operator's {@code /tp}) never come
 * here. {@code TravelEntryTest} (Gate A) fails a new {@code Teleports.player} call outside the few kept instant on
 * purpose. With the ring on, the teleport waits {@link TravelPlan#GO}
 * ticks (under a second) while both rings play, each in its own place and dimension, so whoever stands at either end
 * sees that end whole; the tool waits for the landing before it answers. With it off ({@code reveal.travelRing off},
 * the kill switch) {@link #go} teleports at once, as before.
 *
 * <p>Only display entities (glowing stained glass in the wisher's {@link PillarPalette} colour), particles and sounds,
 * so a vanilla Java client and a Bedrock client through Geyser both see it; no camera or tick-rate change, no block is
 * placed or broken. Its displays are {@link Fx}'s, tagged {@link Fx#TAG}, so a restart sweeps them and a copy saved
 * with an unloading chunk is refused when it loads ({@code WishOrbs.onJoin}). A ring is drawn only when the shared
 * {@link FxBudget} has room for it; without room the trip still goes, with particles and sound.
 *
 * <p>The hard cases, decided here:
 * <ul>
 *   <li><b>another dimension</b>: each ring is made in its own level; neither needs the other;</li>
 *   <li><b>a far or unloaded landing</b>: a ticket loads it; the arrival ring and the teleport wait for it, and he
 *   waits in the closed ring, at most {@link TravelPlan#MAX_HOLD} ticks before it is loaded by force;</li>
 *   <li><b>a moving target</b> (another player, a creature of his): aimed again every step and at the landing, behind
 *   it, so he lands beside where it is then; the arrival ring follows it;</li>
 *   <li><b>an unsafe landing</b> (in a wall, in lava, head under water, on fire or magma, over the void): the nearest
 *   safe spot within {@link TravelPlan#SEARCH_RADIUS}, then a wider look ({@link TravelPlan#WIDE_RADIUS} sideways,
 *   {@link TravelPlan#WIDE_HEIGHT} up or down); none, and he is not moved and is told why. A long drop with
 *   ground below lands him with a short slow fall;</li>
 *   <li><b>he leaves, dies or changes dimension mid-trip</b>: the trip is called off and both rings go;</li>
 *   <li><b>the server stops</b>: every trip is called off and its displays removed.</li>
 * </ul>
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class TravelRing {

    private static final Logger LOGGER = LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    /** The setting: {@code on} (the default) plays the ring; {@code off} teleports at once, as before. */
    public static final String KNOB = com.moddingfromamod.config.SettingsCatalog.TRAVEL_RING;

    /** The system property that sets it on a server (wins over the setting): {@code -Dmoddingfromamod.reveal.travelRing=off}. */
    public static final String PROPERTY = "moddingfromamod.reveal.travelRing";

    /** Every ring display's own tag, beside {@link Fx#TAG}: {@code moddy_travel_fx_<trip>}. */
    public static final String TAG = "moddy_travel_fx";

    private static volatile Boolean forTest;

    /** The trips under way, by the traveller. */
    private static final Map<UUID, Trip> TRIPS = new ConcurrentHashMap<>();

    private static final AtomicInteger SEQ = new AtomicInteger();

    /** How long a tool waits for the landing before it answers anyway. */
    public static final long LANDING_WAIT_MS = 12_000;

    private TravelRing() {
    }

    /** Is the ring on? ON when unset; {@code reveal.travelRing off} or the system property turns it off. */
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

    /** How a trip ended. */
    public enum Outcome {
        /** Under way. */
        TRAVELLING,
        /** He went where he was aimed (or the nearest safe spot to it). */
        WENT,
        /** The landing was not safe and nowhere near it was: he was not moved. */
        STAYED_UNSAFE,
        /** He left, died or changed dimension mid-trip, or the server stopped: he was not moved. */
        CALLED_OFF
    }

    /** One trip: what the tool waits on, and what a test reads. */
    public static final class Trip {
        final ServerPlayer player;
        final ServerLevel from;
        final ServerLevel to;
        double tx, ty, tz;
        float yaw, pitch;
        final Entity follow;
        /** How a moving target is landed beside (a creature's own landing, #446); null: behind it, as before. */
        java.util.function.Function<Entity, double[]> landing;
        final PillarPalette palette;
        final BlockState glass;
        final double[] pillar;
        final String tag;
        final boolean drawn;
        final List<Entity> dep = new ArrayList<>();
        final List<Entity> arr = new ArrayList<>();
        double dx, dy, dz;            // the departure ring's centre: his feet until he goes
        int age;
        int readyAt = -1;
        int go = -1;
        boolean gone;
        int ended = -1;
        boolean givenBack;
        String why = "";
        volatile Outcome outcome = Outcome.TRAVELLING;
        final CompletableFuture<Boolean> landed = new CompletableFuture<>();
        double landedX, landedY, landedZ;
        int depDrawn, arrDrawn;
        int arrGlide = -1;            // the arrival segments' teleport_duration when spawned
        volatile boolean over;
        boolean ringed = true;

        Trip(ServerPlayer player, ServerLevel to, double x, double y, double z, float yaw, float pitch,
             Entity follow, PillarPalette palette, double[] pillar, boolean drawn) {
            this.player = player;
            this.from = player.level();
            this.to = to;
            this.tx = x;
            this.ty = y;
            this.tz = z;
            this.yaw = yaw;
            this.pitch = pitch;
            this.follow = follow;
            this.palette = palette == null ? PillarPalette.CYAN : palette;
            this.glass = glassFor(this.palette);
            this.pillar = pillar;
            this.tag = TAG + "_" + SEQ.incrementAndGet();
            this.drawn = drawn;
            this.dx = player.getX();
            this.dy = player.getY();
            this.dz = player.getZ();
        }

        /**
         * Wait (off the server thread) until he lands or the trip is called off; at most {@code maxMs}. True when he
         * went. On the server thread it never waits: it answers what is known now.
         */
        public boolean await(long maxMs) {
            MinecraftServer server = player.level().getServer();
            if (server != null && server.isSameThread()) {
                return Boolean.TRUE.equals(landed.getNow(null));
            }
            try {
                return Boolean.TRUE.equals(landed.get(maxMs, TimeUnit.MILLISECONDS));
            } catch (java.util.concurrent.TimeoutException e) {
                return false;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            } catch (java.util.concurrent.ExecutionException e) {
                return false;
            }
        }

        public Outcome outcome() {
            return outcome;
        }

        /** Why he was not moved, in words a tool can pass on; empty when he went. */
        public String why() {
            return why;
        }

        /** Its displays' own tag (Gate B counts them). */
        public String tag() {
            return tag;
        }

        /** Was a ring drawn (the budget had room and the switch was on)? */
        public boolean drawn() {
            return drawn;
        }

        /** Where he landed: {x, y, z}; meaningless until {@link #outcome} is {@link Outcome#WENT}. */
        public double[] landedAt() {
            return new double[]{landedX, landedY, landedZ};
        }

        /** The tick he went (or will), counted from the trip's start; -1 while the landing is not ready. */
        public int goTick() {
            return go;
        }

        /** The tick the landing was first ready (loaded and ticking), or -1. */
        public int readyAt() {
            return readyAt;
        }

        public ServerLevel departureLevel() {
            return from;
        }

        public ServerLevel arrivalLevel() {
            return to;
        }

        /** How many segments the departure ring was drawn with (0: not drawn yet, or no room). */
        public int departureDrawn() {
            return depDrawn;
        }

        /** How many segments the arrival ring was drawn with. */
        public int arrivalDrawn() {
            return arrDrawn;
        }

        /**
         * How many ticks a client eases each move of the arrival ring, read off its segments as they were spawned (their
         * {@code teleport_duration}, which the add-entity packet carries): the same on every one, or -1 when they
         * differed or none was drawn.
         */
        public int arrivalGlide() {
            return arrGlide;
        }

        /** Both rings are gone and every display removed. */
        public boolean over() {
            return over;
        }

        /** Did it go through the ring (false: the switch was off, or a stand-in player, and he went at once)? */
        public boolean ringed() {
            return ringed;
        }

        /** The colour both rings are drawn in: the wisher's own {@link PillarPalette}. */
        public PillarPalette palette() {
            return palette;
        }

        /** Did a wish's pillar fold into the departure ring (false: the ring formed over him)? */
        public boolean foldedAPillar() {
            return pillar != null;
        }

        /**
         * <b>Do {@code then} once the trip has ended</b> (he went, stayed because the landing was unsafe, or it was
         * called off; read {@link #outcome}), on the server thread: at once when it already has (the switch off). What
         * a caller used to do straight after its teleport goes here: the arrival grace, the "here it is", the
         * remembered landing. A {@code then} that throws is logged, never the trip's end.
         */
        public Trip then(java.util.function.Consumer<Trip> then) {
            landed.whenComplete((ok, err) -> {
                try {
                    then.accept(this);
                } catch (RuntimeException e) {
                    LOGGER.warn("[travel] what was to follow {}'s trip threw", player.getScoreboardName(), e);
                }
            });
            return this;
        }
    }

    /**
     * <b>Where a trip goes</b>: the level and spot, the way he faces on landing, a target that may move (another
     * player, a creature: aimed at again until he lands; or null) and the wish making the trip, whose pillar folds into
     * the ring: {@link #thisWish()} (the wish this thread is granting, as {@code take_me_to} does), {@link #ofWish}
     * (a named wish: a served or saved Go somewhere, a watch button), or none.
     */
    public record Target(ServerLevel level, double x, double y, double z, float yaw, float pitch, Entity follow,
                         boolean wish, UUID wishId, java.util.function.Function<Entity, double[]> landing) {

        /** A spot, with no wish: the ring forms over him (a "take me back", the Go Home item). */
        public static Target at(ServerLevel level, double x, double y, double z, float yaw, float pitch) {
            return new Target(level, x, y, z, yaw, pitch, null, false, null, null);
        }

        /** The same, aimed again at {@code e} until he lands. */
        public Target following(Entity e) {
            return new Target(level, x, y, z, yaw, pitch, e, wish, wishId, null);
        }

        /**
         * The same, landed beside {@code e} by its own landing (#446: a creature's, from its bounds): asked again as he
         * lands, {@code {x, y, z, yaw, pitch}}, or null to keep the spot it was aimed at. Asked once, at the landing,
         * since a landing may make a pad.
         */
        public Target following(Entity e, java.util.function.Function<Entity, double[]> landing) {
            return new Target(level, x, y, z, yaw, pitch, e, wish, wishId, landing);
        }

        /**
         * The same, made by the wish this thread is granting (its pillar folds into the ring, and its end plays no
         * second burst where he no longer is). Only a wish's own tool asks for this: a trip on the server thread
         * (a button, a command) has no wish of its own, and "the one live wish" there may be another one of his.
         */
        public Target thisWish() {
            return new Target(level, x, y, z, yaw, pitch, follow, true, wishId, landing);
        }

        /**
         * The same, made by wish {@code id}: a ready-made Go somewhere (a watch button, a saved or served wish) whose
         * pillar folds into the ring exactly as a typed one's does. Null leaves it a trip with no wish.
         */
        public Target ofWish(UUID id) {
            return new Target(level, x, y, z, yaw, pitch, follow, wish, id, landing);
        }
    }

    /** A trip that is already over: he went at once (the switch is off, or a stand-in player). */
    private static Trip done(ServerPlayer p, ServerLevel to, double x, double y, double z, float yaw, float pitch) {
        Trip t = new Trip(p, to, x, y, z, yaw, pitch, null, null, null, false);
        t.outcome = Outcome.WENT;
        t.gone = true;
        t.landedX = x;
        t.landedY = y;
        t.landedZ = z;
        t.ringed = false;
        t.landed.complete(true);
        t.over = true;
        return t;
    }

    /** {@link #go(ServerPlayer, Target)} to a spot, with no target to follow and no wish. */
    public static Trip go(ServerPlayer p, ServerLevel to, double x, double y, double z, float yaw, float pitch) {
        return go(p, to == null ? null : Target.at(to, x, y, z, yaw, pitch));
    }

    /**
     * <b>Take {@code p} to {@code target}</b>, with the ring: the one way Moddy moves a player somewhere. Server
     * thread. The trip it returns is under way; {@link Trip#then} says what follows the landing.
     */
    public static Trip go(ServerPlayer p, Target target) {
        if (p == null || target == null || target.level() == null) {
            return null;
        }
        ServerLevel to = target.level();
        double x = target.x(), y = target.y(), z = target.z();
        float yaw = target.yaw(), pitch = target.pitch();
        Entity follow = target.follow();
        if (!on() || p instanceof net.neoforged.neoforge.common.util.FakePlayer) {
            com.moddingfromamod.compat.Teleports.player(p, to, x, y, z, yaw, pitch);
            Trip t = done(p, to, x, y, z, yaw, pitch);
            LAST.put(p.getUUID(), t);
            return t;
        }
        Trip old = TRIPS.remove(p.getUUID());
        if (old != null) {
            callOff(old, "another trip started");   // the newer wish wins
        }
        // The wish's pillar folds into the ring: taken from the orbs (it is not rebuilt for the rest of the wish), and
        // the wish's end plays no second moment where he no longer is.
        double[] pillar = null;
        com.moddingfromamod.marshal.WishRun run = null;
        UUID wishId = target.wishId();
        if (wishId == null && target.wish()) {
            run = com.moddingfromamod.agent.AgentContext.currentRun();
            if (run != null && p.getUUID().equals(run.playerId())) {
                wishId = run.wishId();
            }
        }
        if (wishId != null) {
            String here = p.level().dimension().identifier().toString();
            var spot = run == null ? null : run.anchor();
            double[] orb = WishOrbs.release(wishId);
            if (orb != null && (spot == null || here.equals(spot.dimension()))) {
                pillar = new double[]{orb[0], orb[1] - OrbShape.ORB_HEIGHT, orb[2]};
            }
            Reveals.playedElsewhere(wishId);
        }
        boolean drawn = FxBudget.SHARED.takeDisplays(2 * TravelPlan.RING_SEGMENTS);
        Trip t = new Trip(p, to, x, y, z, yaw, pitch, follow, WishOrbs.paletteOf(p.getUUID()), pillar, drawn);
        t.landing = target.landing();
        // load the landing (a ticket times out by itself, as a portal's does)
        to.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(BlockPos.containing(x, y, z)), 3);
        TRIPS.put(p.getUUID(), t);
        LAST.put(p.getUUID(), t);
        LOGGER.info("[travel] {} sets off to {} {},{},{} (ring {}, {})", p.getScoreboardName(),
                to.dimension().identifier(), (int) Math.floor(x), (int) Math.floor(y), (int) Math.floor(z),
                drawn ? "drawn" : "not drawn: the budget is full",
                pillar != null ? "the wish's pillar folds into it" : "no pillar to fold");
        step(t);
        return t;
    }

    /** Is {@code player} mid-trip? */
    public static boolean travelling(UUID player) {
        return player != null && TRIPS.containsKey(player);
    }

    /** How many trips are under way. */
    public static int active() {
        return TRIPS.size();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick();
    }

    /** One tick of every trip, and of every ring still fading after a landing. Public for tests. */
    public static void tick() {
        for (Trip t : new ArrayList<>(LINGERING)) {
            t.age++;
            if (t.age >= t.ended) {
                end(t);
            }
        }
        for (Trip t : new ArrayList<>(TRIPS.values())) {
            t.age++;
            try {
                step(t);
            } catch (RuntimeException e) {
                LOGGER.warn("[travel] a trip step threw; calling it off", e);
                callOff(t, "something went wrong");
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopping(ServerStoppingEvent event) {
        stopAll();
    }

    /** The last trip {@code player} set off on (for tests), or null. */
    public static Trip lastTrip(UUID player) {
        return player == null ? null : LAST.get(player);
    }

    private static final Map<UUID, Trip> LAST = new ConcurrentHashMap<>();

    /** What {@link #stopAll} does, for one trip only (a test beside others in its batch). */
    public static void callOffForTest(Trip t) {
        if (t != null) {
            callOff(t, "the world is closing");
        }
    }

    /** Call every trip off and remove every ring now: the server stopping (and its test). */
    public static void stopAll() {
        for (Trip t : new ArrayList<>(TRIPS.values())) {
            callOff(t, "the world is closing");
        }
        for (Trip t : new ArrayList<>(LINGERING)) {
            end(t);
        }
        TRIPS.clear();
        LINGERING.clear();
        LAST.clear();
    }

    // ---- one step -----------------------------------------------------------------------------------------------

    private static void step(Trip t) {
        ServerPlayer p = t.player;
        if (!t.gone) {
            if (p.isRemoved() || !p.isAlive()) {
                callOff(t, p.isAlive() ? "he left the world" : "he died on the way");
                return;
            }
            if (p.level() != t.from) {
                callOff(t, "he went to another dimension on his own");
                return;
            }
            t.dx = p.getX();
            t.dy = p.getY();
            t.dz = p.getZ();
        }
        if (t.follow != null && !t.gone && t.landing == null) {
            aim(t);
        }
        if (t.readyAt < 0) {
            BlockPos dest = BlockPos.containing(t.tx, t.ty, t.tz);
            if (t.to.isPositionEntityTicking(dest)) {
                t.readyAt = t.age;
            } else if (TravelPlan.forceLoad(t.age, t.readyAt)) {
                t.to.getChunk(dest.getX() >> 4, dest.getZ() >> 4);   // waited long enough: load it now
                t.readyAt = t.age;
            }
            if (t.readyAt >= 0) {
                t.go = TravelPlan.goTick(t.readyAt);
            }
        }
        departure(t);
        arrival(t);
        if (!t.gone && t.go >= 0 && t.age >= t.go) {
            land(t);
        }
    }

    /** A moving target: aim behind it, where it is now (kept when it is in another level than the landing's). */
    private static void aim(Trip t) {
        Entity f = t.follow;
        if (f.isRemoved() || f.level() != t.to) {
            return;
        }
        if (t.landing != null) {   // its own landing (a creature's: in front of it, a pad where it flies)
            double[] l = t.landing.apply(f);
            if (l != null) {
                t.tx = l[0];
                t.ty = l[1];
                t.tz = l[2];
                t.yaw = (float) l[3];
                t.pitch = (float) l[4];
            }
            return;
        }
        BlockPos at = f.blockPosition().relative(f.getDirection().getOpposite());
        for (int i = 0; i < 4 && !free(t.to, at); i++) {
            at = at.above();
        }
        t.tx = at.getX() + 0.5;
        t.ty = at.getY();
        t.tz = at.getZ() + 0.5;
    }

    private static void departure(Trip t) {
        int a = t.age;
        double footY = t.dy;
        if (a == 0) {
            flash(t.from, t.dx, t.dy + 1.0, t.dz, t.palette, 1.0);
            sound(t.from, t.dx, t.dy, t.dz, SoundEvents.BEACON_POWER_SELECT, 2.0f, 1.2f);
            if (t.drawn) {
                double[][] hoop = TravelPlan.hoop(TravelPlan.RING_SEGMENTS, TravelPlan.RING_RADIUS);
                for (int i = 0; i < hoop.length; i++) {
                    double x, y, z;
                    if (t.pillar != null) {   // stood up the pillar, to fold
                        x = t.pillar[0];
                        y = t.pillar[1] + TravelPlan.columnHeight(i, hoop.length, OrbShape.ORB_HEIGHT * 2);
                        z = t.pillar[2];
                    } else {                  // no pillar: the ring forms over him
                        x = t.dx + hoop[i][0];
                        y = footY + TravelPlan.FOLD_HEIGHT;
                        z = t.dz + hoop[i][1];
                    }
                    Entity d = segment(t.from, t.glass, t.palette, x, y, z, t.tag);
                    if (d != null) {
                        t.dep.add(d);
                    }
                }
                t.depDrawn = t.dep.size();
            }
        } else if (a == TravelPlan.FOLD && t.pillar != null) {
            sound(t.from, t.pillar[0], t.pillar[1], t.pillar[2], SoundEvents.BEACON_DEACTIVATE, 2.0f, 1.6f);
            moveRing(t.dep, t.pillar[0], t.pillar[1] + TravelPlan.FOLD_HEIGHT, t.pillar[2], TravelPlan.RING_RADIUS,
                    TravelPlan.GLIDE);
            particles(t.from, ParticleTypes.END_ROD, t.pillar[0], t.pillar[1] + TravelPlan.FOLD_HEIGHT, t.pillar[2],
                    20, 0.6, 0.1, 0.6, 0.02);
        } else if (a == TravelPlan.FLY) {
            moveRing(t.dep, t.dx, footY + TravelPlan.FOLD_HEIGHT, t.dz, TravelPlan.RING_RADIUS, 6);
        } else if (!t.gone && a >= TravelPlan.DROP && (a - TravelPlan.DROP) % 2 == 0) {
            if (a == TravelPlan.DROP) {
                sound(t.from, t.dx, t.dy, t.dz, SoundEvents.TRIDENT_RIPTIDE_1.value(), 2.0f, 1.4f);
            }
            // round his feet, following him if he steps; a long wait (an unloaded landing) shimmers
            moveRing(t.dep, t.dx, footY + TravelPlan.DROPPED_HEIGHT, t.dz, TravelPlan.RING_RADIUS,
                    a == TravelPlan.DROP ? TravelPlan.GLIDE : FxGlide.easeFor(2));
            if (a > TravelPlan.GO && a % 4 == 0) {
                particles(t.from, ParticleTypes.END_ROD, t.dx, footY + 0.6, t.dz, 4, 0.5, 0.4, 0.5, 0.01);
            }
        }
    }

    private static void arrival(Trip t) {
        int start = TravelPlan.arrivalStart(t.readyAt);
        if (start < 0 || t.gone && t.age > t.go) {
            return;
        }
        int a = t.age;
        if (a == start) {
            sound(t.to, t.tx, t.ty, t.tz, SoundEvents.AMETHYST_BLOCK_CHIME, 2.0f, 1.3f);
            particles(t.to, ParticleTypes.END_ROD, t.tx, t.ty + TravelPlan.ARRIVAL_HEIGHT, t.tz, 16, 0.6, 0.1, 0.6, 0.02);
            if (t.drawn) {
                double[][] hoop = TravelPlan.hoop(TravelPlan.RING_SEGMENTS, TravelPlan.RING_RADIUS);
                for (double[] h : hoop) {
                    Entity d = segment(t.to, t.glass, t.palette, t.tx + h[0], t.ty + TravelPlan.ARRIVAL_HEIGHT,
                            t.tz + h[1], t.tag);
                    if (d != null) {
                        // Its glide from the first update: a duration changed in the same tick as a move reaches the
                        // client after that move, so the drop used to run on the spawn's glide and halt.
                        Fx.glide(d, TravelPlan.ARRIVAL_GLIDE);
                        t.arr.add(d);
                    }
                }
                t.arrDrawn = t.arr.size();
                t.arrGlide = glideOf(t.arr);
            }
        } else if (a > start && (TravelPlan.arrivalDropMove(a - start) || t.follow != null && a % 2 == 0)) {
            // the drop, on a cadence eased past its gap (#435's glide rule); a moving target is followed on the same one
            moveRing(t.arr, t.tx, t.ty + TravelPlan.arrivalRingHeight(a - start), t.tz, TravelPlan.RING_RADIUS,
                    TravelPlan.ARRIVAL_GLIDE);
        }
    }

    /** The landing: judged, moved to the nearest safe spot if it must be, then the teleport and both ends' burst. */
    private static void land(Trip t) {
        ServerPlayer p = t.player;
        if (t.follow != null) {
            aim(t);
        }
        BlockPos want = BlockPos.containing(t.tx, t.ty, t.tz);
        BlockPos at = want;
        TravelPlan.Landing judged = judge(t.to, want);
        if (judged == TravelPlan.Landing.UNSAFE) {
            LOGGER.info("[travel] {}'s landing {} in {} is not safe (feet {}, head {}, below {}); looking near it",
                    p.getScoreboardName(), want.toShortString(), t.to.dimension().identifier(),
                    t.to.getBlockState(want).getBlock(), t.to.getBlockState(want.above()).getBlock(),
                    t.to.getBlockState(want.below()).getBlock());
            at = null;
            for (List<int[]> order : List.of(TravelPlan.searchOrder(TravelPlan.SEARCH_RADIUS),
                    TravelPlan.wideSearchOrder())) {
                for (int[] o : order) {
                    BlockPos c = want.offset(o[0], o[1], o[2]);
                    TravelPlan.Landing j = judge(t.to, c);
                    if (j != TravelPlan.Landing.UNSAFE) {
                        at = c;
                        judged = j;
                        break;
                    }
                }
                if (at != null) {
                    break;
                }
            }
        }
        t.gone = true;
        t.go = t.age;
        if (at == null) {
            t.outcome = Outcome.STAYED_UNSAFE;
            t.why = "the place he was going to is not safe to stand in (a wall, lava, deep water or nothing below), "
                    + "and nowhere near it was either";
            p.sendSystemMessage(Component.literal("That place isn't safe to land in, so you stayed here."));
            LOGGER.info("[travel] {} stayed: no safe landing near {}", p.getScoreboardName(), want.toShortString());
            sound(t.from, t.dx, t.dy, t.dz, SoundEvents.NOTE_BLOCK_BASS.value(), 1.5f, 0.7f);
            t.landed.complete(false);
        } else {
            double x = at.equals(want) ? t.tx : at.getX() + 0.5;
            double z = at.equals(want) ? t.tz : at.getZ() + 0.5;
            double y = at.equals(want) ? t.ty : at.getY();
            com.moddingfromamod.compat.Teleports.player(p, t.to, x, y, z, t.yaw, t.pitch);
            if (judged == TravelPlan.Landing.SAFE_SLOW_FALL) {
                p.addEffect(new net.minecraft.world.effect.MobEffectInstance(
                        net.minecraft.world.effect.MobEffects.SLOW_FALLING, 20 * 6, 0, false, false));
            }
            t.landedX = x;
            t.landedY = y;
            t.landedZ = z;
            t.tx = x;
            t.ty = y;
            t.tz = z;
            t.outcome = Outcome.WENT;
            // he is gone from the ring...
            particles(t.from, ParticleTypes.END_ROD, t.dx, t.dy + 1, t.dz, 40, 0.3, 0.6, 0.3, 0.05);
            particles(t.from, new DustParticleOptions(t.palette.halo() & 0xFFFFFF, 1.5f), t.dx, t.dy + 1, t.dz, 40,
                    0.3, 0.8, 0.3, 0);
            sound(t.from, t.dx, t.dy, t.dz, SoundEvents.ENDERMAN_TELEPORT, 2.0f, 1.3f);
            // ...and standing in this one
            particles(t.to, ParticleTypes.END_ROD, x, y + 1, z, 40, 0.3, 0.6, 0.3, 0.05);
            sound(t.to, x, y, z, SoundEvents.PLAYER_LEVELUP, 1.5f, 1.8f);
            LOGGER.info("[travel] {} landed at {},{},{} in {}", p.getScoreboardName(), (int) Math.floor(x),
                    (int) Math.floor(y), (int) Math.floor(z), t.to.dimension().identifier());
            t.landed.complete(true);
        }
        // both rings fade: the departure one rises and shrinks, the arrival one spreads and shrinks
        liftAndShrink(t.dep, t.dx, t.dy + 1.4, t.dz, TravelPlan.RING_RADIUS * 0.6);
        liftAndShrink(t.arr, t.tx, t.ty + 0.1, t.tz, TravelPlan.RING_RADIUS * 1.9);
        TRIPS.remove(p.getUUID(), t);
        t.ended = TravelPlan.endTick(t.go);
        LINGERING.add(t);
    }

    /** Trips whose rings are still fading after he went. */
    private static final java.util.Set<Trip> LINGERING = ConcurrentHashMap.newKeySet();

    /** Called off: he is not moved, and both rings go now. */
    private static void callOff(Trip t, String why) {
        TRIPS.remove(t.player.getUUID(), t);
        if (t.outcome == Outcome.TRAVELLING) {
            t.outcome = Outcome.CALLED_OFF;
            t.why = why;
            t.landed.complete(false);
            LOGGER.info("[travel] {}'s trip called off: {}", t.player.getScoreboardName(), why);
        }
        end(t);
    }

    private static void end(Trip t) {
        LINGERING.remove(t);
        TRIPS.remove(t.player.getUUID(), t);
        int n = 0;
        for (Entity e : t.dep) {
            if (e != null && !e.isRemoved()) {
                e.discard();
            }
            n++;
        }
        for (Entity e : t.arr) {
            if (e != null && !e.isRemoved()) {
                e.discard();
            }
            n++;
        }
        t.dep.clear();
        t.arr.clear();
        t.over = true;
        if (t.drawn && !t.givenBack) {
            FxBudget.SHARED.giveBack(2 * TravelPlan.RING_SEGMENTS);
            t.givenBack = true;
        }
        if (n > 0 && t.from != null) {
            particles(t.from, ParticleTypes.END_ROD, t.dx, t.dy + 1.4, t.dz, 6, 0.2, 0.2, 0.2, 0.03);
        }
    }

    // ---- the landing judged on the world ------------------------------------------------------------------

    private static boolean free(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).getCollisionShape(level, at).isEmpty()
                && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
    }

    /** The world's facts about a landing, handed to {@link TravelPlan#judge}. */
    public static TravelPlan.Landing judge(ServerLevel level, BlockPos at) {
        if (at.getY() <= level.getMinY() || at.getY() + 1 > level.getMaxY()) {
            return TravelPlan.Landing.UNSAFE;
        }
        BlockState feet = level.getBlockState(at);
        BlockState head = level.getBlockState(at.above());
        boolean feetFree = feet.getCollisionShape(level, at).isEmpty();
        boolean headFree = head.getCollisionShape(level, at.above()).isEmpty();
        boolean feetLava = level.getFluidState(at).is(net.minecraft.tags.FluidTags.LAVA) || feet.is(Blocks.FIRE)
                || feet.is(Blocks.SOUL_FIRE);
        boolean headWater = !level.getFluidState(at.above()).isEmpty();
        int drop = 0;
        BlockPos.MutableBlockPos below = at.below().mutable();
        boolean anyFloor = false;
        BlockState floor = null;
        while (below.getY() >= level.getMinY()) {
            BlockState s = level.getBlockState(below);
            if (!s.isAir()) {
                anyFloor = true;
                floor = s;
                break;
            }
            drop++;
            below.move(0, -1, 0);
        }
        boolean hazard = floor != null && (floor.is(Blocks.MAGMA_BLOCK) || floor.is(Blocks.CACTUS)
                || floor.is(Blocks.CAMPFIRE) || floor.is(Blocks.SOUL_CAMPFIRE) || floor.is(Blocks.LAVA)
                || floor.is(Blocks.FIRE) || floor.is(Blocks.SOUL_FIRE) || floor.is(Blocks.POWDER_SNOW)
                || floor.is(Blocks.SWEET_BERRY_BUSH) || floor.is(Blocks.WITHER_ROSE));
        if (floor != null && floor.is(Blocks.LAVA)) {
            hazard = true;
            drop = Math.min(drop, 0);   // lava under any drop is a landing in lava
        }
        return TravelPlan.judge(new TravelPlan.Spot(feetFree, headFree, feetLava, headWater, hazard, anyFloor), drop);
    }

    // ---- drawing ------------------------------------------------------------------------------------------

    /** The stained glass a palette's ring is made of (its halo's colour), for a client that draws no glow. */
    static BlockState glassFor(PillarPalette p) {
        return switch (p.name()) {
            case "violet" -> Blocks.STAINED_GLASS.purple().defaultBlockState();
            case "lime" -> Blocks.STAINED_GLASS.lime().defaultBlockState();
            case "gold" -> Blocks.STAINED_GLASS.yellow().defaultBlockState();
            case "pink" -> Blocks.STAINED_GLASS.pink().defaultBlockState();
            case "orange" -> Blocks.STAINED_GLASS.orange().defaultBlockState();
            case "blue" -> Blocks.STAINED_GLASS.blue().defaultBlockState();
            case "crimson" -> Blocks.STAINED_GLASS.red().defaultBlockState();
            default -> Blocks.STAINED_GLASS.lightBlue().defaultBlockState();
        };
    }

    /** One glowing segment of a ring, centred on (x, y, z). */
    private static Entity segment(ServerLevel level, BlockState glass, PillarPalette p, double x, double y, double z,
                                  String tag) {
        Entity d = Fx.block(level, glass, x, y, z, Fx.FAR, tag);
        if (d == null) {
            return null;
        }
        CompoundTag nbt = com.moddingfromamod.compat.EntityNbt.save(d);
        nbt.putInt("glow_color_override", p.halo() & 0xFFFFFF);
        com.moddingfromamod.compat.EntityNbt.load(d, nbt);
        d.setGlowingTag(true);
        Fx.cube(d, 0.4f, 0.12f, 0.4f, new Quaternionf(), 0);
        return d;
    }

    /** The {@code teleport_duration} every segment carries, or -1 when they differ or there are none. */
    private static int glideOf(List<Entity> ring) {
        int glide = -1;
        for (Entity d : ring) {
            if (d == null || d.isRemoved()) {
                continue;
            }
            int g = ((com.moddingfromamod.mixin.DisplayPoseInvoker) d).moddingfromamod$getPosRotInterpolationDuration();
            if (glide >= 0 && g != glide) {
                return -1;
            }
            glide = g;
        }
        return glide;
    }

    /** Glide a ring's segments to a hoop of radius {@code r} round (x, y, z) over {@code glide} ticks. */
    private static void moveRing(List<Entity> ring, double x, double y, double z, double r, int glide) {
        double[][] hoop = TravelPlan.hoop(ring.size(), r);
        for (int i = 0; i < ring.size(); i++) {
            Entity d = ring.get(i);
            if (d == null || d.isRemoved()) {
                continue;
            }
            ((com.moddingfromamod.mixin.DisplayPoseInvoker) d).moddingfromamod$setPosRotInterpolationDuration(
                    Math.max(1, glide));
            d.snapTo(x + hoop[i][0], y, z + hoop[i][1], 0f, 0f);
        }
    }

    private static void liftAndShrink(List<Entity> ring, double x, double y, double z, double r) {
        moveRing(ring, x, y, z, r, 7);
        for (Entity d : ring) {
            if (d != null && !d.isRemoved()) {
                Fx.cube(d, 0f, 0f, 0f, new Quaternionf(), TravelPlan.AFTER);
            }
        }
    }

    private static void flash(ServerLevel level, double x, double y, double z, PillarPalette p, double scale) {
        particles(level, net.minecraft.core.particles.ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), x, y, z, 1, 0, 0, 0, 0);
        particles(level, new DustParticleOptions(p.halo() & 0xFFFFFF, 2.0f), x, y + 1, z, (int) (40 * scale),
                0.4, 1.5, 0.4, 0);
        particles(level, ParticleTypes.END_ROD, x, y + 1, z, (int) (24 * scale), 0.3, 1.5, 0.3, 0.05);
    }

    /** Particles within the shared per-tick budget, sent to anyone in range (and far: {@code overrideLimiter}). */
    static void particles(ServerLevel level, ParticleOptions type, double x, double y, double z, int count,
                          double sx, double sy, double sz, double speed) {
        int n = FxBudget.SHARED.particles(level.getServer().getTickCount(), count);
        if (n > 0) {
            level.sendParticles(type, true, false, x, y, z, n, sx, sy, sz, speed);
        }
    }

    private static void sound(ServerLevel level, double x, double y, double z, SoundEvent s, float vol, float pitch) {
        level.playSound(null, x, y, z, s, SoundSource.PLAYERS, vol, pitch);
    }
}
