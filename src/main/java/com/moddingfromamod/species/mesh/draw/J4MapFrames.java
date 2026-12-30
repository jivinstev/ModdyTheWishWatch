package com.moddingfromamod.species.mesh.draw;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.game.ClientboundMapItemDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.saveddata.maps.MapId;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * J4 (docs/MESH_CREATURES.md): a creature's mesh as MAP pixels sent over
 * the wire, drawn by one constant shader (the text shader, which also draws every map). Nothing per creature is in the
 * resource pack, so a new creature needs no reload. The maps are {@code species/mesh/MeshPacks}'
 * (first the prototype's {@code j4pack.py}'s); each is shown by an invisible fixed item frame near the creature, and the
 * pose streams into a ring in every map each tick ({@link J4Ring}), relative to that map's frame.
 *
 * <p>Two sets of maps and frames leapfrog: an item frame never moves on a client (its position is sent once, when it is
 * spawned), so when the creature walks away from its frame the other set's frame is spawned beside it, that set's ring
 * rewritten relative to it and shown, and the first set hidden a tick later. Both sets are correct while both show.
 *
 * <p><b>Only players TRACKING the creature get its maps</b> (docs/MESH_CREATURES.md, Performance): the carrier's own
 * entity tracking ({@code ChunkMap.getPlayersWatching}), less those shown it as J3. A player who starts tracking it (who
 * joins, walks into range or changes dimension) is sent the full maps and the ring then; one who stops is forgotten, so
 * coming back sends them again. Pose entries go to the trackers only, not to every player in the level.
 */
@EventBusSubscriber
public final class J4MapFrames {
    /** J4 for a creature made after a player joined: on unless {@code -Dmoddingfromamod.j4=off} (a J3-only A/B). */
    public static final boolean ON = !"off".equals(System.getProperty("moddingfromamod.j4"));
    static final int RING = J4Ring.RING, ENTRY = J4Ring.ENTRY;   // the ring's layout and encoding: J4Ring (Gate A)

    record Data(String id, List<String> parts, List<byte[]> maps, int[] ids, double ymid) {
    }

    private static final Map<String, Data> DATA = new LinkedHashMap<>();

    private static final class Set {
        final MapId[] maps;
        final ItemFrame[] frames;
        Vec3 at;                                        // the frames' entity position
        boolean shown;

        Set(int n) {
            maps = new MapId[n];
            frames = new ItemFrame[n];
        }
    }

    private static final class Live {
        final Data data;
        final Set[] sets = new Set[2];
        int active = -1;
        int hideNext = -1;
        final long[] stamp = new long[RING];
        final double[][] pose = new double[RING][];
        final int[][] sels = new int[RING][];
        long bytes;
        int packets;
        int placed;                                     // frame moves (re-anchors), for the take's log
        int ticks, still, stillAngles;                  // ticks; ticks whose position / limb angles equal the last
        double[] last;
        net.minecraft.world.entity.Entity carrier;      // whose trackers get the maps; null: every player (dev)
        final java.util.Set<UUID> sentTo = new java.util.HashSet<>();   // trackers already sent the full maps
        List<ServerPlayer> audience = List.of();        // this tick's trackers shown J4
        final Map<UUID, int[]> got = new HashMap<>();   // per player: full maps, whole rings, pose entries, flags sent

        Live(Data data) {
            this.data = data;
        }
    }

    /** The players to send this creature's maps to now: its trackers (or the level's players), shown it as J4. */
    static List<ServerPlayer> watchers(ServerLevel level, net.minecraft.world.entity.Entity carrier, String id) {
        List<ServerPlayer> all = carrier == null || carrier.isRemoved() ? level.players()
                : level.getChunkSource().chunkMap.getPlayersWatching(carrier);
        List<ServerPlayer> out = new ArrayList<>(all.size());
        for (ServerPlayer p : all) {
            if (MeshAudience.j4(p, id)) {
                out.add(p);
            }
        }
        return out;
    }

    /** Update who tracks the creature: a new tracker is sent the full maps and the ring (and flags) of each set. */
    private static void track(Live l, ServerLevel level) {
        l.audience = watchers(level, l.carrier, l.data.id());
        java.util.Set<UUID> now = new java.util.HashSet<>();
        for (ServerPlayer p : l.audience) {
            now.add(p.getUUID());
            if (l.sentTo.add(p.getUUID())) {
                sendAll(l, p);
                for (Set set : l.sets) {
                    if (set.at != null) {
                        writeRing(l, set, level, p);
                    }
                }
            }
        }
        l.sentTo.retainAll(now);
    }

