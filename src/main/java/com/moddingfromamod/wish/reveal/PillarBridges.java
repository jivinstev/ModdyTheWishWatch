package com.moddingfromamod.wish.reveal;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import org.joml.Vector3f;

/**
 * <b>A bridge of light between two wishers' pillars</b>, drawn from {@link BridgeBook}'s decisions: one strip
 * in each wisher's colour, side by side, from one top to the other, drawn out over {@link PillarLook#BRIDGE_DRAW} ticks
 * when it forms, with motes of both colours along it (what a Bedrock player sees). Each strip is two crossed bands, so
 * it reads from below and from the side. It follows an end that re-forms (the new pillar's top), holds an end whose
 * pillar committed, and goes when the book says so.
 *
 * <p>Only wishers who are here count: online and in the pillar's world (a test names its own owners present). Server
 * thread only; {@link WishOrbs#tick} drives it.
 */
public final class PillarBridges {

    /** On every bridge display, beside {@link Fx#TAG}. */
    public static final String TAG = Fx.TAG + "_bridge";

    /** One evolved pillar standing now: whose wish, which, its world, its top, its colour. */
    record Top(UUID wish, UUID owner, ServerLevel level, double x, double y, double z, PillarPalette palette) {
    }

    private static final BridgeBook BOOK = new BridgeBook();
    /** Each bridge's displays (4: two crossed bands per colour) and its world. */
    private static final Map<String, Drawn> DRAWN = new HashMap<>();
    /** Test seam: owners counted as here without a player (a GameTest's own ids only). */
    private static final Set<UUID> PRESENT_FOR_TEST = ConcurrentHashMap.newKeySet();

    private static final class Drawn {
        final ServerLevel level;
        final List<Entity> parts = new ArrayList<>();
        final PillarLook.Budget budget = new PillarLook.Budget();
        /** Its strips were taken from {@link FxBudget#SHARED} (else it is motes only). */
        boolean granted;
        /** The span its strips were last posed to: a pose is only sent when it changes. */
        Vector3f posed;

        Drawn(ServerLevel level) {
            this.level = level;
        }
    }

    private PillarBridges() {
    }

    /** {@code owner}'s pillar was taken by a reveal (a commit): its bridge end may hold while it re-forms. */
    static synchronized void committed(UUID owner, UUID wishId) {
        BOOK.committed(owner);
    }

    /** {@code owner} left or changed worlds: their bridges come down now. */
    public static synchronized void dropOwner(UUID owner) {
        if (owner == null) {
            return;
        }
        for (String k : BOOK.dropOwner(owner)) {
            take(DRAWN.remove(k));
        }
    }

    public static synchronized void clear() {
        BOOK.clear();
        for (Drawn d : DRAWN.values()) {
            take(d);
        }
        DRAWN.clear();
    }

    /** How many bridges stand now (Gate B). */
    public static synchronized int count() {
        return BOOK.bridges().size();
    }

    /** Does a bridge join these two wishers now (Gate B)? */
    public static synchronized boolean joined(UUID a, UUID b) {
        return a != null && b != null && BOOK.bridges().containsKey(BridgeBook.key(a, b));
    }

    /** Where {@code whose} end of the bridge between {@code a} and {@code b} is now, or null (Gate B). */
    static synchronized double[] endOf(UUID a, UUID b, UUID whose) {
        BridgeBook.Bridge br = a == null || b == null ? null : BOOK.bridges().get(BridgeBook.key(a, b));
        if (br == null) {
            return null;
        }
        BridgeBook.Top t = br.a.equals(whose) ? br.endA : br.b.equals(whose) ? br.endB : null;
        return t == null ? null : new double[]{t.x(), t.y(), t.z()};
    }

    /** Test seam: count {@code owner} as here. Undo with {@link #absentForTest}. */
    public static void presentForTest(UUID owner) {
        PRESENT_FOR_TEST.add(owner);
    }

    public static void absentForTest(UUID owner) {
        PRESENT_FOR_TEST.remove(owner);
        dropOwner(owner);
    }

