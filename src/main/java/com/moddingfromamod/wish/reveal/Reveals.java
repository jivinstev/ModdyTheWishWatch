package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.marshal.MadeKind;
import com.moddingfromamod.marshal.Marshal;
import com.moddingfromamod.marshal.WishRun;
import com.moddingfromamod.wish.WishCapture;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.joml.Quaternionf;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>The grand reveal: one moment per kind of wish</b>.
 *
 * <p>Before this the thing simply appeared: a building assembled in view as it was written, a
 * creature popped in, an item arrived. Now each kind has its own two-to-three second moment, drawn in
 * display entities, that starts where the orb was:
 * <ul>
 *   <li><b>building</b>: a whirlwind of glowing blocks opens out around the footprint while it is
 *   built, so he watches a mystery rather than half a wall, and at the end the blocks fly off
 *   ({@link #domeFor}, {@link #shatter}, which replaced the first cut's glass dome);</li>
 *   <li><b>creature</b>: a summoning circle on the ground and a pillar of light that collapses into
 *   it;</li>
 *   <li><b>item</b>: the real item spirals down from the orb into his hand, then pops;</li>
 *   <li><b>event</b>: the orb shoots up into the sky and bursts as the event begins, so it feels
 *   summoned;</li>
 *   <li><b>picture</b>: a frame draws itself around the spot, then flashes;</li>
 *   <li>anything else: the orb bursts into a ring that flies outward.</li>
 * </ul>
 * Every one plays the same signature sound, so he hears it even facing away, and none of them is in
 * the agent's photograph: a camera client is never sent them ({@link FxVeil}), and when his own eyes
 * take the picture they are taken down near him. At a wish's end the reveal plays BEFORE "it's
 * here!" ({@link #finale}).
 *
 * <p><b>Threads.</b> The tools that make things run off the server thread, so they only {@link #queue}
 * a reveal; this class starts it on the next server tick.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class Reveals {

    static final Logger LOGGER = LoggerFactory.getLogger(ModdingFromAModMod.MODID);

    /** Which reveal a kind of made thing gets. */
    public enum Look { BUILD, CREATURE, ITEM, EVENT, PICTURE, BURST, TRUST }

    /** A reveal waiting for the server thread. */
    private record Pending(UUID wishId, UUID playerId, Look look, String madeId, long queuedMs) {
        Pending(UUID wishId, UUID playerId, Look look, String madeId) {
            this(wishId, playerId, look, madeId, System.currentTimeMillis());
        }

        /** Waited longer than any photograph can hold him: play it anyway. */
        boolean overdue() {
            return System.currentTimeMillis() - queuedMs > WishCapture.MAX_SESSION_MS + 2_000;
        }
    }

    private static final ConcurrentLinkedQueue<Pending> QUEUE = new ConcurrentLinkedQueue<>();
    private static final List<Anim> RUNNING = new ArrayList<>();
    /** Build-ups started since the last tick ({@link #buildUpAlone}): joined to {@link #RUNNING} at the next. */
    private static final List<Anim> STARTING = new ArrayList<>();
    private static final java.util.Set<String> SEEN = ConcurrentHashMap.newKeySet();
    private static final Map<Object, Dome> DOMES = new ConcurrentHashMap<>();
    /**
     * The wishes whose building has had its whirlwind. Once per wish, like {@link #SEEN}: an agent
     * that builds and then touches its building up ({@code build_structure} again with
     * {@code start_from}, to add doors or light a dark room) used to get a SECOND whirlwind over the
     * finished castle, which read as the wish arriving twice (how-to-wish film, 2026-10-15: two of
     * three real castle grants did it).
     */
    private static final java.util.Set<UUID> DOMED = ConcurrentHashMap.newKeySet();

    /**
     * The evolved build handoffs standing over a build job, by its key: the blueprint grid fades when
     * {@link #shatter} says the build is up, and goes at once on {@link #dropDome}.
     */
    private static final Map<Object, Handoffs.Blueprint> BLUEPRINTS = new ConcurrentHashMap<>();

    /** What a give under a wish's pillar handed over, for its item handoff to pop out whole. */
    private static final Map<UUID, ItemStack> GIVEN = new ConcurrentHashMap<>();
    private static final String GIVEN_KEY = "@given";

    /** Real mobs that arrived (hidden) for a wish whose creature handoff has not started yet. */
    private static final Map<UUID, List<Entity>> ARRIVED = new ConcurrentHashMap<>();

    /**
     * Creatures an existing-creature wish befriended, waiting for that wish's handoff ({@link Look#TRUST}): the
     * creature comes to him with hearts ({@link TrustCue}), in place of the summoning circle.
     */
    private record TrustAsk(UUID wisher, net.minecraft.world.entity.Mob mob) {
    }

    private static final Map<UUID, List<TrustAsk>> TRUST = new ConcurrentHashMap<>();

    /** How many boss entrances have started (tests). */
    private static final java.util.concurrent.atomic.AtomicInteger ENTRANCES = new java.util.concurrent.atomic.AtomicInteger();

    /** How many reveals have started, by look (for tests and the smoke's log). */
    private static final Map<Look, Integer> PLAYED = new ConcurrentHashMap<>();

    private Reveals() {
    }

    /** The look for a {@link MadeKind}; BUILD is not here because the builder drives the dome. */
    public static Look lookFor(String madeKind) {
        if (madeKind == null) {
            return null;
        }
        return switch (madeKind) {
            case MadeKind.CREATURE -> Look.CREATURE;
            case MadeKind.ITEM -> Look.ITEM;
            case MadeKind.EVENT -> Look.EVENT;
            case MadeKind.PAINTING -> Look.PICTURE;
            case MadeKind.BUILD -> null;
            case MadeKind.MOB, MadeKind.DATAPACK -> null;   // an edit to a mob, or a rule: no "arrival"
            default -> Look.BURST;
        };
    }

    /** Called from the tool seam (any thread): this wish just made {@code madeId} of this kind. */
    public static void queue(WishRun run, String madeKind, String madeId) {
        Look look = lookFor(madeKind);
        if (run == null || look == null) {
            return;
        }
        // A creature is DESIGNED before it stands anywhere: sculpt_creature makes the design and a
        // later run_command spawns it. The Muse smoke played its summoning circle 38 s before the
        // dragon existed, around nothing. So a creature waits for the wish's announcement
        // (onFinished), when it is really there.
        if (look == Look.CREATURE) {
            return;
        }
        enqueue(run, look, madeId);
    }

    /**
     * <b>The early reveal</b>: the wish's first creature now really STANDS in the
     * world, so its summoning circle plays now, taking the pillar with it, rather than at
     * {@code finish_building}. The wait above (a creature designed before it stands) is exactly why
     * this is called from {@code WishEarlyReveal}, which fires only once a rig has manifested.
     * Once per wish, like every look; the finish then finds it played and announces at once.
     */
    public static void earlyCreature(WishRun run, String madeId) {
        if (run != null) {
            enqueue(run, Look.CREATURE, madeId);
        }
    }

    /**
     * This wish's moment was played somewhere else ({@link TravelRing}: its pillar folded into the Go somewhere ring
     * and he is gone): its end plays no burst where he no longer is. A making tool's own look still plays.
     */
    public static void playedElsewhere(UUID wishId) {
        if (wishId != null) {
            SEEN.add(wishId + "/any");
        }
    }

    private static void enqueue(WishRun run, Look look, String madeId) {
        // Once per wish per look: an edit after the first make ("make him taller") is not a
        // second arrival.
        if (!SEEN.add(run.wishId() + "/" + look)) {
            return;
        }
        SEEN.add(run.wishId() + "/any");
        QUEUE.add(new Pending(run.wishId(), run.playerId(), look, madeId));
    }

    /**
     * The wish just announced its thing ({@code finish_building}). If nothing has had its moment
     * yet, this is it — the look chosen from what the wish touched. The Opus demo found why this is
     * needed: a library dragon summoned by {@code run_command} and shaped by {@code modify_mob}
     * never passed through a making tool, so the orb just vanished with no arrival at all.
     */
    public static void onFinished(WishRun run) {
        if (run == null) {
            return;
        }
        List<TrustAsk> asked = TRUST.remove(run.wishId());
        if (asked != null && !asked.isEmpty()) {
            if (SEEN.add(run.wishId() + "/any")) {
                // an existing creature befriended: its coming to him is this wish's handoff, not a summoning circle
                SEEN.add(run.wishId() + "/" + Look.TRUST);
                TRUST.put(run.wishId(), asked);
                QUEUE.add(new Pending(run.wishId(), run.playerId(), Look.TRUST, null));
                return;
            }
            for (TrustAsk a : asked) {          // the wish had its moment already: they come to him now
                startTrustAlone(a);
            }
        }
        if (SEEN.contains(run.wishId() + "/any")) {
            return;
        }
        Look look = null;
        String id = null;
        boolean built = false;
        for (WishRun.Made m : run.made()) {
            if (MadeKind.BUILD.equals(m.kind())) {
                built = true;       // the builder's dome is that wish's moment
            }
            Look l = MadeKind.MOB.equals(m.kind()) ? Look.CREATURE : lookFor(m.kind());
            if (l != null) {
                look = l;
                id = m.id();
            }
        }
        if (built && look == null) {
            return;
        }
        enqueue(run, look == null ? Look.BURST : look, id);
    }

    /**
     * A wish served with no agent (a starter template, a cached wish, a library entry) finished.
     * The Opus demo found these never had a moment: the sword arrived in his hand with nothing
     * happening, because only the making tools queue a reveal. The look is read off the commands
     * the plan ran; a {@code wishbuild} is skipped because the builder's dome is already its moment.
     */
    public static void served(UUID wishId, UUID playerId, java.util.List<String> commands) {
        Look look = lookForCommands(commands);
        if (wishId == null || look == null || !SEEN.add(wishId + "/any")) {
            return;
        }
        SEEN.add(wishId + "/" + look);
        QUEUE.add(new Pending(wishId, playerId, look, look == Look.ITEM ? HAND : null));
    }

    /** Pure: which reveal a served plan gets, or null when the plan already has one (a build). */
    public static Look lookForCommands(java.util.List<String> commands) {
        Look look = null;
        for (String raw : commands == null ? java.util.List.<String>of() : commands) {
            String c = raw.strip();
            if (c.startsWith("/")) {
                c = c.substring(1);
            }
            String first = c.split("\\s+", 2)[0];
            Look l = switch (first) {
                case "wishbuild" -> null;
                case "wishmob", "summon" -> Look.CREATURE;
                case "wishpaint" -> Look.PICTURE;
                case "moddyevent" -> Look.EVENT;
                case "give" -> Look.ITEM;
                case "wishdatapack" -> c.endsWith(" give") ? Look.ITEM : Look.BURST;
                default -> Look.BURST;
            };
            if ("wishbuild".equals(first)) {
                return null;
            }
            // The most specific thing the plan made wins; a burst never overrides a real look.
            if (look == null || look == Look.BURST) {
                look = l;
            }
        }
        return look;
    }

    /** A served item is already in his hand when the plan finishes; fly THAT, not a stand-in. */
    private static final String HAND = "@hand";

    /** How many reveals are waiting for the server tick to start them. For tests. */
    public static int queued() {
        return QUEUE.size();
    }

    public static int played(Look look) {
        return PLAYED.getOrDefault(look, 0);
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        tick(event.getServer());
    }

    /** One tick: start what is queued, step what is running. Public for tests and films. */
    public static void tick(MinecraftServer server) {
        // a camera client is never sent any of this (FxVeil), so only a child lending his
        // OWN eyes to a photograph takes it down — and only near him.
        List<ServerPlayer> eyes = WishCapture.ownEyesShooting(server);
        List<Pending> later = new ArrayList<>();
        Pending p;
        while ((p = QUEUE.poll()) != null) {
            // Not started into a photograph through his eyes: it would be cut at once and he would
            // miss it. It waits (at most a capture session, MAX_SESSION_MS) and plays when he is back.
            if (!eyes.isEmpty() && hiddenFor(server, p, eyes) && !p.overdue()) {
                later.add(p);
            } else {
                start(server, p);
                deliverHeld(p.wishId());       // an item handoff took its stack; any other start gives it now
            }
        }
        QUEUE.addAll(later);
        RUNNING.addAll(STARTING);
        STARTING.clear();
        for (Iterator<Anim> it = RUNNING.iterator(); it.hasNext(); ) {
            Anim a = it.next();
            boolean done;
            if (!eyes.isEmpty() && a.hiddenFrom(eyes)) {
                a.end();            // never in a photograph: a reveal cut short is fine
                done = true;
            } else {
                done = a.step(a.age++);
                if (done) {
                    a.end();
                }
            }
            if (done) {
                it.remove();
                finished(a.wishId);
            }
        }
        for (var e : DOMES.entrySet()) {
            Dome d = e.getValue();
            d.step(!eyes.isEmpty() && FxVeil.hiddenAt(eyes, d.level, d.cx, d.cz));
            if (d.shatterPending && d.age >= MIN_DOME_TICKS) {
                DOMES.remove(e.getKey());
                burst(d);
            }
        }
        long now = System.currentTimeMillis();
        for (var e : AFTER.entrySet()) {
            if (now - e.getValue().since >= FINALE_DEADLINE_MS) {
                LOGGER.warn("[reveal] wish {}: its reveal never finished; announcing anyway",
                        e.getKey().toString().substring(0, 8));
                finished(e.getKey(), true);
            }
        }
    }

    /** Is a queued reveal's spot near a child whose own eyes are taking a photograph? */
    private static boolean hiddenFor(MinecraftServer server, Pending p, List<ServerPlayer> eyes) {
        for (WishRun r : Marshal.global().all()) {
            if (r.wishId().equals(p.wishId()) && r.anchor() != null) {
                ServerLevel level = WishOrbs.levelOf(server, r.anchor().dimension());
                return level != null && FxVeil.hiddenAt(eyes, level, r.anchor().x() + 0.5, r.anchor().z() + 0.5);
            }
        }
        return true;      // no spot to judge by: he is the one being photographed, so wait
    }

    // ---- the finale: reveal first, THEN "it's here!" -------------------------------------

    /** What waits for a wish's reveal to finish, and since when. */
    private static final class After {
        final List<Runnable> then = new ArrayList<>();
        final long since = System.currentTimeMillis();
        final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
    }

    private static final Map<UUID, After> AFTER = new ConcurrentHashMap<>();
    private static final Map<UUID, java.util.concurrent.CountDownLatch> ANNOUNCED = new ConcurrentHashMap<>();

    /** A reveal that has not finished in this long is not waited for any more. */
    public static final long FINALE_DEADLINE_MS = 15_000;

    /**
     * <b>The end of a wish, in the order the child must see it</b>: the
     * photograph has been taken; now the reveal plays; and only when it has, {@code then} runs —
     * "✨ … IS HERE!", and for a creature the rig release, as part of the reveal moment. Before this
     * the announcement came FIRST, the pillar then vanished for the camera, came back, and burst:
     * it looked finished, then suddenly it wasn't.
     *
     * <p>Server thread. {@code then} runs now when this wish has no reveal still to play (its
     * moment already happened — a picture's frame when it was painted, a building's whirlwind when
     * it finished — or there is nothing to reveal).
     */
    public static void finale(WishRun run, Runnable then) {
        if (run == null) {
            if (then != null) {
                then.run();
            }
            return;
        }
        ANNOUNCED.computeIfAbsent(run.wishId(), k -> new java.util.concurrent.CountDownLatch(1));
        onFinished(run);
        if (pendingFor(run.wishId())) {
            AFTER.computeIfAbsent(run.wishId(), k -> new After()).then.add(then);
            LOGGER.info("[reveal] wish {}: announcement waits for the reveal", run.shortId());
            return;
        }
        runSafely(then);
        ANNOUNCED.get(run.wishId()).countDown();
    }

    /**
     * Wait (off the server thread) until this wish's finale has been announced, so
     * {@code finish_wish}'s own words never come before "it's here!". Returns at once for a wish
     * that has no finale; never waits longer than {@code maxMs}.
     */
    public static void awaitAnnounced(UUID wishId, long maxMs) {
        var latch = wishId == null ? null : ANNOUNCED.get(wishId);
        if (latch == null) {
            return;
        }
        try {
            latch.await(maxMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Where a creature handoff can still take over a rig that stands up beside it (a served wish's creature stands up
     * as its handoff starts): {@link RigAssembly} takes such a rig out of sight before anything of it is sent, as it does
     * under a standing pillar. Server thread.
     */
    static List<WishOrbs.Standing> claiming() {
        List<WishOrbs.Standing> out = new ArrayList<>();
        for (List<Anim> l : List.of(RUNNING, STARTING)) {
            for (Anim a : l) {
                if (a instanceof Handoffs.Assemble h && h.claiming()) {
                    out.add(new WishOrbs.Standing(h.level, h.fx, h.fy, h.fz));
                }
            }
        }
        return out;
    }

    /** Is a reveal for this wish queued, playing, or a whirlwind still up? */
    private static boolean pendingFor(UUID wishId) {
        for (Pending p : QUEUE) {
            if (wishId.equals(p.wishId())) {
                return true;
            }
        }
        for (Anim a : RUNNING) {
            if (wishId.equals(a.wishId)) {
                return true;
            }
        }
        for (Dome d : DOMES.values()) {
            if (wishId.equals(d.wishId)) {
                return true;
            }
        }
        return false;
    }

    /** This wish's reveal is over (played, cut, or never able to start): run what waited for it. */
    private static void finished(UUID wishId) {
        finished(wishId, false);
    }

    private static void finished(UUID wishId, boolean force) {
        if (wishId == null || (!force && pendingFor(wishId))) {
            return;
        }
        After a = AFTER.remove(wishId);
        if (a != null) {
            for (Runnable r : a.then) {
                runSafely(r);
            }
        }
        var latch = ANNOUNCED.get(wishId);
        if (latch != null) {
            latch.countDown();
        }
    }

    private static void runSafely(Runnable r) {
        if (r == null) {
            return;
        }
        try {
            r.run();
        } catch (RuntimeException e) {
            LOGGER.warn("[reveal] a finale step threw", e);
        }
    }

    private static void start(MinecraftServer server, Pending p) {
        WishRun run = null;
        for (WishRun r : Marshal.global().all()) {
            if (r.wishId().equals(p.wishId())) {
                run = r;
            }
        }
        ServerPlayer player = p.playerId() == null ? null : server.getPlayerList().getPlayer(p.playerId());
        double[] from = WishOrbs.release(p.wishId());
        WishOrbs.Released look = WishOrbs.takeReleased(p.wishId());
        ServerLevel level;
        double x, y, z;
        var spot = run == null ? null : run.anchor();
        if (spot != null) {
            level = WishOrbs.levelOf(server, spot.dimension());
            x = spot.x() + 0.5;
            y = spot.y();
            z = spot.z() + 0.5;
        } else if (player != null) {
            level = player.level();
            x = player.getX();
            y = player.getY();
            z = player.getZ();
        } else if (look != null && look.level() != null) {
            // no run and nobody online (a served or staged wish whose wisher stepped away): where its pillar stood
            level = look.level();
            x = look.x();
            y = look.foot();
            z = look.z();
        } else {
            showArrived(p.wishId());
            finished(p.wishId());
            return;
        }
        if (level == null) {
            showArrived(p.wishId());
            finished(p.wishId());
            return;
        }
        if (from == null) {
            from = new double[]{x, y + OrbShape.ORB_HEIGHT, z};
        }
        ItemStack given = GIVEN_KEY.equals(p.madeId()) || p.look() == Look.ITEM ? GIVEN.remove(p.wishId()) : null;
        ItemStack stack = p.look() != Look.ITEM ? ItemStack.EMPTY
                : given != null ? given
                : HAND.equals(p.madeId()) && player != null && !player.getMainHandItem().isEmpty()
                        ? player.getMainHandItem().copyWithCount(1)
                        : itemFor(level, p.madeId());
        RevealFrame frame = p.look() == Look.PICTURE
                ? frameFor(level, p.madeId(), new double[]{x, y, z}, from, player) : null;
        play(level, p.look(), p.wishId(), from, new double[]{x, y, z}, player, stack, frame, look, p.playerId());
    }

    /**
     * Where a picture's frame goes: around the picture itself, read off its placement
     * record. The record is found by the id the making tool named, else (a served {@code /wishpaint}
     * names none) as the newest picture hung near the spot. With no record at all it falls back to
     * the pillar, turned to face the child the way {@code hangBoard} turns a board.
     */
    public static RevealFrame frameFor(ServerLevel level, String madeId, double[] spot, double[] orb, ServerPlayer player) {
        String dim = level.dimension().identifier().toString();
        com.moddingfromamod.paint.PaintRecord r = com.moddingfromamod.paint.PaintRegistry.get(madeId);
        if (r == null || !dim.equals(r.dimension())) {
            r = com.moddingfromamod.paint.PaintRegistry.newestNear(dim, spot[0], spot[2], PICTURE_REACH);
        }
        RevealFrame f = r == null ? null : sittingOnTheGround(level, r, boardOf(level, r));
        if (f != null) {
            LOGGER.info("[reveal] picture frame from record {}: facing {} {}x{} at {},{},{}", r.id(),
                    f.facing(), Math.round(2 * f.halfW() - 1), Math.round(2 * f.halfH() - 1), r.x(), r.y(), r.z());
            return f;
        }
        double dx = player == null ? 0 : player.getX() - orb[0];
        double dz = player == null ? 1 : player.getZ() - orb[2];
        return RevealFrame.facingViewer(orb[0], orb[1], orb[2], dx, dz);
    }

    /** How far from the spot a served picture's record may be (hangBoard steps up to 8 widths aside). */
    static final double PICTURE_REACH = 48;

    /**
     * <b>Where a hung picture's board is</b>: its centre, which way it faces and its wide × tall,
     * read the one way for everybody — the reveal's bead frame AND the camera that photographs it
     * (the finish photograph was taken from the child's eye, at his feet's height, and a
     * 16-tall picture came back headless). Null when the record does not describe a board the world
     * still holds. Never trimmed to a floor: that is {@link #sittingOnTheGround}, for beads only.
     */
    public static RevealFrame boardOf(ServerLevel level, com.moddingfromamod.paint.PaintRecord r) {
        if (level == null || r == null) {
            return null;
        }
        if (r.hasVanillaCopy()) {
            return RevealFrame.forPicture(r.facing(), r.x(), r.y(), r.z(),
                    com.moddingfromamod.paint.VanillaArt.tiles(r.wide()),
                    com.moddingfromamod.paint.VanillaArt.tiles(r.tall()));
        }
        // Our own panel block: the facing and the span live on the block, not in the record.
        BlockPos at = new BlockPos(r.x(), r.y(), r.z());
        var st = level.getBlockState(at);
        if (!st.hasProperty(com.moddingfromamod.paint.PaintPanelBlock.FACING)) {
            return null;
        }
        int wide = 1, tall = 1;
        if (level.getBlockEntity(at) instanceof com.moddingfromamod.paint.PaintPanelBlockEntity be) {
            wide = Math.max(1, be.widthBlocks());
            tall = Math.max(1, be.heightBlocks());
        }
        RevealFrame f = RevealFrame.forPicture(st.getValue(com.moddingfromamod.paint.PaintPanelBlock.FACING).getName(),
                r.x(), r.y(), r.z(), wide, tall);
        return f == null ? null : f.outBy(0.5);
    }

    /** A board standing on the ground: keep the bottom row of beads out of the grass. */
    private static RevealFrame sittingOnTheGround(ServerLevel level, com.moddingfromamod.paint.PaintRecord r,
                                                  RevealFrame f) {
        if (f == null || !r.hasVanillaCopy()) {
            return f;
        }
        BlockPos under = new BlockPos(r.x(), r.y() - 1, r.z());
        return !level.getBlockState(under).isAir() ? f.sitOn(r.y()) : f;
    }

    /**
     * Start a reveal now (server thread). {@code orb} is where it starts, {@code ground} is the spot on
     * the ground, {@code player} (may be null) is who the item flies to.
     */
    public static void play(ServerLevel level, Look look, UUID wishId, double[] orb, double[] ground,
                            ServerPlayer player, ItemStack stack) {
        play(level, look, wishId, orb, ground, player, stack, look == Look.PICTURE
                ? RevealFrame.facingViewer(orb[0], orb[1], orb[2],
                        player == null ? 0 : player.getX() - orb[0], player == null ? 1 : player.getZ() - orb[2])
                : null);
    }

    /** As above; {@code frame} is where a picture's frame is traced (null for every other look). */
    public static void play(ServerLevel level, Look look, UUID wishId, double[] orb, double[] ground,
                            ServerPlayer player, ItemStack stack, RevealFrame frame) {
        play(level, look, wishId, orb, ground, player, stack, frame, WishOrbs.takeReleased(wishId),
                player == null ? null : player.getUUID());
    }

    /**
     * The one start of a reveal. {@code released} is how the pillar it starts from looked (null: none was up); its
     * style decides the look: the evolved commit and handoff, or the classic reveal when the pillar was classic
     * (the kill switch, {@code reveal.pillar=classic}).
     */
    private static void play(ServerLevel level, Look look, UUID wishId, double[] orb, double[] ground,
                             ServerPlayer player, ItemStack stack, RevealFrame frame, WishOrbs.Released released,
                             UUID ownerOrNull) {
        String tag = Fx.wishTag(wishId);
        UUID owner = ownerOrNull != null ? ownerOrNull : released != null ? released.owner() : null;
        boolean evolved = released != null ? released.evolved() : PillarLook.evolved();
        if (evolved) {
            PillarPalette pal = released != null ? released.palette()
                    : owner != null ? WishOrbs.paletteOf(owner) : PillarPalette.CYAN;
            double[] foot = released != null ? new double[]{released.x(), released.foot(), released.z()}
                    : new double[]{orb[0], orb[1] - OrbShape.ORB_HEIGHT, orb[2]};
            RevealFrame pictureFrame = frame != null ? frame : RevealFrame.facingViewer(orb[0], orb[1], orb[2], 0, 1);
            Anim h = switch (look) {
                case CREATURE -> {
                    List<Entity> came = wishId == null ? null : ARRIVED.remove(wishId);
                    if (came != null && came.stream().anyMatch(Handoffs.Entrance::big)) {
                        ENTRANCES.incrementAndGet();
                        yield new Handoffs.Entrance(level, tag, pal, foot, came);      // a big creature: its entrance
                    }
                    yield new Handoffs.Assemble(level, tag, pal, foot, came);
                }
                case TRUST -> new Handoffs.Trust(level, tag, pal, foot, trustCue(level, wishId, owner, pal));
                case ITEM -> new Handoffs.ItemPop(level, tag, pal, foot, player, stack, takeHeld(wishId));
                case EVENT -> new Handoffs.Bolt(level, tag, pal, foot);
                case PICTURE -> new Handoffs.Then(level, tag, pal, foot, () -> new Frame(level, tag, pictureFrame));
                case BUILD, BURST -> new Handoffs.Then(level, tag, pal, foot, () -> new Burst(level, tag, orb));
            };
            h.wishId = wishId;
            h.owner = owner;
            RUNNING.add(h);
            PLAYED.merge(look, 1, Integer::sum);
            signature(level, orb[0], orb[1], orb[2]);
            LOGGER.info("[reveal] {} handoff for wish {}", look.name().toLowerCase(),
                    wishId == null ? "-" : wishId.toString().substring(0, 8));
            return;
        }
        Anim a = switch (look) {
            case CREATURE, TRUST -> new Summon(level, tag, ground);
            case ITEM -> new Spiral(level, tag, orb, player, stack);
            case EVENT -> new Launch(level, tag, orb);
            case PICTURE -> new Frame(level, tag, frame != null ? frame
                    : RevealFrame.facingViewer(orb[0], orb[1], orb[2], 0, 1));
            case BUILD, BURST -> new Burst(level, tag, orb);
        };
        a.wishId = wishId;
        a.owner = owner;
        RUNNING.add(a);
        PLAYED.merge(look, 1, Integer::sum);
        signature(level, orb[0], orb[1], orb[2]);
        LOGGER.info("[reveal] {} for wish {}", look.name().toLowerCase(), wishId == null ? "-" : wishId.toString().substring(0, 8));
    }

    /** The reveal's sound, layered from vanilla: a resonant chime, a rising sparkle, a pop. */
    static void signature(ServerLevel level, double x, double y, double z) {
        level.playSound(null, x, y, z, SoundEvents.AMETHYST_BLOCK_RESONATE, SoundSource.PLAYERS, 2.0f, 1.0f);
        level.playSound(null, x, y, z, SoundEvents.FIREWORK_ROCKET_TWINKLE, SoundSource.PLAYERS, 1.5f, 1.2f);
        level.playSound(null, x, y, z, SoundEvents.PLAYER_LEVELUP, SoundSource.PLAYERS, 0.8f, 1.5f);
    }

    private static ItemStack itemFor(ServerLevel level, String key) {
        if (key != null) {
            for (var e : com.moddingfromamod.item.WishItemCatalogue.all()) {
                if (key.equals(e.key())) {
                    ItemStack s = com.moddingfromamod.item.WishItemCatalogue.stack(e, level.registryAccess());
                    if (s != null && !s.isEmpty()) {
                        return s;
                    }
                }
            }
        }
        return new ItemStack(Items.NETHER_STAR);
    }

    // ---- the evolved pillar's extra moments ---------------------------------------------------------------

    /**
     * A real mob summoned for this wish just joined the world (server thread, from {@link SummonWatch}). True when a
     * creature handoff will show it (so it is hidden until then): one running for this wish takes it, else this wish's
     * creature handoff is queued now, once. False when this wish has already had its moment: it simply appears.
     */
    static boolean arrived(UUID wishId, UUID owner, Entity mob) {
        return arrived(wishId, owner, mob, false);
    }

    /**
     * As {@link #arrived(UUID, UUID, Entity)}; {@code ownEntrance}: the creature plays an entrance of its own, so it is
     * never hidden (the caller does not hide it), and its arrival is held until its handoff's ends.
     */
    static boolean arrived(UUID wishId, UUID owner, Entity mob, boolean ownEntrance) {
        if (wishId == null || mob == null) {
            return false;
        }
        for (Anim a : RUNNING) {
            if (wishId.equals(a.wishId) && a instanceof Handoffs.Assemble as) {
                return as.attach(mob, ownEntrance);
            }
            if (wishId.equals(a.wishId) && a instanceof Handoffs.Entrance en) {
                return en.attach(mob, ownEntrance);
            }
        }
        if (ownEntrance && (ARRIVED.containsKey(wishId) || !SEEN.contains(wishId + "/any"))) {
            ArrivalCues.holding(mob);
        }
        List<Entity> waiting = ARRIVED.get(wishId);
        if (waiting != null) {
            waiting.add(mob);
            return true;
        }
        if (!SEEN.add(wishId + "/any")) {
            return false;
        }
        SEEN.add(wishId + "/" + Look.CREATURE);
        ARRIVED.put(wishId, new java.util.concurrent.CopyOnWriteArrayList<>(List.of(mob)));
        QUEUE.add(new Pending(wishId, owner, Look.CREATURE, null));
        return true;
    }

    /**
     * A build small enough for the blueprint and the rising wave: the pillar commits, sinks and spreads
     * into a grid over the footprint, which holds while {@code Builder} raises the blocks and fades at
     * {@link #shatter}. False when this wish's building has already had its moment (an edit just appears).
     */
    public static boolean blueprintFor(Object key, ServerLevel level, UUID wishId, double cx, double cy, double cz,
                                       double halfX, double halfZ) {
        if (key == null || level == null) {
            return false;
        }
        if (wishId != null && !DOMED.add(wishId)) {
            return false;
        }
        double[] orb = WishOrbs.release(wishId);
        WishOrbs.Released r = WishOrbs.takeReleased(wishId);
        PillarPalette pal = r != null ? r.palette() : PillarPalette.CYAN;
        double[] foot = r != null ? new double[]{r.x(), r.foot(), r.z()} : new double[]{cx, cy, cz};
        Handoffs.Blueprint b = new Handoffs.Blueprint(level, Fx.wishTag(wishId), pal, foot, cx, cy, cz, halfX, halfZ);
        b.wishId = wishId;
        b.owner = r == null ? null : r.owner();
        RUNNING.add(b);
        BLUEPRINTS.put(key, b);
        PLAYED.merge(Look.BUILD, 1, Integer::sum);
        signature(level, foot[0], foot[1] + OrbShape.ORB_HEIGHT, foot[2]);
        LOGGER.info("[reveal] build handoff (blueprint) for wish {}", wishId == null ? "-" : wishId.toString().substring(0, 8));
        return true;
    }

    /**
     * A give under this wish's evolved pillar handed {@code stack} over (server thread, from {@link SummonWatch}): when
     * the wish has had no moment yet, its item handoff pops THAT out (a mod item with its own data, a whole stack).
     */
    static boolean given(UUID wishId, UUID owner, ItemStack stack) {
        if (wishId == null || stack == null || stack.isEmpty()) {
            return false;
        }
        if (SEEN.contains(wishId + "/any")) {
            // its item handoff is already queued or under way (a made item queues it before its give runs): until it
            // has given, it shows THIS (swapped in for its stand-in when the give came after the pop: a busy or fast
            // server can tick the reveal past its pop before the give's take-back runs) and gives it when it lands
            if (itemPopWaiting(wishId) && GIVEN.putIfAbsent(wishId, stack.copy()) == null) {
                return true;
            }
            return false;
        }
        SEEN.add(wishId + "/any");
        SEEN.add(wishId + "/" + Look.ITEM);
        GIVEN.put(wishId, stack.copy());
        QUEUE.add(new Pending(wishId, owner, Look.ITEM, GIVEN_KEY));
        return true;
    }

    /** Is an item handoff of this wish queued, or running and not yet given? */
    private static boolean itemPopWaiting(UUID wishId) {
        for (Pending p : QUEUE) {
            if (wishId.equals(p.wishId()) && p.look() == Look.ITEM) {
                return true;
            }
        }
        for (Anim a : RUNNING) {
            if (a instanceof Handoffs.ItemPop pop && wishId.equals(pop.wishId) && !pop.delivered
                    && pop.age < PillarLook.ITEM_TICKS) {
                return true;
            }
        }
        return false;
    }

    /** A give's stack waiting for this wish's item handoff to pop it, taken (null when none). */
    static ItemStack takeGiven(UUID wishId) {
        return wishId == null ? null : GIVEN.remove(wishId);
    }

    /**
     * A stack an item handoff holds for its wisher until it reaches his hands: where it came from (an inventory slot,
     * or his Wish Bag) so it goes back there.
     */
    public record Held(UUID player, ItemStack stack, int slot, boolean bag) {
    }

    /** Stacks held by an item handoff that has not started yet, or is running, by wish. */
    private static final Map<UUID, Held> HELD = new ConcurrentHashMap<>();

    /** Hold {@code h} for {@code wishId}'s item handoff, which gives it (server thread). */
    static void hold(UUID wishId, Held h) {
        if (wishId != null && h != null && !h.stack().isEmpty()) {
            Held was = HELD.put(wishId, h);
            if (was != null) {
                deliver(was);       // never two for one wish: the older one is given now
            }
        }
    }

    /** The held stack for {@code wishId}, taken out of the waiting list (its handoff now owns it). */
    static Held takeHeld(UUID wishId) {
        return wishId == null ? null : HELD.remove(wishId);
    }

    /** What item handoffs hold for {@code player} right now: still his (a claim check counts them). Any thread. */
    public static List<ItemStack> heldFor(UUID player) {
        List<ItemStack> out = new ArrayList<>();
        if (player == null) {
            return out;
        }
        for (Held h : HELD.values()) {
            if (player.equals(h.player())) {
                out.add(h.stack());
            }
        }
        for (Anim a : RUNNING) {
            if (a instanceof Handoffs.ItemPop pop && pop.held != null && !pop.delivered && player.equals(pop.held.player())) {
                out.add(pop.held.stack());
            }
        }
        return out;
    }

    /**
     * Give a held stack to its wisher: back to its slot when that is free or the same thing with room, else into his
     * inventory, else his Wish Bag, else at his feet; to his Wish Bag when he is away (it is his wherever he is).
     * Server thread.
     */
    static void deliver(Held h) {
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (h == null || h.stack().isEmpty() || server == null) {
            return;
        }
        ItemStack s = h.stack().copy();
        ServerPlayer p = server.getPlayerList().getPlayer(h.player());
        if (h.bag() || p == null) {
            com.moddingfromamod.bag.WishBagService.add(server, h.player(), s);
            if (s.isEmpty() || p == null) {
                if (!s.isEmpty()) {
                    LOGGER.warn("[reveal] a held {} for an absent wisher could not go in his bag", s);
                }
                return;
            }
        }
        var inv = p.getInventory();
        int slot = h.slot();
        if (slot >= 0 && slot < inv.getContainerSize()) {
            ItemStack there = inv.getItem(slot);
            if (there.isEmpty()) {
                inv.setItem(slot, s);
                s = ItemStack.EMPTY;
            } else if (ItemStack.isSameItemSameComponents(there, s)) {
                int n = Math.min(s.getCount(), there.getMaxStackSize() - there.getCount());
                there.grow(n);
                s.shrink(n);
            }
        }
        if (!s.isEmpty()) {
            inv.add(s);
        }
        if (!s.isEmpty()) {
            com.moddingfromamod.bag.WishBagService.add(server, h.player(), s);
        }
        if (!s.isEmpty()) {
            p.drop(s, false, net.minecraft.util.Prediction.SERVER_ONLY);
        }
        p.inventoryMenu.broadcastChanges();
    }

    /**
     * An event staged with no pillar up: its build-up plays where it begins by itself ({@link Handoffs.Alone}), in the
     * colour of whoever it is for (crimson for nobody's), and lets it out at the pulse. A second event of the same
     * player staged within {@link Handoffs.Alone#SHARE_MS} joins the first's build-up. Server thread; started on the
     * next {@link #tick}, so an event staged from inside a reveal's own step never changes the list it walks.
     */
    static void buildUpAlone(ServerLevel level, ServerPlayer viewer, com.moddingfromamod.event.StagedEvent e, long nowMs) {
        UUID who = viewer == null ? null : viewer.getUUID();
        for (List<Anim> list : List.of(RUNNING, STARTING)) {
            for (Anim a : list) {
                if (a instanceof Handoffs.Alone b && b.level == level && java.util.Objects.equals(b.owner, who)
                        && b.joinable(nowMs)) {
                    b.join(e);
                    return;
                }
            }
        }
        PillarPalette pal = who != null ? WishOrbs.paletteOf(who) : PillarPalette.WORLD;
        Handoffs.Alone b = new Handoffs.Alone(level, aloneTag(e), pal, e);
        b.owner = who;
        STARTING.add(b);
        var o = e.origin();
        LOGGER.info("[reveal] build-up {}x{}x{} top x{} for event {} at {} {} {} (no pillar up)", Math.round(o.width()),
                Math.round(o.depth()), Math.round(o.height()), String.format("%.1f", o.topScale()), e.id(),
                Math.round(o.x()), Math.round(o.y()), Math.round(o.z()));
    }

    /**
     * <b>A creature comes to you with hearts</b> (#3060): a wish's {@code modify_mob} just turned friendly or follow on
     * for {@code mob} ({@link TrustPlan#plays}), {@code wisher} the child it trusts. Server thread. A creature made in
     * the same wish plays its arrival first ({@link ArrivalCues}); an existing creature's cue is the wish's handoff, in
     * place of the summoning circle; with the classic pillar nothing changes.
     */
    public static void trust(UUID wishId, UUID wisher, net.minecraft.world.entity.Mob mob) {
        TrustCue.ask(wishId, wisher, mob);
    }

    // ---- cues that start between ticks, and the trust cue's bookkeeping ---------------------------------------------

    /**
     * Start {@code a} on the next {@link #tick} (server thread): a cue started from inside another's step, or from a tool
     * call, never changes the list a tick walks.
     */
    static void startSoon(Anim a) {
        if (a != null) {
            STARTING.add(a);
        }
    }

    /**
     * A wish befriended {@code mob}, a creature already in the world ({@link TrustCue#ask}). True when its coming to him
     * waits for the wish's handoff (the wish has had no moment yet); false when it should play now.
     */
    static boolean trustAsked(UUID wishId, UUID wisher, net.minecraft.world.entity.Mob mob) {
        if (wishId == null || SEEN.contains(wishId + "/any")) {
            return false;
        }
        List<TrustAsk> list = TRUST.computeIfAbsent(wishId, k -> new java.util.concurrent.CopyOnWriteArrayList<>());
        for (TrustAsk a : list) {
            if (a.mob() == mob) {
                return true;
            }
        }
        if (list.size() < TrustPlan.MAX_CREATURES) {
            list.add(new TrustAsk(wisher, mob));
        }
        return true;
    }

    /** Creatures befriended by this wish still waiting for its handoff (tests). */
    static int trustWaiting(UUID wishId) {
        List<TrustAsk> l = wishId == null ? null : TRUST.get(wishId);
        return l == null ? 0 : l.size();
    }

    /** The cue a {@link Look#TRUST} handoff plays: every creature the wish befriended, in his colour. */
    private static TrustCue trustCue(ServerLevel level, UUID wishId, UUID owner, PillarPalette pal) {
        List<TrustAsk> asked = wishId == null ? null : TRUST.remove(wishId);
        UUID wisher = asked != null && !asked.isEmpty() ? asked.get(0).wisher() : owner;
        TrustCue cue = new TrustCue(level, Fx.wishTag(wishId), wisher, pal);
        if (asked != null) {
            for (TrustAsk a : asked) {
                if (a.mob().isAlive() && a.mob().level() == level) {
                    cue.add(a.mob());
                }
            }
        }
        LOGGER.info("[reveal] trust handoff for wish {}: {} creature(s) come to him",
                wishId == null ? "-" : wishId.toString().substring(0, 8), cue.creatures());
        return cue;
    }

    private static void startTrustAlone(TrustAsk a) {
        if (a.mob().isAlive() && a.mob().level() instanceof ServerLevel level) {
            if (!joinTrust(level, a.wisher(), a.mob())) {
                TrustCue cue = new TrustCue(level, Fx.TAG + "_trust", a.wisher(), WishOrbs.paletteOf(a.wisher()));
                cue.add(a.mob());
                startSoon(cue);
            }
        }
    }

    /** A cue of {@code wisher}'s started on its own and still bringing creatures takes {@code mob} too. */
    static boolean joinTrust(ServerLevel level, UUID wisher, net.minecraft.world.entity.Mob mob) {
        for (List<Anim> list : List.of(RUNNING, STARTING)) {
            for (Anim a : list) {
                if (a instanceof TrustCue c && c.level == level && java.util.Objects.equals(c.wisher, wisher)
                        && c.add(mob)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** A creature handoff became a big creature's entrance ({@link Handoffs.Assemble#attach}). */
    static void entranceStarted() {
        ENTRANCES.incrementAndGet();
    }

    /** Is a cue of {@code wisher}'s already bringing as many creatures as one run may hold? */
    static boolean trustFull(ServerLevel level, UUID wisher) {
        for (List<Anim> list : List.of(RUNNING, STARTING)) {
            for (Anim a : list) {
                if (a instanceof TrustCue c && c.level == level && java.util.Objects.equals(c.wisher, wisher)
                        && c.creatures() >= TrustPlan.MAX_CREATURES) {
                    return true;
                }
            }
        }
        return false;
    }

    /** How many boss entrances have started (tests). */
    static int entrances() {
        return ENTRANCES.get();
    }

    /** The display tag of the build-up an event staged with no pillar up plays ({@link #buildUpAlone}); for tests. */
    static String aloneTag(com.moddingfromamod.event.StagedEvent e) {
        return Fx.TAG + "_lead_" + Integer.toHexString(e.id().hashCode());
    }

    /** Is an event handoff of {@code owner}'s running and still looking for where its event begins? */
    static boolean boltWaitingFor(UUID owner) {
        for (Anim a : RUNNING) {
            if (a instanceof Handoffs.Bolt b && owner.equals(b.owner) && b.waiting()) {
                return true;
            }
        }
        for (Pending p : QUEUE) {
            if (p.look() == Look.EVENT && owner.equals(p.playerId())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is any event handoff in {@code level} still looking for its event within {@code reach} of (x, z)? Such a handoff
     * takes an event of anyone's staged near its pillar ({@link EventCue#claim}), so that event waits for its bolt
     * rather than building up by itself.
     */
    static boolean boltWaitingNear(ServerLevel level, double x, double z, double reach) {
        for (Anim a : RUNNING) {
            if (a instanceof Handoffs.Bolt b && b.level == level && b.waiting() && Math.hypot(b.fx - x, b.fz - z) <= reach) {
                return true;
            }
        }
        return false;
    }

    /** Give the held stack of a wish whose item handoff will not run (or did not take it). */
    private static void deliverHeld(UUID wishId) {
        deliver(takeHeld(wishId));
    }

    /** Mobs that arrived for a handoff that can never start are shown now: never left hidden. */
    private static void showArrived(UUID wishId) {
        List<Entity> came = wishId == null ? null : ARRIVED.remove(wishId);
        if (came != null) {
            for (Entity e : came) {
                SummonWatch.show(e);
                ArrivalCues.arrived(e);
            }
        }
    }

    /** Is a blueprint up for this build job? (Gate B) */
    static boolean blueprintUp(Object key) {
        return key != null && BLUEPRINTS.containsKey(key);
    }

    /**
     * The Apprentice found nothing for these words: where his pillar would have stood (where the wish
     * would have aimed), a brief snap, then the fizzle, in his colour. Nothing else happens; only with the evolved
     * pillar (the kill switch keeps "no match" as it was, a line in chat). Server thread.
     */
    public static void noMatch(ServerPlayer player) {
        if (player == null || !PillarLook.evolved()) {
            return;
        }
        BlockPos at = com.moddingfromamod.wish.WishAimer.lockAtWishTime(player, null, "nomatch");
        Handoffs.Fizzle f = new Handoffs.Fizzle(player.level(), Fx.wishTag(null) + "_nomatch", WishOrbs.paletteOf(player.getUUID()),
                new double[]{at.getX() + 0.5, at.getY(), at.getZ() + 0.5}, true);
        f.owner = player.getUUID();
        RUNNING.add(f);
        LOGGER.info("[reveal] no match for {}: a snap, then a fizzle at {}", player.getGameProfile().name(), at.toShortString());
    }

    /**
     * A meteor's glowing crater (the prototype's {@code crater_glow}): ten lumps of hot rock
     * round the rim of a crater of {@code radius} at (x, y, z), lit, with flames, for {@link #CRATER_GLOW_TICKS}, then
     * cooling away. Display entities only (the crater's blocks are the event's own). Server thread.
     */
    public static void glowingCrater(ServerLevel level, double x, double y, double z, double radius) {
        if (level == null) {
            return;
        }
        RUNNING.add(new CraterGlow(level, x, y, z, Math.max(1.5, radius * 0.8)));
    }

    static final int CRATER_GLOW_TICKS = 120;

    static final class CraterGlow extends Anim {
        final double x, y, z, r;

        CraterGlow(ServerLevel level, double x, double y, double z, double r) {
            super(level, Fx.TAG + "_crater");
            this.x = x;
            this.y = y;
            this.z = z;
            this.r = r;
        }

        @Override
        boolean step(int age) {
            if (age == 2) {
                for (int j = 0; j < 10; j++) {
                    double a = Math.PI * 2 * j / 10;
                    Entity e = Fx.glowBlock(level, "minecraft:magma_block", x + Math.cos(a) * r, y - 0.6, z + Math.sin(a) * r,
                            Fx.FAR, tag, 0xFF6A1A);
                    if (e != null) {
                        parts.add(e);
                        Fx.cube(e, 1.2f, 0.7f, 1.2f, new Quaternionf().rotationY((float) a), 0);
                    }
                }
                level.sendParticles(ParticleTypes.FLAME, x, y + 0.5, z, 60, r, 0.3, r, 0.01);
            }
            if (age > 2 && age % 10 == 0 && age < CRATER_GLOW_TICKS - 20) {
                level.sendParticles(ParticleTypes.FLAME, x, y + 0.3, z, 12, r, 0.2, r, 0.01);
                level.sendParticles(ParticleTypes.SMOKE, x, y + 0.5, z, 6, r, 0.2, r, 0.01);
            }
            if (age == CRATER_GLOW_TICKS - 20) {
                for (Entity e : parts) {
                    Fx.vanish(e, 20);                 // cooling away
                }
            }
            return age >= CRATER_GLOW_TICKS;
        }
    }

    /** A wish that failed: its pillar fizzles where it stood. */
    public static void fizzle(ServerLevel level, UUID wishId, UUID owner, double x, double foot, double z, PillarPalette pal) {
        Handoffs.Fizzle f = new Handoffs.Fizzle(level, Fx.wishTag(wishId), pal, new double[]{x, foot, z});
        f.owner = owner;
        RUNNING.add(f);
        LOGGER.info("[reveal] fizzle for wish {}", wishId == null ? "-" : wishId.toString().substring(0, 8));
    }

    /** {@code owner} left or changed worlds: every moment of theirs ends now (the evolved pillar's cleanup). */
    public static void cutFor(UUID owner) {
        if (owner == null) {
            return;
        }
        Titles.forget(owner);
        List<UUID> ended = new ArrayList<>();
        for (Iterator<Anim> it = RUNNING.iterator(); it.hasNext(); ) {
            Anim a = it.next();
            if (owner.equals(a.owner)) {
                a.end();
                it.remove();
                BLUEPRINTS.values().remove(a);
                if (a.wishId != null) {
                    ended.add(a.wishId);
                }
            }
        }
        ended.forEach(Reveals::finished);
    }

    // ---- the building dome ---------------------------------------------------------------------

    /**
     * Put a dome over a building while it is built. {@code key} is the build job; the dome is
     * shattered by {@link #shatter}, or quietly removed by {@link #dropDome} when the build is
     * stopped. Server thread.
     */
    public static void domeFor(Object key, ServerLevel level, UUID wishId, double cx, double cy, double cz,
                               double halfX, double halfZ, double height) {
        domeFor(key, level, wishId, cx, cy, cz, halfX, halfZ, height, false);
    }

    /**
     * As above; {@code bubble} closes it underneath too, for a building that is not standing on
     * the ground (a sky castle, an upside-down wish): a dome's open bottom would show the whole
     * build going up from below.
     */
    public static void domeFor(Object key, ServerLevel level, UUID wishId, double cx, double cy, double cz,
                               double halfX, double halfZ, double height, boolean bubble) {
        if (key == null || level == null) {
            return;
        }
        if (wishId != null && !DOMED.add(wishId)) {
            return;      // this wish's building has had its moment; an edit just appears
        }
        WishOrbs.release(wishId);
        Dome d = new Dome(level, Fx.wishTag(wishId), cx, cy, cz, halfX, halfZ, height, bubble);
        d.wishId = wishId;
        DOMES.put(key, d);
    }

    /**
     * How long a dome stays up before it may shatter. A real castle of 7,406 blocks went up in about
     * a tick (an Opus demo, 2026-09-30), so the dome appeared and burst in the same instant and he
     * never saw the mystery. The build is done underneath; the shatter waits for the moment.
     */
    static final int MIN_DOME_TICKS = 40;

    /** The build finished: the dome flies apart (once it has been up long enough to be seen). */
    public static void shatter(Object key) {
        Handoffs.Blueprint bp = key == null ? null : BLUEPRINTS.remove(key);
        if (bp != null) {
            bp.built();
            return;
        }
        Dome d = key == null ? null : DOMES.get(key);
        if (d == null) {
            return;
        }
        if (d.age < MIN_DOME_TICKS) {
            d.shatterPending = true;
            return;
        }
        DOMES.remove(key);
        burst(d);
    }

    private static void burst(Dome d) {
        d.take();
        Shatter s = new Shatter(d);
        s.wishId = d.wishId;
        RUNNING.add(s);
        PLAYED.merge(Look.BUILD, 1, Integer::sum);
        signature(d.level, d.cx, d.bottom + d.span / 2, d.cz);
        d.level.playSound(null, d.cx, d.cy, d.cz, SoundEvents.AMETHYST_BLOCK_BREAK, SoundSource.BLOCKS, 3.0f, 0.7f);
        LOGGER.info("[reveal] build (whirlwind shattered)");
    }

    /** The build was stopped: the dome goes quietly. */
    public static void dropDome(Object key) {
        Handoffs.Blueprint bp = key == null ? null : BLUEPRINTS.remove(key);
        if (bp != null) {
            bp.end();
            RUNNING.remove(bp);
            if (bp.wishId != null) {
                DOMED.remove(bp.wishId);
            }
            finished(bp.wishId);
        }
        Dome d = key == null ? null : DOMES.remove(key);
        if (d != null) {
            d.take();
            if (d.wishId != null) {
                DOMED.remove(d.wishId);      // never seen, so a retried build still gets its moment
            }
            finished(d.wishId);
        }
    }

    /** Cut one wish's reveal short (a served wish was stopped mid-fanfare). */
    public static void cut(UUID wishId) {
        if (wishId == null) {
            return;
        }
        TRUST.remove(wishId);
        String tag = Fx.wishTag(wishId);
        for (Iterator<Anim> it = RUNNING.iterator(); it.hasNext(); ) {
            Anim a = it.next();
            if (tag.equals(a.tag)) {
                a.end();
                it.remove();
            }
        }
        finished(wishId);
    }

    /** Is a dome up for this build job? (Gate B) */
    static boolean domeUp(Object key) {
        return key != null && DOMES.containsKey(key);
    }

    /** Everything alive right now (Gate B and films). */
    public static int running() {
        return RUNNING.size() + DOMES.size();
    }

    /** Remove everything (world stop). */
    public static void clear() {
        for (Anim a : RUNNING) {
            a.end();
        }
        RUNNING.clear();
        for (Anim a : STARTING) {
            a.end();
        }
        STARTING.clear();
        TRUST.clear();
        ArrivalCues.clear();
        TrustCue.forgetAsked();
        ShockRing.clearLive();
        Titles.clear();
        for (Dome d : DOMES.values()) {
            d.take();
        }
        DOMES.clear();
        DOMED.clear();
        BLUEPRINTS.clear();
        EventCue.clear();
        GIVEN.clear();
        for (UUID id : List.copyOf(HELD.keySet())) {
            deliverHeld(id);           // a server stop or a restart never keeps what a wish gave him
        }
        for (List<Entity> waiting : ARRIVED.values()) {
            waiting.forEach(SummonWatch::show);
        }
        ARRIVED.clear();
        QUEUE.clear();
        SEEN.clear();
        for (UUID id : List.copyOf(AFTER.keySet())) {
            AFTER.remove(id);
        }
        for (var latch : ANNOUNCED.values()) {
            latch.countDown();
        }
        ANNOUNCED.clear();
    }

    // ---- the animations -----------------------------------------------------------------------

    /** One reveal: a handful of displays stepped each tick until done. */
    abstract static class Anim {
        final ServerLevel level;
        final String tag;
        final List<Entity> parts = new ArrayList<>();
        int age;
        /** Whose reveal this is: its end runs the wish's finale. */
        UUID wishId;
        /** Whose wish it is (may be null): a reveal flying to someone who left ends. */
        UUID owner;

        /** Is a child near it lending his own eyes to a photograph? */
        boolean hiddenFrom(List<ServerPlayer> eyes) {
            for (Entity e : parts) {
                if (e != null) {
                    return FxVeil.hiddenAt(eyes, level, e.getX(), e.getZ());
                }
            }
            return false;
        }

        Anim(ServerLevel level, String tag) {
            this.level = level;
            this.tag = tag;
        }

        Entity block(BlockState s, double x, double y, double z) {
            Entity e = Fx.block(level, s, x, y, z, Fx.FAR, tag);
            if (e != null) {
                parts.add(e);
            }
            return e;
        }

        /** Advance; true when finished. */
        abstract boolean step(int age);

        void end() {
            for (Entity e : parts) {
                if (e != null) {
                    e.discard();
                }
            }
            parts.clear();
        }
    }

    /** Creature: a ring of glowing beads on the ground spins inward while a pillar rises and falls. */
    static final class Summon extends Anim {
        static final int BEADS = 16;
        static final int TICKS = 50;
        final double x, y, z;
        Entity pillar;

        Summon(ServerLevel level, String tag, double[] g) {
            super(level, tag);
            x = g[0];
            y = g[1];
            z = g[2];
            for (int i = 0; i < BEADS; i++) {
                block(i % 2 == 0 ? Blocks.STAINED_GLASS.cyan().defaultBlockState() : Blocks.GOLD_BLOCK.defaultBlockState(), x, y, z);
            }
            pillar = block(Blocks.STAINED_GLASS.white().defaultBlockState(), x, y, z);
        }

        @Override
        boolean step(int age) {
            double t = age / (double) TICKS;
            double r = 4.5 * (1 - t * t);
            double spin = age * 0.25;
            for (int i = 0; i < BEADS; i++) {
                double a = spin + Math.PI * 2 * i / BEADS;
                Entity b = parts.get(i);
                b.snapTo(x + Math.cos(a) * r, y + 0.1, z + Math.sin(a) * r, 0f, 0f);
                Fx.cube(b, 1.0f, 0.2f, 1.0f, new Quaternionf().rotationY((float) a), 2);
            }
            float h = (float) (t < 0.6 ? 18 * (t / 0.6) : 18 * (1 - (t - 0.6) / 0.4));
            float w = (float) (2.2 * (1 - t) + 0.2);
            pillar.snapTo(x, y + h / 2, z, 0f, 0f);
            Fx.cube(pillar, w, Math.max(0.05f, h), w, new Quaternionf(), 2);
            if (age % 4 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, x, y + 0.3, z, 6, r * 0.4, 0.1, r * 0.4, 0.02);
            }
            if (age == TICKS) {
                level.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), x, y + 1, z, 2, 0.5, 0.5, 0.5, 0);
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, x, y + 1, z, 60, 1.5, 1.5, 1.5, 0.3);
            }
            return age >= TICKS;
        }
    }

    /** Item: the real item spirals down from the orb into his hand, then pops. */
    static final class Spiral extends Anim {
        static final int TICKS = 40;
        final double[] from;
        final ServerPlayer player;
        Entity item;

        Spiral(ServerLevel level, String tag, double[] from, ServerPlayer player, ItemStack stack) {
            super(level, tag);
            this.from = from;
            this.player = player;
            item = Fx.item(level, stack, from[0], from[1], from[2], tag);
            if (item != null) {
                parts.add(item);
                // Born at nothing, so it grows OUT of the flash: spawned at its default size the
                // client drew one giant sword for a couple of frames before its first pose landed.
                Fx.itemPose(item, 0.01f, new Quaternionf(), 0);
            }
            // The moment it is wished into existence: a flash of light AT the point where the
            // pillar ends and the item begins, so he sees exactly where it came from. A white
            // flash, a burst of sparks out of that point, and a chime.
            level.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), from[0], from[1], from[2], 2, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.END_ROD, from[0], from[1], from[2], 36, 0.1, 0.1, 0.1, 0.25);
            level.sendParticles(ParticleTypes.ELECTRIC_SPARK, from[0], from[1], from[2], 24, 0.3, 0.3, 0.3, 0.4);
            level.playSound(null, from[0], from[1], from[2], SoundEvents.AMETHYST_BLOCK_CHIME,
                    SoundSource.PLAYERS, 2.0f, 1.4f);
        }

        @Override
        boolean step(int age) {
            double t = Math.min(1, age / (double) TICKS);
            // It stops a block and a half in front of his eyes rather than flying through his face.
            double tx = from[0], ty = from[1] - 2, tz = from[2];
            if (player != null) {
                var look = player.getLookAngle();
                tx = player.getX() + look.x * 1.6;
                ty = player.getEyeY() + look.y * 1.6 - 0.2;
                tz = player.getZ() + look.z * 1.6;
            }
            double r = 1.6 * (1 - t);
            double a = age * 0.45;
            double ease = t * t * (3 - 2 * t);
            double x = from[0] + (tx - from[0]) * ease + Math.cos(a) * r;
            double y = from[1] + (ty - from[1]) * ease + Math.sin(t * Math.PI) * 1.2;
            double z = from[2] + (tz - from[2]) * ease + Math.sin(a) * r;
            if (item != null) {
                item.snapTo(x, y, z, 0f, 0f);
                Fx.itemPose(item, (float) (1.6 - 0.8 * t), new Quaternionf().rotationY((float) (age * 0.35)), 2);
            }
            if (age % 3 == 0) {
                level.sendParticles(ParticleTypes.ENCHANT, x, y, z, 4, 0.1, 0.1, 0.1, 0.2);
            }
            if (age == TICKS) {
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, tx, ty, tz, 30, 0.4, 0.4, 0.4, 0.25);
                level.playSound(null, tx, ty, tz, SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.0f, 0.8f);
            }
            return age >= TICKS;
        }
    }

    /** Event: the orb shoots straight up and bursts, as the event begins below it. */
    static final class Launch extends Anim {
        static final int TICKS = 24;
        final double[] from;
        Entity core;

        Launch(ServerLevel level, String tag, double[] from) {
            super(level, tag);
            this.from = from;
            core = block(WishOrbs.CORE, from[0], from[1], from[2]);
        }

        @Override
        boolean step(int age) {
            double t = age / (double) TICKS;
            double y = from[1] + 12 * t * t;
            core.snapTo(from[0], y, from[2], 0f, 0f);
            Fx.cube(core, 2.0f, 2.0f, 2.0f, new Quaternionf().rotationXYZ(age * 0.3f, age * 0.2f, 0), 2);
            level.sendParticles(ParticleTypes.FIREWORK, from[0], y - 0.8, from[2], 3, 0.1, 0.1, 0.1, 0.02);
            if (age == TICKS) {
                level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, from[0], y, from[2], 1, 0, 0, 0, 0);
                level.sendParticles(ParticleTypes.FIREWORK, from[0], y, from[2], 80, 2, 2, 2, 0.3);
                level.playSound(null, from[0], y, from[2], SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 3f, 1f);
            }
            return age >= TICKS;
        }
    }

    /**
     * Picture: a gold frame draws itself around the picture, bead by bead, then flashes. It is
     * traced in the picture's own plane and at its size — the first cut drew a fixed 7 × 5
     * in the X-Y plane, 90° off any picture facing east or west.
     */
    static final class Frame extends Anim {
        /** 1.3 s: the first cut's 2.2 s trail of beads was too slow (2026-10-01). */
        static final int TICKS = 26;
        final RevealFrame f;
        final int beads;
        final double[] c;

        Frame(ServerLevel level, String tag, RevealFrame f) {
            super(level, tag);
            this.f = f;
            this.beads = f.beads();
            this.c = new double[]{f.cx(), f.cy(), f.cz()};
        }

        @Override
        boolean step(int age) {
            int want = Math.min(beads, age * beads / (TICKS - 8) + 1);
            while (parts.size() < want) {
                double[] e = f.edge(parts.size() / (double) beads);
                Entity b = block(Blocks.GOLD_BLOCK.defaultBlockState(), e[0], e[1], e[2]);
                Fx.cube(b, 0.7f, 0.7f, 0.7f, new Quaternionf(), 0);
            }
            if (age == TICKS - 6) {
                int[] r = f.right();
                double sx = Math.abs(r[0]) * f.halfW() * 0.6 + 0.2, sz = Math.abs(r[1]) * f.halfW() * 0.6 + 0.2;
                level.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), c[0], c[1], c[2], 2, sx, 1, sz, 0);
                level.sendParticles(ParticleTypes.END_ROD, c[0], c[1], c[2], 40, sx, f.halfH() * 0.6, sz, 0.05);
            }
            return age >= TICKS;
        }
    }

    /** Anything else: the orb bursts into a ring of beads that fly outward and shrink. */
    static final class Burst extends Anim {
        static final int BEADS = 16;
        static final int TICKS = 30;
        final double[] c;

        Burst(ServerLevel level, String tag, double[] c) {
            super(level, tag);
            this.c = c;
            for (int i = 0; i < BEADS; i++) {
                block(i % 2 == 0 ? WishOrbs.BEAD_LIT : WishOrbs.SHELL, c[0], c[1], c[2]);
            }
            level.sendParticles(ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), c[0], c[1], c[2], 1, 0, 0, 0, 0);
        }

        @Override
        boolean step(int age) {
            double t = age / (double) TICKS;
            double r = 9 * Math.sqrt(t);
            for (int i = 0; i < BEADS; i++) {
                double a = Math.PI * 2 * i / BEADS;
                Entity b = parts.get(i);
                b.snapTo(c[0] + Math.cos(a) * r, c[1] + Math.sin(t * Math.PI) * 1.5, c[2] + Math.sin(a) * r, 0f, 0f);
                float s = (float) (1.1 * (1 - t) + 0.05);
                Fx.cube(b, s, s, s, new Quaternionf().rotationXYZ(age * 0.3f, (float) a, 0), 2);
            }
            if (age == 2) {
                level.sendParticles(ParticleTypes.TOTEM_OF_UNDYING, c[0], c[1], c[2], 50, 1, 1, 1, 0.4);
            }
            return age >= TICKS;
        }
    }

    /**
     * A building's whirlwind: the pillar's own blocks, scaled up into a whirlwind that
     * opens out from the middle of the spot and spins around the building while it goes up, so the
     * building is a mystery inside a storm of glowing blocks rather than behind glass. The design:
     * the block swirl scaled up to many more blocks, expanding into a whirlwind around the building,
     * then the shatter, where the blocks fly off from it. Over a building that is not standing on the ground it tapers to a tail
     * underneath, so the build is wrapped from below too. Hidden for photographs.
     */
    static final class Dome {
        /** Ticks the whirlwind takes to open out from the middle to its full width. */
        static final int EXPAND = 20;
        /** The most blocks one whirlwind spins: every one is a display moved each tick. */
        static final int MAX_BLOCKS = 168;
        final ServerLevel level;
        final String tag;
        final double cx, cy, cz, rx, rz, height;
        /** Where the swirl starts and how tall it is (a floating build's reaches below it). */
        final double bottom, span;
        final boolean bubble;
        boolean shatterPending;
        UUID wishId;
        /** Each block: {height fraction, phase, angular speed, size, palette index}. */
        final List<double[]> seeds = new ArrayList<>();
        final List<Entity> parts = new ArrayList<>();
        int age;

        Dome(ServerLevel level, String tag, double cx, double cy, double cz, double halfX, double halfZ,
             double height, boolean bubble) {
            this.level = level;
            this.tag = tag;
            this.cx = cx;
            this.cy = cy;
            this.cz = cz;
            this.rx = Math.min(26, halfX + 2.5);
            this.rz = Math.min(26, halfZ + 2.5);
            this.bubble = bubble;
            this.height = Math.min(48, height + 2);
            this.bottom = bubble ? cy - 5 : cy;
            this.span = bubble ? this.height + 7 : this.height + 1;
            double r = (rx + rz) / 2;
            int bands = (int) Math.max(4, Math.min(12, Math.round(span / 2.2)));
            int perBand = (int) Math.max(8, Math.min(26, Math.round(2 * Math.PI * r / 2.4)));
            perBand = Math.min(perBand, MAX_BLOCKS / bands);
            java.util.Random rnd = new java.util.Random(tag.hashCode());
            int n = 0;
            for (int b = 0; b < bands; b++) {
                // Alternate bands spin a little faster, so the whirlwind reads as moving air rather
                // than one rigid wheel.
                double speed = 0.16 + 0.05 * (b % 3) + 0.02 * b / (double) bands;
                for (int k = 0; k < perBand; k++) {
                    double f = (b + rnd.nextDouble()) / bands;
                    double phase = Math.PI * 2 * (k + 0.5 * (b % 2)) / perBand + rnd.nextDouble() * 0.3;
                    double size = (0.55 + 0.35 * rnd.nextDouble()) * Math.max(0.8, Math.min(1.5, r / 7));
                    seeds.add(new double[]{f, phase, speed, size, n++ % WishOrbs.HELIX.length});
                }
            }
        }

        /** How wide the whirlwind is at height fraction {@code f}: it flares out toward the top. */
        double flare(double f) {
            if (bubble) {
                double base = (bottom + span - cy - height) / span;   // fraction below the build
                return f < base ? 0.25 + 0.75 * f / Math.max(0.01, base) : 1.0 + 0.2 * f;
            }
            return 0.85 + 0.3 * f;
        }

        double[] at(int i, int age) {
            double[] s = seeds.get(i);
            double t = Math.min(1, age / (double) EXPAND);
            double grow = 1 - (1 - t) * (1 - t) * (1 - t);     // out fast, settle gently
            double a = s[1] + age * s[2];
            double rs = (0.12 + 0.88 * grow) * flare(s[0]);
            double y = bottom + s[0] * span * (0.25 + 0.75 * grow) + 0.35 * Math.sin(age * 0.17 + s[1] * 3);
            return new double[]{cx + Math.cos(a) * rx * rs, y, cz + Math.sin(a) * rz * rs};
        }

        void step(boolean shooting) {
            if (shooting) {
                take();
                return;
            }
            if (parts.isEmpty()) {
                for (int i = 0; i < seeds.size(); i++) {
                    double[] q = at(i, age);
                    parts.add(Fx.block(level, WishOrbs.HELIX[(int) seeds.get(i)[4]], q[0], q[1], q[2], Fx.FAR, tag));
                }
            }
            age++;
            for (int i = 0; i < parts.size(); i++) {
                Entity e = parts.get(i);
                if (e == null) {
                    continue;
                }
                double[] q = at(i, age);
                e.snapTo(q[0], q[1], q[2], 0f, 0f);
                float sz = (float) seeds.get(i)[3];
                Fx.cube(e, sz, sz, sz, new Quaternionf().rotationXYZ(age * 0.21f + i, age * 0.33f, i * 0.7f), 2);
            }
            if (age % 6 == 0) {
                level.sendParticles(ParticleTypes.CLOUD, cx, bottom + span * 0.4, cz, 14, rx * 0.7, span * 0.35, rz * 0.7, 0.08);
            }
            if (age % 10 == 0) {
                level.sendParticles(ParticleTypes.END_ROD, cx, bottom + span / 2, cz, 20, rx * 0.8, span * 0.4, rz * 0.8, 0.05);
            }
        }

        void take() {
            for (Entity e : parts) {
                if (e != null) {
                    e.discard();
                }
            }
            parts.clear();
        }
    }

    /**
     * The whirlwind flying apart when the building is done: every block is flung off along the way
     * it was spinning and outward, tumbling and shrinking as it falls away, with a firework.
     */
    static final class Shatter extends Anim {
        static final int TICKS = 36;
        final Dome d;
        final List<double[]> vel = new ArrayList<>();
        final List<double[]> pos = new ArrayList<>();
        final List<Float> size = new ArrayList<>();

        Shatter(Dome d) {
            super(d.level, d.tag);
            this.d = d;
            for (int i = 0; i < d.seeds.size(); i++) {
                double[] s = d.seeds.get(i);
                double[] q = d.at(i, d.age);
                double dx = q[0] - d.cx, dz = q[2] - d.cz;
                double len = Math.max(0.1, Math.sqrt(dx * dx + dz * dz));
                double ox = dx / len, oz = dz / len;
                // Outward, plus the way it was already going round (a sling letting go), plus a lift.
                double sp = 0.8 + 0.4 * ((i * 37) % 10) / 10.0;
                Entity e = block(WishOrbs.HELIX[(int) s[4]], q[0], q[1], q[2]);
                if (e == null) {
                    continue;
                }
                pos.add(q);
                vel.add(new double[]{(ox - oz * 0.6) * sp, 0.35 + 0.25 * s[0], (oz + ox * 0.6) * sp});
                size.add((float) s[3]);
            }
            level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, d.cx, d.bottom + d.span / 2, d.cz, 1, 0, 0, 0, 0);
            level.sendParticles(ParticleTypes.FIREWORK, d.cx, d.bottom + d.span, d.cz, 120, d.rx * 0.6, 2, d.rz * 0.6, 0.4);
        }

        @Override
        boolean step(int age) {
            double t = age / (double) TICKS;
            for (int i = 0; i < parts.size(); i++) {
                double[] p = pos.get(i), v = vel.get(i);
                p[0] += v[0];
                p[1] += v[1];
                p[2] += v[2];
                v[0] *= 0.97;
                v[2] *= 0.97;
                v[1] -= 0.05;
                Entity e = parts.get(i);
                e.snapTo(p[0], p[1], p[2], 0f, 0f);
                float s = (float) (size.get(i) * (1 - t * 0.85));
                Fx.cube(e, s, s, s, new Quaternionf().rotationXYZ(age * 0.5f + i, age * 0.4f, i), 2);
            }
            return age >= TICKS;
        }
    }

    /** A spot, for callers holding a BlockPos. */
    public static double[] centre(BlockPos p) {
        return new double[]{p.getX() + 0.5, p.getY(), p.getZ() + 0.5};
    }
}