    /** Who has been sent this creature's maps (a test). */
    public static java.util.Set<UUID> sentTo(UUID key) {
        Live l = LIVE.get(key);
        return l == null ? java.util.Set.of() : java.util.Set.copyOf(l.sentTo);
    }

    /** What one player has been sent of a creature's maps, by kind (a test: a J3 player gets none of any). */
    public record Sent(int fullMaps, int rings, int entries, int flags) {
        public int total() {
            return fullMaps + rings + entries + flags;
        }
    }

    /** {@link Sent} for {@code player} and the creature whose carrier is {@code key}; all zero when nothing was sent. */
    public static Sent sent(UUID key, UUID player) {
        Live l = LIVE.get(key);
        int[] g = l == null ? null : l.got.get(player);
        return g == null ? new Sent(0, 0, 0, 0) : new Sent(g[0], g[1], g[2], g[3]);
    }

    /** Count one map packet to {@code p} by its patch's shape: a whole map, the ring's rows, a flag pixel, or an entry. */
    private static void tally(Live l, ServerPlayer p, MapItemSavedData.MapPatch patch) {
        int kind = patch.width() == 128 && patch.height() == 128 ? 0
                : patch.height() == J4Ring.ROWS ? 1 : patch.width() == 1 && patch.height() == 1 ? 3 : 2;
        l.got.computeIfAbsent(p.getUUID(), u -> new int[4])[kind]++;
    }

    /** Why nobody was sent the maps (a test's failure message): posed or not, the carrier, its trackers. */
    public static String why(UUID key) {
        Live l = LIVE.get(key);
        if (l == null) {
            return "not attached";
        }
        var c = l.carrier;
        String w = c == null || c.isRemoved() || !(c.level() instanceof ServerLevel sl) ? "carrier gone"
                : sl.getChunkSource().chunkMap.getPlayersWatching(c).stream().map(p -> p.getGameProfile().getName())
                        .toList().toString();
        return "posed " + l.packets + " packets, active set " + l.active + ", carrier " + (c == null ? "none"
                : c.getType().toShortString() + (c.isRemoved() ? " (removed)" : "")) + ", tracked by " + w;
    }

    /** {@link #why(UUID)}, and what {@code p} sees of the carrier: its chunk in view, sent to it, how far. */
    public static String why(UUID key, ServerPlayer p) {
        Live l = LIVE.get(key);
        var c = l == null ? null : l.carrier;
        if (c == null) {
            return why(key);
        }
        return why(key) + "; " + p.getGameProfile().getName() + ": chunk in view "
                + p.getChunkTrackingView().contains(c.chunkPosition()) + ", broadcast " + c.broadcastToPlayer(p)
                + ", " + Math.round(Math.sqrt(p.distanceToSqr(c))) + " blocks, tags " + c.getTags();
    }

    private static final Map<UUID, Live> LIVE = new HashMap<>();
    /** Map bytes sent to each player (the per-player selection's evidence: a J3 player should get none). */
    private static final Map<String, long[]> TO = new java.util.TreeMap<>();

    private static void count(ServerPlayer p, int bytes) {
        long[] c = TO.computeIfAbsent(p.getGameProfile().getName(), q -> new long[2]);
        c[0] += bytes;
        c[1]++;
    }

    public static String perPlayer() {
        StringBuilder b = new StringBuilder();
        TO.forEach((n, c) -> b.append(n).append(": ").append(c[1]).append(" map packets, ").append(c[0]).append(" bytes; "));
        return b.toString();
    }
    private static final List<String> LOG = new ArrayList<>();

    private J4MapFrames() {
    }

    public static List<String> log() {
        return LOG;
    }

    /** {@code <id>_j4.json} from j4pack.py. */
    public static void load(String id, java.nio.file.Path file) throws java.io.IOException {
        var o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject();
        List<String> parts = new ArrayList<>();
        o.getAsJsonArray("parts").forEach(e -> parts.add(e.getAsString()));
        List<byte[]> maps = new ArrayList<>();
        o.getAsJsonArray("maps").forEach(e -> maps.add(Base64.getDecoder().decode(e.getAsString())));
        var a = o.getAsJsonArray("ids");
        int[] ids = new int[a.size()];                  // 64: value v is written as map colour ids[v] (j4pack)
        for (int i = 0; i < ids.length; i++) {
            ids[i] = a.get(i).getAsInt();
        }
        DATA.put(id, new Data(id, parts, maps, ids, o.get("ymid").getAsDouble()));
        LOG.add("j4 " + id + ": " + maps.size() + " maps");
    }

    public static boolean has(String id) {
        return DATA.containsKey(id);
    }

    public static boolean attached(UUID key) {
        return LIVE.containsKey(key);
    }