    private static boolean here(MinecraftServer server, UUID owner, ServerLevel level) {
        if (PRESENT_FOR_TEST.contains(owner)) {
            return true;
        }
        ServerPlayer p = server == null ? null : server.getPlayerList().getPlayer(owner);
        return p != null && p.level() == level;
    }

    private static String world(ServerLevel level) {
        return String.valueOf(level.dimension());
    }

    static synchronized void tick(MinecraftServer server, List<Top> standing, long now) {
        if (standing.isEmpty() && BOOK.bridges().isEmpty()) {
            return;
        }
        Map<String, ServerLevel> levels = new HashMap<>();
        List<BridgeBook.Top> tops = new ArrayList<>();
        for (Top t : standing) {
            if (!here(server, t.owner(), t.level())) {
                continue;
            }
            levels.put(world(t.level()), t.level());
            tops.add(new BridgeBook.Top(t.owner(), t.wish(), world(t.level()), t.x(), t.y(), t.z(), t.palette().halo()));
        }
        // an owner who is no longer here loses their bridges at once, whatever the grace
        for (BridgeBook.Bridge br : new ArrayList<>(BOOK.bridges().values())) {
            for (UUID o : new UUID[]{br.a, br.b}) {
                if (!PRESENT_FOR_TEST.contains(o) && (server == null || server.getPlayerList().getPlayer(o) == null)) {
                    for (String k : BOOK.dropOwner(o)) {
                        take(DRAWN.remove(k));
                    }
                }
            }
        }
        BridgeBook.Change ch = BOOK.update(tops, now);
        for (String k : ch.gone()) {
            Drawn d = DRAWN.remove(k);
            if (d != null && !d.parts.isEmpty()) {
                Entity first = d.parts.get(0);
                Fx.particles(d.level, ParticleTypes.END_ROD, first.getX(), first.getY(), first.getZ(), 8, 0.3, 0.3, 0.3, 0.02);
            }
            take(d);
        }
        for (BridgeBook.Bridge br : ch.formed()) {
            ServerLevel level = levels.get(br.endA.world());
            if (level == null) {
                continue;
            }
            Drawn d = new Drawn(level);
            DRAWN.put(br.key, d);
            level.playSound(null, br.endA.x(), br.endA.y(), br.endA.z(), SoundEvents.BEACON_POWER_SELECT,
                    SoundSource.PLAYERS, 3f, 1.0f);
            level.playSound(null, br.endB.x(), br.endB.y(), br.endB.z(), SoundEvents.AMETHYST_BLOCK_RESONATE,
                    SoundSource.PLAYERS, 3f, 0.8f);
        }
        for (BridgeBook.Bridge br : ch.moved()) {
            Drawn d = DRAWN.get(br.key);
            if (d != null && !br.holding()) {
                // an end re-formed on a new pillar: a pulse along the bridge as it finds the new top
                d.level.playSound(null, br.endA.x(), br.endA.y(), br.endA.z(), SoundEvents.AMETHYST_BLOCK_CHIME,
                        SoundSource.PLAYERS, 2f, 1.3f);
            }
        }
        for (BridgeBook.Bridge br : BOOK.bridges().values()) {
            Drawn d = DRAWN.get(br.key);
            if (d == null) {
                ServerLevel level = levels.get(br.endA.world());
                if (level == null) {
                    continue;
                }
                d = new Drawn(level);
                DRAWN.put(br.key, d);
            }
            draw(br, d, now);
        }
    }