    public static void attach(UUID key, String id, ServerLevel level) {
        attach(key, id, level, null);
    }

    /** {@link #attach}, its maps sent only to {@code carrier}'s trackers (null: every player in the level). */
    public static void attach(UUID key, String id, ServerLevel level, net.minecraft.world.entity.Entity carrier) {
        Data d = DATA.get(id);
        Live l = new Live(d);
        l.carrier = carrier;
        for (int s = 0; s < 2; s++) {
            Set set = new Set(d.maps().size());
            for (int m = 0; m < d.maps().size(); m++) {
                set.maps[m] = level.getFreeMapId();
            }
            l.sets[s] = set;
        }
        LIVE.put(key, l);
        track(l, level);                                // its trackers shown it as J4 get the maps now
        LOG.add("j4 attach " + id + " maps " + d.maps().size() + " x2");
    }

    private static void sendAll(Live l, ServerPlayer p) {
        for (Set set : l.sets) {
            for (int m = 0; m < set.maps.length; m++) {
                byte[] b = l.data.maps().get(m).clone();
                b[4] = (byte) l.data.ids()[set.shown ? 0 : 1];
                var patch = new MapItemSavedData.MapPatch(0, 0, 128, 128, b);
                p.connection.send(new ClientboundMapItemDataPacket(set.maps[m], (byte) 0, true, null, patch));
                tally(l, p, patch);
                count(p, b.length);
                l.bytes += b.length;
                l.packets++;
            }
        }
    }

    /** This player's client no longer has the maps it was sent (a camera whose view was held): send them again. */
    public static void resend(UUID player) {
        for (Live l : LIVE.values()) {
            l.sentTo.remove(player);
        }
    }

    /** A player who leaves is forgotten, so when they come back (tracking the creature again) they get the maps. */
    @SubscribeEvent
    public static void onLeave(PlayerEvent.PlayerLoggedOutEvent event) {
        for (Live l : LIVE.values()) {
            l.sentTo.remove(event.getEntity().getUUID());
        }
    }

    public static void detach(UUID key) {
        List<String> t = traffic();
        Live l = LIVE.remove(key);
        if (l != null) {
            LOG.addAll(t);                              // the creature's numbers, kept past its removal
            for (Set set : l.sets) {
                for (ItemFrame f : set.frames) {
                    if (f != null) {
                        f.discard();
                    }
                }
            }
        }
    }

    private static void broadcast(ServerLevel level, Live l, ClientboundMapItemDataPacket pkt, int size) {
        for (ServerPlayer p : l.audience) {             // this tick's trackers shown J4 (track)
            p.connection.send(pkt);
            pkt.colorPatch().ifPresent(patch -> tally(l, p, patch));
            count(p, size);
            l.bytes += size;
            l.packets++;
        }
    }

    /** One ring entry, its position relative to {@code at} (J4Ring.entry). */
    private static int[] entry(Live l, int k, Vec3 at) {
        return J4Ring.entry(l.stamp[k], l.pose[k], l.sels[k], at.x, at.y, at.z);
    }

    private static byte[] bytes(Live l, int[] v) {
        byte[] b = new byte[v.length];
        for (int i = 0; i < v.length; i++) {
            b[i] = (byte) l.data.ids()[v[i]];
        }
        return b;
    }

    /** The whole ring (rows 4-6), relative to the set's frame, and its hidden flag. To one player, or all if null. */
    private static void writeRing(Live l, Set set, ServerLevel level, ServerPlayer only) {
        int[] rows = new int[128 * 3];
        for (int k = 0; k < RING; k++) {
            int[] e = entry(l, k, set.at);
            System.arraycopy(e, 0, rows, J4Ring.offsetInRows(k), ENTRY);
        }
        byte[] b = bytes(l, rows);
        for (MapId id : set.maps) {
            var patch = new MapItemSavedData.MapPatch(0, J4Ring.FIRST_ROW, 128, J4Ring.ROWS, b);
            var pkt = new ClientboundMapItemDataPacket(id, (byte) 0, true, null, patch);
            if (only != null) {
                only.connection.send(pkt);
                tally(l, only, patch);
            } else {
                broadcast(level, l, pkt, b.length);
            }
        }
        flag(l, set, level, only);
    }

    private static void flag(Live l, Set set, ServerLevel level, ServerPlayer only) {
        byte[] f = {(byte) l.data.ids()[set.shown ? 0 : 1]};
        for (MapId id : set.maps) {
            var patch = new MapItemSavedData.MapPatch(4, 0, 1, 1, f);
            var pkt = new ClientboundMapItemDataPacket(id, (byte) 0, true, null, patch);
            if (only != null) {
                only.connection.send(pkt);
                tally(l, only, patch);
            } else {
                broadcast(level, l, pkt, 1);
            }
        }
    }