    private static void draw(BridgeBook.Bridge br, Drawn d, long now) {
        boolean lost = false;
        for (Entity e : d.parts) {
            lost |= e == null || e.isRemoved();       // its chunk unloaded them: build it again
        }
        if (lost) {
            take(d);
        }
        BridgeBook.Top a = br.endA, b = br.endB;
        if (!d.level.hasChunkAt(net.minecraft.core.BlockPos.containing(a.x(), a.y(), a.z()))) {
            return;
        }
        if (d.parts.isEmpty() && (d.granted || FxBudget.SHARED.takeDisplays(PillarLook.BRIDGE_DISPLAYS))) {
            d.granted = true;
            String tag = TAG;
            for (int i = 0; i < PillarLook.BRIDGE_DISPLAYS; i++) {
                int rgb = i < 2 ? a.rgb() : b.rgb();
                Entity e = Fx.band(d.level, a.x(), a.y(), a.z(), Fx.FAR, tag, 0xE6000000 | (rgb & 0xFFFFFF));
                Fx.glide(e, Fx.easeFor(2));          // bridges are stepped every other tick
                Fx.ribbon(e, new Vector3f(), new Vector3f(), 0f, 0f);
                d.parts.add(e);
                d.posed = null;
            }
        }
        Entity anchor = d.parts.isEmpty() ? null : d.parts.get(0);
        if (anchor != null && (Math.abs(anchor.getX() - a.x()) > 1e-3 || Math.abs(anchor.getY() - a.y()) > 1e-3
                || Math.abs(anchor.getZ() - a.z()) > 1e-3)) {
            for (Entity e : d.parts) {
                if (e != null) {
                    e.snapTo(a.x(), a.y(), a.z(), 0f, 0f);
                }
            }
        }
        double f = Math.min(1.0, (now - br.born) / (double) PillarLook.BRIDGE_DRAW);
        Vector3f to = new Vector3f((float) ((b.x() - a.x()) * f), (float) ((b.y() - a.y()) * f), (float) ((b.z() - a.z()) * f));
        // drawn out with an ease longer than the gap between two bridge ticks, so it grows without halting (FxGlide);
        // once it spans the gap nothing is re-sent (a resent pose would restart the client's ease)
        if (d.posed == null || d.posed.distanceSquared(to) > 1e-6f) {
            for (int i = 0; i < d.parts.size(); i++) {
                float lift = i < 2 ? 0.12f : -0.12f;
                Fx.ribbon(d.parts.get(i), new Vector3f(0, lift, 0), new Vector3f(to).add(0, lift, 0), 0.2f,
                        (float) (i % 2 == 0 ? 0 : Math.PI / 2), Fx.easeFor(2));
            }
            d.posed = new Vector3f(to);
        }
        // its motes, for whoever cannot see the bands (a Bedrock player): a few bursts spread ALONG the bridge, not a
        // dotted line of single puffs. Every BRIDGE_MOTE_EVERY ticks, BRIDGE_BURSTS bursts per colour and one end rod:
        // about 12 packets a second (it was ~95: 18 two-particle dust calls and an end rod every 4 ticks)
        if (now % PillarLook.BRIDGE_MOTE_EVERY == 0) {
            double sx = Math.abs(b.x() - a.x()) * f, sz = Math.abs(b.z() - a.z()) * f, sy = Math.abs(b.y() - a.y()) * f;
            double spread = 0.5 / PillarLook.BRIDGE_BURSTS;          // each burst covers its share of the span
            for (int k = 0; k < PillarLook.BRIDGE_BURSTS; k++) {
                double t = f * (k + 0.5) / PillarLook.BRIDGE_BURSTS;
                double x = a.x() + (b.x() - a.x()) * t, y = a.y() + (b.y() - a.y()) * t, z = a.z() + (b.z() - a.z()) * t;
                Fx.dust(d.level, a.rgb(), 1.4f, x, y + 0.12, z, d.budget.take(now, PillarLook.BRIDGE_MOTES), sx * spread,
                        0.03 + sy * spread, sz * spread);
                Fx.dust(d.level, b.rgb(), 1.4f, x, y - 0.12, z, d.budget.take(now, PillarLook.BRIDGE_MOTES), sx * spread,
                        0.03 + sy * spread, sz * spread);
            }
            Fx.particles(d.level, ParticleTypes.END_ROD, a.x() + (b.x() - a.x()) * f * 0.5, a.y() + (b.y() - a.y()) * f * 0.5,
                    a.z() + (b.z() - a.z()) * f * 0.5, d.budget.take(now, 1), 0, 0, 0, 0);
        }
    }

    private static void take(Drawn d) {
        if (d == null) {
            return;
        }
        for (Entity e : d.parts) {
            if (e != null) {
                e.discard();
            }
        }
        d.parts.clear();
        if (d.granted) {
            FxBudget.SHARED.giveBack(PillarLook.BRIDGE_DISPLAYS);
            d.granted = false;
        }
    }
}