    /** Put set {@code s}'s frames beside the creature (new entities: a frame's position reaches a client only once). */
    private static void place(Live l, int s, ServerLevel level, Vec3 feet) {
        Set set = l.sets[s];
        l.placed++;
        for (ItemFrame f : set.frames) {
            if (f != null) {
                f.discard();
            }
        }
        BlockPos at = BlockPos.containing(feet.x, feet.y + l.data.ymid(), feet.z);
        for (int m = 0; m < set.maps.length; m++) {
            ItemFrame f = new ItemFrame(level, at, Direction.UP);
            ItemStack map = new ItemStack(Items.FILLED_MAP);
            map.set(DataComponents.MAP_ID, set.maps[m]);
            f.setSilent(true);                           // or every frame placed clicks "item added" at everyone near (heard 2026-12-23)
            f.setItem(map, false);
            f.setInvisible(true);
            var tag = com.moddingfromamod.compat.EntityNbt.save(f);
            tag.putBoolean("Fixed", true);
            tag.putBoolean("Invisible", true);
            com.moddingfromamod.compat.EntityNbt.load(f, tag);
            f.addTag("j4");
            f.addTag("j4m:" + l.data.id());              // sent only to players shown this mesh as J4 (MeshAudience)
            level.addFreshEntity(f);
            set.frames[m] = f;
            set.at = f.position();
        }
    }

    /**
     * This tick's pose: {@code pose} = x, y, z (the creature's feet, world), heading (radians, the mesh frame's turn about
     * Y), roll, hurt (0..15), then one swing per part in {@link Data#parts()} order; {@code sel} the axis selector per part.
     */
    public static void pose(UUID key, ServerLevel level, long now, double[] pose, int[] sel) {
        Live l = LIVE.get(key);
        if (l == null) {
            return;
        }
        track(l, level);
        l.ticks++;
        if (l.last != null) {
            if (l.last[0] == pose[0] && l.last[1] == pose[1] && l.last[2] == pose[2] && l.last[3] == pose[3]) {
                l.still++;
            }
            boolean same = true;
            for (int j = 6; j < pose.length; j++) {
                same &= l.last[j] == pose[j];
            }
            if (same) {
                l.stillAngles++;
            }
        }
        l.last = pose.clone();
        int k = J4Ring.slot(now);
        boolean first = l.pose[k] == null && l.active < 0;
        l.stamp[k] = now;
        l.pose[k] = pose;
        l.sels[k] = sel;
        if (first) {                                     // fill the ring so the first frame has a pose either side
            for (int j = 0; j < RING; j++) {
                l.stamp[j] = now - Math.floorMod(k - j, RING);
                l.pose[j] = pose;
                l.sels[j] = sel;
            }
        }
        if (l.hideNext >= 0) {
            Set old = l.sets[l.hideNext];
            old.shown = false;
            flag(l, old, level, null);
            l.hideNext = -1;
        }
        Vec3 feet = new Vec3(pose[0], pose[1], pose[2]);
        Vec3 mid = feet.add(0, l.data.ymid(), 0);
        int next = J4Ring.reanchor(l.active, l.active < 0 ? 0 : l.sets[l.active].at.distanceTo(mid));
        if (next >= 0) {
            Set set = l.sets[next];
            set.shown = false;                           // hidden while its frames move (they were hidden already)
            flag(l, set, level, null);
            place(l, next, level, feet);
            set.shown = true;
            writeRing(l, set, level, null);              // the whole ring relative to the new frames, then shown
            if (l.active >= 0) {
                l.hideNext = l.active;
            }
            l.active = next;
            return;
        }
        int[] e = entry(l, k, l.sets[l.active].at);
        for (Set set : l.sets) {
            if (!set.shown) {
                continue;
            }
            byte[] b = bytes(l, set == l.sets[l.active] ? e : entry(l, k, set.at));
            for (MapId id : set.maps) {
                broadcast(level, l, new ClientboundMapItemDataPacket(id, (byte) 0, true, null,
                        new MapItemSavedData.MapPatch(J4Ring.column(k), J4Ring.row(k), ENTRY, 1, b)), b.length);
            }
        }
    }

    /** Bytes and packets sent per creature so far (map payloads only). */
    public static List<String> traffic() {
        List<String> out = new ArrayList<>();
        LIVE.forEach((u, l) -> out.add(l.data.id() + ": " + l.packets + " packets, " + l.bytes + " bytes, frames moved " + l.placed + "x, "
                + l.still + "/" + l.ticks + " ticks with the same place+heading, " + l.stillAngles + " with the same limbs"));
        return out;
    }
}
