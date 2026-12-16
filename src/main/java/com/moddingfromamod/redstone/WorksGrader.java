package com.moddingfromamod.redstone;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.rules.WorldRule;
import com.moddingfromamod.rules.WorldRules;
import com.moddingfromamod.seam.StandIns;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>Works as wished</b>: the owner's second verdict (2026-12-14), beside the strict rubric. The strict rubric asks
 * whether the wish was granted the redstone way (an added control wired to added outputs); this asks only whether the
 * thing he wished for DOES what he asked, by giving it the stimulus he would and watching what changes. A routine per
 * kind of answer, never per wish:
 * <ul>
 *   <li><b>strict</b>: the rubric passed, so it works;</li>
 *   <li><b>press</b>: every switch the wish added is pressed (and let go, or pressed again), and the wished kind of
 *       output in the building must change and come back, his own existing ones included (a roof trapdoor he already
 *       had);</li>
 *   <li><b>rule</b>: a world rule the wish added that goes off at sunset, sunrise or on a timer is given its moment
 *       (the clock moved FORWARD across the edge, as a day does), and the outputs must change, and change back at the
 *       other edge;</li>
 *   <li><b>machine</b>: a machine item put down (a vending machine) has its handle pulled by a stand-in player, by a
 *       real right-click, and must hand him something;</li>
 *   <li><b>walk</b>: a stand-in player walks every floor cell of the building, stairs included, and the outputs must
 *       change as he passes and come back once he has gone (a datapack that lights his way, lights that follow him).</li>
 * </ul>
 * The verdict is WORKS when one routine shows it and the wish damaged nothing of his (the strict S1 and S3), DAMAGED
 * when it works and broke something, NOT SHOWN otherwise, with what each routine saw. It runs after the strict grade,
 * because it moves the clock and presses things.
 */
final class WorksGrader {

    private static final Logger LOGGER = LoggerFactory.getLogger("moddingfromamod/works");

    private WorksGrader() {
    }

    /** The cells a routine reads: the building and a margin, or the snapshot's box. */
    record Area(int x0, int y0, int z0, int x1, int y1, int z1, Set<BlockPos> made) {
        Area(int x0, int y0, int z0, int x1, int y1, int z1) {
            this(x0, y0, z0, x1, y1, z1, Set.of());
        }

        static Area of(int[] box, int[] bbox) {
            if (bbox != null) {
                return new Area(bbox[0] - 3, bbox[1] - 2, bbox[2] - 3, bbox[3] + 3, bbox[4] + 3, bbox[5] + 3);
            }
            return new Area(box[0], box[1], box[2], box[3], box[4], box[5]);
        }

        /** The area, and also any block the wish itself placed (a farm by the water in front of him is his wish's). */
        static Area of(int[] box, int[] bbox, Set<BlockPos> made) {
            Area a = of(box, bbox);
            return new Area(a.x0, a.y0, a.z0, a.x1, a.y1, a.z1, made);
        }

        boolean holds(BlockPos p) {
            return has(p) || made.contains(p);
        }

        boolean has(BlockPos p) {
            return p.getX() >= x0 && p.getX() <= x1 && p.getY() >= y0 && p.getY() <= y1 && p.getZ() >= z0
                    && p.getZ() <= z1;
        }
    }

    static JsonObject judge(MinecraftServer server, ServerLevel level, JsonObject spec, int[] box, int[] bbox,
                            Set<BlockPos> changed, List<BlockPos> controls, List<String> controlKinds, String strict,
                            boolean damaged) {
        JsonObject w = new JsonObject();
        JsonArray tried = new JsonArray();
        List<Map.Entry<String, Integer>> wanted = new ArrayList<>();
        if (spec.has("outputs")) {
            for (JsonElement e : spec.getAsJsonArray("outputs")) {
                JsonObject o = e.getAsJsonObject();
                wanted.add(new AbstractMap.SimpleEntry<>(o.get("kind").getAsString(),
                        o.has("min") ? o.get("min").getAsInt() : 1));
            }
        }
        Set<String> kinds = CauseEffect.kinds(wanted.stream().map(Map.Entry::getKey).toList());
        Area area = Area.of(box, bbox, changed);
        String by = null, evidence = null;
        if ("PASS".equals(strict)) {
            by = "strict";
            evidence = "the strict rubric passed: every added switch moves every wanted output";
        }
        try {
            if (by == null && !controls.isEmpty()) {
                String r = press(server, level, area, kinds, wanted, controls, controlKinds);
                tried.add("press: " + r);
                if (r.startsWith("works")) {
                    by = "press";
                    evidence = r;
                }
            }
            if (by == null) {
                String r = sorts(server, level, area);
                if (r != null) {
                    tried.add("sort: " + r);
                    if (r.startsWith("works")) {
                        by = "sort";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = farms(server, level, area);
                if (r != null) {
                    tried.add("farm: " + r);
                    if (r.startsWith("works")) {
                        by = "farm";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = plays(server, level, area);
                if (r != null) {
                    tried.add("play: " + r);
                    if (r.startsWith("works")) {
                        by = "play";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = near(server, level, area, kinds, wanted);
                if (r != null) {
                    tried.add("near: " + r);
                    if (r.startsWith("works")) {
                        by = "near";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = rules(server, level, area, kinds, wanted);
                if (r != null) {
                    tried.add("rule: " + r);
                    if (r.startsWith("works")) {
                        by = "rule";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = machine(server, level, area, spec);
                if (r != null) {
                    tried.add("machine: " + r);
                    if (r.startsWith("works")) {
                        by = "machine";
                        evidence = r;
                    }
                }
            }
            if (by == null) {
                String r = held(server, level, area, spec);
                if (r != null) {
                    tried.add("held: " + r);
                    if (r.startsWith("works")) {
                        by = "held";
                        evidence = r;
                    }
                }
            }
            // no building: he walks round what the wish changed (a cave he dug, a hillside)
            int[] walkBox = bbox != null ? bbox : around(changed, box);
            if (by == null && walkBox != null && !kinds.isEmpty()) {
                Area wa = bbox != null ? area : Area.of(box, walkBox);
                String r = walk(server, level, wa, walkBox, kinds, wanted);
                tried.add("walk: " + r);
                if (r.startsWith("works")) {
                    by = "walk";
                    evidence = r;
                }
            }
        } catch (RuntimeException e) {
            LOGGER.warn("works grading failed", e);
            tried.add("the grader failed: " + e);
        }
        w.addProperty("verdict", by == null ? "NOT SHOWN" : damaged ? "DAMAGED" : "WORKS");
        if (by != null) {
            w.addProperty("by", by);
            w.addProperty("evidence", evidence);
        }
        if (damaged) {
            tried.add("it damaged his things (see the strict S1/S3)");
        }
        w.add("tried", tried);
        return w;
    }

    // ── reading cells ────────────────────────────────────────────────────────────────────────────

    static CauseEffect.Cell cell(ServerLevel level, BlockPos p) {
        BlockState s = level.getBlockState(p);
        Map<String, String> props = new TreeMap<>();
        for (Property<?> pr : s.getProperties()) {
            props.put(pr.getName(), name(s, pr));
        }
        return new CauseEffect.Cell(BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString(), props,
                s.getLightEmission(level, p));
    }

    private static <T extends Comparable<T>> String name(BlockState s, Property<T> p) {
        return p.getName(s.getValue(p));
    }

    static Map<BlockPos, CauseEffect.Cell> read(MinecraftServer server, ServerLevel level, Area a) {
        return AgentBridge.onServer(() -> {
            Map<BlockPos, CauseEffect.Cell> m = new HashMap<>();
            BlockPos.MutableBlockPos q = new BlockPos.MutableBlockPos();
            for (int x = a.x0(); x <= a.x1(); x++) {
                for (int y = a.y0(); y <= a.y1(); y++) {
                    for (int z = a.z0(); z <= a.z1(); z++) {
                        q.set(x, y, z);
                        BlockState s = level.getBlockState(q);
                        if (s.isAir()) {
                            continue;                // air is the default: a cell missing reads as air
                        }
                        m.put(q.immutable(), cell(level, q));
                    }
                }
            }
            return m;
        }, 30_000L);
    }

    private static final CauseEffect.Cell AIR = new CauseEffect.Cell("minecraft:air", Map.of(), 0);

    /** The wished-for changes between two readings: cell → the kind it counts as. */
    static Map<BlockPos, String> changes(Set<String> kinds, Map<BlockPos, CauseEffect.Cell> was,
                                         Map<BlockPos, CauseEffect.Cell> now) {
        Map<BlockPos, String> out = new LinkedHashMap<>();
        Set<BlockPos> all = new java.util.HashSet<>(was.keySet());
        all.addAll(now.keySet());
        for (BlockPos p : all) {
            String k = CauseEffect.counts(kinds, was.getOrDefault(p, AIR), now.getOrDefault(p, AIR));
            if (k != null) {
                out.put(p, k);
            }
        }
        return out;
    }

    static Map<String, Integer> tally(Map<BlockPos, String> ch) {
        Map<String, Integer> t = new TreeMap<>();
        ch.values().forEach(k -> t.merge(k, 1, Integer::sum));
        return t;
    }

    /** Of the cells that changed, how many are back as they were. */
    static int restored(Map<BlockPos, String> ch, Map<BlockPos, CauseEffect.Cell> rest,
                        Map<BlockPos, CauseEffect.Cell> after) {
        int n = 0;
        for (BlockPos p : ch.keySet()) {
            if (rest.getOrDefault(p, AIR).equals(after.getOrDefault(p, AIR))) {
                n++;
            }
        }
        return n;
    }

    static String verdictOf(String what, List<Map.Entry<String, Integer>> wanted, Map<BlockPos, String> ch,
                            int back) {
        String shortOf = CauseEffect.enough(wanted, tally(ch));
        String seen = what + ": " + tally(ch) + " changed, " + back + " of " + ch.size() + " came back";
        if (shortOf != null) {
            return "not enough (" + shortOf + "); " + seen;
        }
        return "works; " + seen + (back < ch.size() ? " (one way)" : "");
    }

    // ── press: his switches ─────────────────────────────────────────────────────────────────────

    static String press(MinecraftServer server, ServerLevel level, Area area, Set<String> kinds,
                        List<Map.Entry<String, Integer>> wanted, List<BlockPos> controls, List<String> controlKinds) {
        Map<BlockPos, String> all = new LinkedHashMap<>();
        int backAll = 0;
        StringBuilder each = new StringBuilder();
        for (int i = 0; i < controls.size(); i++) {
            BlockPos at = controls.get(i);
            Control c = new Control(controlKinds.get(i), LevelView.rs(at), List.of(), null, 0, false);
            Map<BlockPos, CauseEffect.Cell> rest = read(server, level, area);
            AgentBridge.onServer(() -> MechanismWorld.use(level, c, true), 10_000L);
            Map<BlockPos, String> ch = Map.of();
            for (int t = 0; t < 60; t += 4) {
                RubricGrader.waitTicks(server, 4);
                Map<BlockPos, String> now = changes(kinds, rest, read(server, level, area));
                if (now.size() > ch.size()) {
                    ch = now;
                }
            }
            AgentBridge.onServer(() -> MechanismWorld.use(level, c, false), 10_000L);
            RubricGrader.waitTicks(server, 80);
            Map<BlockPos, CauseEffect.Cell> after = read(server, level, area);
            int back = restored(ch, rest, after);
            if (!ch.isEmpty() && back < ch.size()) {
                // a toggle: pressed again, it goes back
                AgentBridge.onServer(() -> MechanismWorld.use(level, c, true), 10_000L);
                RubricGrader.waitTicks(server, 6);
                AgentBridge.onServer(() -> MechanismWorld.use(level, c, false), 10_000L);
                RubricGrader.waitTicks(server, 80);
                back = Math.max(back, restored(ch, rest, read(server, level, area)));
            }
            each.append(" ").append(controlKinds.get(i)).append(" at ").append(at.toShortString()).append(" moved ")
                    .append(tally(ch)).append(";");
            all.putAll(ch);
            backAll += back;
        }
        return verdictOf("pressing each switch" + each, wanted, all, backAll);
    }

    // ── sort: he puts things in a sorter ──────────────────────────────────────────────────────────

    /**
     * Each sorter in the area gets what he would put in it: some of each kind it sorts and something of none; each must
     * end up in its own chest (as its frame shows now), then everything is taken back out. Null when there is none.
     */
    static String sorts(MinecraftServer server, ServerLevel level, Area area) {
        List<JsonObject> ss = AgentBridge.onServer(() -> {
            List<JsonObject> out = new ArrayList<>();
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                for (JsonElement l : e.logic()) {
                    if (SorterRun.is(l.getAsJsonObject())
                            && area.holds(MechanismLogic.pos(l.getAsJsonObject().getAsJsonObject("sorter").get("in")))) {
                        out.add(l.getAsJsonObject().getAsJsonObject("sorter"));
                    }
                }
            }
            return out;
        }, 10_000L);
        if (ss.isEmpty()) {
            return null;
        }
        StringBuilder said = new StringBuilder();
        for (JsonObject s : ss) {
            BlockPos in = MechanismLogic.pos(s.get("in"));
            List<String> kinds = new ArrayList<>();
            s.getAsJsonArray("items").forEach(x -> kinds.add(x.getAsString()));
            String other = java.util.stream.Stream.of("minecraft:stick", "minecraft:cobblestone", "minecraft:feather")
                    .filter(x -> !kinds.contains(x)).findFirst().orElseThrow();
            List<String> all = new ArrayList<>(kinds);
            all.add(other);
            AgentBridge.onServer(() -> {
                if (level.getBlockEntity(in) instanceof net.minecraft.world.Container c) {
                    for (String id : all) {
                        net.minecraft.world.level.block.entity.HopperBlockEntity.addItem(null, c, new ItemStack(
                                BuiltInRegistries.ITEM.getValue(net.minecraft.resources.ResourceLocation.parse(id)), 3),
                                null);
                    }
                }
                return null;
            }, 10_000L);
            RubricGrader.waitTicks(server, 20 + 10 * all.size());
            String wrong = AgentBridge.onServer(() -> {
                for (String id : all) {
                    BlockPos to = SorterRun.target(level, s, id);
                    int n = 0;
                    if (level.getBlockEntity(to) instanceof net.minecraft.world.Container c) {
                        for (int i = 0; i < c.getContainerSize(); i++) {
                            ItemStack st = c.getItem(i);
                            if (!st.isEmpty() && BuiltInRegistries.ITEM.getKey(st.getItem()).toString().equals(id)) {
                                n += st.getCount();
                            }
                        }
                    }
                    if (n < 3) {
                        return id + " did not reach " + (to.equals(MechanismLogic.pos(s.get("rest")))
                                ? "the everything-else chest" : "its chest at " + to.toShortString());
                    }
                }
                // the grader's things come back out
                for (JsonElement c : s.getAsJsonArray("chests")) {
                    if (level.getBlockEntity(MechanismLogic.pos(c)) instanceof net.minecraft.world.Container box) {
                        box.clearContent();
                    }
                }
                for (BlockPos p : List.of(in, MechanismLogic.pos(s.get("rest")))) {
                    if (level.getBlockEntity(p) instanceof net.minecraft.world.Container box) {
                        box.clearContent();
                    }
                }
                return null;
            }, 10_000L);
            if (wrong != null) {
                return "not sorted: " + wrong;
            }
            said.append(" ").append(String.join(", ", all)).append(" each reached its own chest;");
        }
        return "works: putting things in the sorter:" + said;
    }

    // ── farm: its crops grow ripe ─────────────────────────────────────────────────────────────────

    /**
     * Each farm in the area has up to three of its plants made ripe (standing in for time); one with a lever must hold
     * them until its lever is pulled, as he would. They must be cut into its chest, a crop replanted. Null when there is
     * no farm.
     */
    static String plays(MinecraftServer server, ServerLevel level, Area area) {
        record Song(String id, Map<BlockPos, Integer> blocks, BlockPos control, int notes, int ticks, boolean loop,
                    BlockPos near) {
        }
        List<Song> songs = AgentBridge.onServer(() -> {
            List<Song> out = new ArrayList<>();
            var sb = server.getScoreboard();
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                if (!MechanismDrive.SONG.equals(e.kind()) || e.controls().isEmpty()) {
                    continue;
                }
                Map<BlockPos, Integer> blocks = new LinkedHashMap<>();
                boolean here = false;
                for (MechanismWorld.Placed p : e.journal()) {
                    BlockState s = level.getBlockState(p.pos());
                    if (s.is(net.minecraft.world.level.block.Blocks.NOTE_BLOCK)) {
                        blocks.put(p.pos(), s.getValue(net.minecraft.world.level.block.state.properties
                                .BlockStateProperties.NOTE));
                    }
                    here |= area.holds(p.pos());
                }
                if (!here || blocks.isEmpty()) {
                    continue;
                }
                int notes = 0, ticks = 0;
                boolean loop = false;
                String tag = RedstoneScript.mechTag(e.id());
                for (var en : level.getAllEntities()) {
                    if (en instanceof net.minecraft.world.entity.Marker m && m.getTags().contains(tag)) {
                        if (m.getTags().contains(RedstoneScript.NOTE)) {
                            notes++;
                        }
                        var lo = sb.getObjective(RedstoneScript.LEN);
                        var to = sb.getObjective(RedstoneScript.TEMPO);
                        loop |= m.getTags().contains(RedstoneScript.LOOP);
                        if (m.getTags().contains(RedstoneScript.SONG) && lo != null && to != null) {
                            var l = sb.getPlayerScoreInfo(m, lo);
                            var t = sb.getPlayerScoreInfo(m, to);
                            ticks = l == null || t == null ? 0 : l.value() * t.value();
                        }
                    }
                }
                // a "player near" rule with no names: anyone walking up to its sensor starts it
                BlockPos near = null;
                for (JsonElement l : e.logic()) {
                    JsonObject o = l.getAsJsonObject();
                    JsonObject rule = o.getAsJsonObject("rule");
                    if (rule != null && rule.has("kind") && rule.get("kind").getAsString().equals("player_near")
                            && (!rule.has("who") || rule.get("who").isJsonArray() && rule.getAsJsonArray("who").isEmpty())
                            && (o.has("sensor") || o.has("cell"))) {
                        near = MechanismLogic.pos(o.has("sensor") ? o.get("sensor") : o.get("cell"));
                    }
                }
                out.add(new Song(e.id(), blocks, e.controls().get(0), notes, ticks, loop, near));
            }
            return out;
        }, 10_000L);
        if (songs.isEmpty()) {
            return null;
        }
        StringBuilder said = new StringBuilder();
        boolean all = true;
        for (Song s : songs) {
            Control c = AgentBridge.onServer(() -> {
                BlockState st = level.getBlockState(s.control());
                String kind = st.getBlock() instanceof LeverBlock ? "lever"
                        : st.is(net.minecraft.tags.BlockTags.BUTTONS) ? "button"
                        : st.is(net.minecraft.tags.BlockTags.PRESSURE_PLATES) ? "pressure_plate" : null;
                return kind == null ? null : new Control(kind, LevelView.rs(s.control()), List.of(), null, 0, false);
            }, 10_000L);
            if (c == null && s.near() != null) {
                // a stand-in walks up to its sensor and stays; then he goes, and a looping song must stop
                String tag = RedstoneScript.mechTag(s.id());
                for (int waited = 0; waited < s.ticks() + 100 && AgentBridge.onServer(() -> playing(level, tag),
                        10_000L); waited += 10) {
                    RubricGrader.waitTicks(server, 10);
                }
                ServerPlayer[] kid = new ServerPlayer[1];
                SongWatch.Heard h = SongWatch.listen(level, s.blocks(), s.ticks() + 80, s.loop() ? 0 : 40,
                        () -> kid[0] = StandIns.get().place(level, s.near(), "works-grader"));
                if (kid[0] == null) {
                    said.append(" its switch is a player walking up, and no stand-in player in this build;");
                    all = false;
                    continue;
                }
                AgentBridge.onServer(() -> {
                    StandIns.get().remove(kid[0]);
                    return null;
                }, 10_000L);
                RubricGrader.waitTicks(server, 20);
                boolean every = h.pitches().containsAll(s.blocks().values());
                boolean most = h.notes() >= Math.ceil(s.notes() * 0.95);
                all &= every && most;
                said.append(" a player walking up to ").append(s.near().toShortString()).append(": heard ")
                        .append(h.notes()).append(" of its ").append(s.notes()).append(" notes;");
                if (s.loop()) {
                    SongWatch.Heard after = SongWatch.listen(level, s.blocks(), 60, 0, () -> { });
                    boolean stopped = after.notes() == 0;
                    all &= stopped;
                    said.append(stopped ? " it loops, and stopped when he left;"
                            : " it loops, and played on after he left (" + after.notes() + " notes);");
                }
                continue;
            }
            if (c == null) {
                // its switch is a rule (a player near, a time of day): nothing here to press
                said.append(" its switch at ").append(s.control().toShortString())
                        .append(" is a rule, untested here;");
                all = false;
                continue;
            }
            // a tune already playing ignores a press (an earlier routine may have started it): wait for its end
            String tag = RedstoneScript.mechTag(s.id());
            for (int waited = 0; waited < s.ticks() + 100 && AgentBridge.onServer(() -> playing(level, tag), 10_000L);
                 waited += 10) {
                RubricGrader.waitTicks(server, 10);
            }
            SongWatch.Heard h = SongWatch.listen(level, s.blocks(), s.ticks() + 80, 40,
                    () -> MechanismWorld.use(level, c, true));
            AgentBridge.onServer(() -> MechanismWorld.use(level, c, false), 10_000L);
            RubricGrader.waitTicks(server, 20);
            boolean every = h.pitches().containsAll(s.blocks().values());
            boolean most = h.notes() >= Math.ceil(s.notes() * 0.95);
            all &= every && most;
            if (s.loop()) {
                // a looping song stops when its switch goes off: a lever is down now; a button is pressed again
                if (c.kind().equals("button")) {
                    AgentBridge.onServer(() -> MechanismWorld.use(level, c, true), 10_000L);
                }
                RubricGrader.waitTicks(server, 10);
                SongWatch.Heard after = SongWatch.listen(level, s.blocks(), 60, 0, () -> { });
                boolean stopped = after.notes() == 0;
                all &= stopped;
                said.append(stopped ? " it loops, and stopped when switched off;"
                        : " it loops, and played on after it was switched off (" + after.notes() + " notes);");
            }
            said.append(" ").append(c.kind()).append(" at ").append(s.control().toShortString()).append(": heard ")
                    .append(h.notes()).append(" of its ").append(s.notes()).append(" notes, ")
                    .append(h.pitches().size()).append(" of its ").append(s.blocks().size()).append(" note blocks (listened ").append(h.ticks()).append(" of ").append(s.ticks() + 80)
                    .append(" ticks, first note at ").append(h.firstTick()).append(");");
        }
        return (all ? "works: the song played when its switch was used:" : "not enough: the song did not play through:")
                + said;
    }

    /** Whether the song tagged {@code tag} is playing (its marker's time is not -1). Server thread. */
    static boolean playing(ServerLevel level, String tag) {
        var sb = level.getServer().getScoreboard();
        var t = sb.getObjective(RedstoneScript.T);
        if (t == null) {
            return false;
        }
        for (var en : level.getAllEntities()) {
            if (en instanceof net.minecraft.world.entity.Marker m && m.getTags().contains(tag)
                    && m.getTags().contains(RedstoneScript.SONG)) {
                var v = sb.getPlayerScoreInfo(m, t);
                return v != null && v.value() >= 0;
            }
        }
        return false;
    }

    static String farms(MinecraftServer server, ServerLevel level, Area area) {
        List<JsonObject> fs = AgentBridge.onServer(() -> {
            List<JsonObject> out = new ArrayList<>();
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                for (JsonElement l : e.logic()) {
                    if (FarmRun.is(l.getAsJsonObject())
                            && area.holds(MechanismLogic.pos(l.getAsJsonObject().getAsJsonObject("farm").get("chest")))) {
                        out.add(l.getAsJsonObject().getAsJsonObject("farm"));
                    }
                }
            }
            return out;
        }, 10_000L);
        if (fs.isEmpty()) {
            return null;
        }
        StringBuilder said = new StringBuilder();
        for (JsonObject f : fs) {
            Farm.Crop crop = Farm.Crop.valueOf(f.get("crop").getAsString());
            BlockPos chest = MechanismLogic.pos(f.get("chest"));
            List<BlockPos> ripe = new ArrayList<>();
            for (int i = 0; i < Math.min(3, f.getAsJsonArray("plants").size()); i++) {
                ripe.add(MechanismLogic.pos(f.getAsJsonArray("plants").get(i)));
            }
            java.util.function.Supplier<Integer> inChest = () -> AgentBridge.onServer(() -> {
                int n = 0;
                if (level.getBlockEntity(chest) instanceof net.minecraft.world.Container c) {
                    for (int i = 0; i < c.getContainerSize(); i++) {
                        n += c.getItem(i).getCount();
                    }
                }
                return n;
            }, 10_000L);
            int before = inChest.get();
            AgentBridge.onServer(() -> {
                ripe.forEach(p -> FarmRun.ripen(level, p, crop));
                return null;
            }, 10_000L);
            RubricGrader.waitTicks(server, 30);
            if (f.has("lever")) {
                if (inChest.get() != before) {
                    return "not as wished: the farm harvested with its lever off";
                }
                RubricGrader.pressReset(server, level, MechanismLogic.pos(f.get("lever")));
            }
            RubricGrader.waitTicks(server, 20);
            int got = inChest.get() - before;
            boolean cut = AgentBridge.onServer(() -> ripe.stream().noneMatch(p -> {
                var st = level.getBlockState(p);
                return switch (crop.way) {
                    case CROP -> st.getBlock() instanceof net.minecraft.world.level.block.CropBlock cb && cb.isMaxAge(st);
                    case STALK -> level.getBlockState(p.above()).getBlock() == st.getBlock() && !st.isAir();
                    case GOURD -> java.util.Arrays.stream(new net.minecraft.core.Direction[] {
                            net.minecraft.core.Direction.NORTH, net.minecraft.core.Direction.SOUTH,
                            net.minecraft.core.Direction.EAST, net.minecraft.core.Direction.WEST})
                            .anyMatch(d -> level.getBlockState(p.relative(d)).is(crop == Farm.Crop.MELON
                                    ? net.minecraft.world.level.block.Blocks.MELON
                                    : net.minecraft.world.level.block.Blocks.PUMPKIN));
                };
            }), 10_000L);
            if (!cut || got <= 0) {
                return "not harvested: " + ripe.size() + " ripe " + crop.plain() + (cut ? " were cut but nothing reached the "
                        + "chest" : " were not cut");
            }
            // the grader's harvest comes back out
            AgentBridge.onServer(() -> {
                if (level.getBlockEntity(chest) instanceof net.minecraft.world.Container c) {
                    c.clearContent();
                }
                return null;
            }, 10_000L);
            said.append(" ").append(ripe.size()).append(" ripe ").append(crop.plain()).append(" cut into its chest")
                    .append(f.has("lever") ? " when its lever was pulled" : " by itself").append(";");
        }
        return "works: the farm's crops grew ripe:" + said;
    }

    // ── near: the mob he named comes up ────────────────────────────────────────────────────────

    /**
     * Each "mob near" rule a mechanism carries gets its mob, standing still at the sensor: the outputs must change, and
     * change back when it has gone (an alarm's after its reset is pressed, as he would). Null when there is none.
     */
    static String near(MinecraftServer server, ServerLevel level, Area area, Set<String> kinds,
                       List<Map.Entry<String, Integer>> wanted) {
        record Rule(JsonObject rule, BlockPos sensor, BlockPos reset) {
        }
        List<Rule> rs = AgentBridge.onServer(() -> {
            List<Rule> out = new ArrayList<>();
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                BlockPos reset = MechanismDrive.ALARM.equals(e.kind()) && !e.controls().isEmpty()
                        ? e.controls().get(e.controls().size() - 1) : null;
                for (JsonElement l : e.logic()) {
                    JsonObject o = l.getAsJsonObject();
                    JsonObject r = o.getAsJsonObject("rule");
                    if (r != null && r.has("kind") && r.get("kind").getAsString().equals("mob_near") && o.has("sensor")) {
                        out.add(new Rule(r, MechanismLogic.pos(o.get("sensor")), reset));
                    }
                }
            }
            return out;
        }, 10_000L);
        if (rs.isEmpty()) {
            return null;
        }
        Map<BlockPos, String> all = new LinkedHashMap<>();
        int backAll = 0;
        for (Rule r : rs) {
            Map<BlockPos, CauseEffect.Cell> rest = read(server, level, area);
            AgentBridge.onServer(() -> RubricGrader.nearMob(level, r.rule(), r.sensor()), 10_000L);
            Map<BlockPos, String> ch = Map.of();
            for (int t = 0; t < 80; t += 4) {
                RubricGrader.waitTicks(server, 4);
                Map<BlockPos, String> now = changes(kinds, rest, read(server, level, area));
                if (now.size() > ch.size()) {
                    ch = now;
                }
            }
            AgentBridge.onServer(() -> {
                level.getEntities().getAll().forEach(e -> {
                    if (e.getTags().contains(RubricGrader.GRADER_MOB)) {
                        e.discard();
                    }
                });
                return null;
            }, 10_000L);
            RubricGrader.waitTicks(server, 40);
            if (r.reset() != null) {
                RubricGrader.pressReset(server, level, r.reset());
            }
            RubricGrader.waitTicks(server, 60);
            all.putAll(ch);
            backAll += restored(ch, rest, read(server, level, area));
        }
        return verdictOf("a mob it waits for coming up to it, then going", wanted, all, backAll);
    }

    // ── rule: the clock ────────────────────────────────────────────────────────────────────────

    static String rules(MinecraftServer server, ServerLevel level, Area area, Set<String> kinds,
                        List<Map.Entry<String, Integer>> wanted) {
        List<WorldRule> rs = AgentBridge.onServer(() -> new ArrayList<>(WorldRules.all(server)), 10_000L);
        boolean sunset = rs.stream().anyMatch(r -> r.when() == WorldRule.When.SUNSET);
        boolean sunrise = rs.stream().anyMatch(r -> r.when() == WorldRule.When.SUNRISE);
        int every = rs.stream().filter(r -> r.when() == WorldRule.When.EVERY).mapToInt(WorldRule::seconds).min()
                .orElse(0);
        if (!sunset && !sunrise && every <= 0) {
            return rs.isEmpty() ? null : "the world's rules (" + rs.stream().map(r -> r.when().id).toList()
                    + ") have no moment this grader can give";
        }
        if (sunset || sunrise) {
            long first = sunset ? 12_000L : 0L, second = sunset ? 0L : 12_000L;
            cross(server, level, second);           // start on the other side of the day
            Map<BlockPos, CauseEffect.Cell> rest = read(server, level, area);
            cross(server, level, first);
            Map<BlockPos, String> ch = changes(kinds, rest, read(server, level, area));
            cross(server, level, second);
            int back = restored(ch, rest, read(server, level, area));
            return verdictOf("the sun " + (sunset ? "going down, then coming up" : "coming up, then going down"),
                    wanted, ch, back);
        }
        Map<BlockPos, CauseEffect.Cell> rest = read(server, level, area);
        RubricGrader.waitTicks(server, Math.min(every, 120) * 20 + 40);
        Map<BlockPos, String> ch = changes(kinds, rest, read(server, level, area));
        return verdictOf("waiting " + every + " s for its timer", wanted, ch, ch.size());
    }

    /** Moves the day clock FORWARD across {@code mark} (a time of day), as a day does, and lets the rules see it. */
    static void cross(MinecraftServer server, ServerLevel level, long mark) {
        AgentBridge.onServer(() -> {
            long t = level.getDayTime();
            long to = Math.floorDiv(t - (mark - 40), 24_000L) * 24_000L + (mark - 40);
            if (to <= t) {
                to += 24_000L;
            }
            level.setDayTime(to);
            return null;
        }, 10_000L);
        RubricGrader.waitTicks(server, 5);
        AgentBridge.onServer(() -> {
            level.setDayTime(level.getDayTime() + 80);
            return null;
        }, 10_000L);
        RubricGrader.waitTicks(server, 60);
    }

    // ── machine: pull the handle ────────────────────────────────────────────────────────────────

    static String machine(MinecraftServer server, ServerLevel level, Area area, JsonObject spec) {
        List<BlockPos> handles = AgentBridge.onServer(() -> {
            List<BlockPos> hs = new ArrayList<>();
            AABB box = new AABB(area.x0(), area.y0(), area.z0(), area.x1() + 1, area.y1() + 1, area.z1() + 1);
            for (ArmorStand s : level.getEntitiesOfClass(ArmorStand.class, box,
                    a -> a.getTags().stream().anyMatch(t -> t.endsWith("_built")))) {
                BlockPos base = s.blockPosition();
                for (Direction d : Direction.Plane.HORIZONTAL) {
                    BlockPos h = base.above().relative(d);
                    if (level.getBlockState(h).getBlock() instanceof LeverBlock
                            && level.getBlockState(h.above()).getBlock()
                            instanceof net.minecraft.world.level.block.WallSignBlock) {
                        hs.add(h);
                    }
                }
            }
            return hs;
        }, 10_000L);
        if (handles.isEmpty()) {
            return null;
        }
        StringBuilder out = new StringBuilder();
        boolean any = false;
        String want = spec.has("items") ? spec.get("items").getAsString() : null;
        for (BlockPos h : handles) {
            BlockState lever = AgentBridge.onServer(() -> level.getBlockState(h), 10_000L);
            Direction front = lever.getValue(LeverBlock.FACING);
            ServerPlayer kid = AgentBridge.onServer(() -> StandIns.get().place(level, h.relative(front).below(),
                    "works-grader"), 30_000L);
            if (kid == null) {
                return "a machine's handle at " + h.toShortString() + ", and no stand-in player in this build to pull it";
            }
            try {
                RubricGrader.waitTicks(server, 20);        // what joining gives him (the watch) arrives first
                Map<String, Integer> had = AgentBridge.onServer(() -> bag(kid), 10_000L);
                AgentBridge.onServer(() -> {
                    kid.gameMode.useItemOn(kid, level, ItemStack.EMPTY, InteractionHand.MAIN_HAND,
                            new BlockHitResult(Vec3.atCenterOf(h), front, h, false));
                    return null;
                }, 10_000L);
                RubricGrader.waitTicks(server, 20);
                List<String> got = AgentBridge.onServer(() -> {
                    List<String> g = new ArrayList<>();
                    bag(kid).forEach((k, n) -> {
                        if (n > had.getOrDefault(k, 0)) {
                            g.add((n - had.getOrDefault(k, 0)) + " " + k);
                        }
                    });
                    // the handle back as it was
                    BlockState now = level.getBlockState(h);
                    if (now.getBlock() instanceof LeverBlock lb && now.getValue(LeverBlock.POWERED)) {
                        lb.pull(now, level, h, null);
                    }
                    return g;
                }, 10_000L);
                boolean ok = !got.isEmpty() && (want == null || got.stream().anyMatch(g -> g.contains(want)));
                any |= ok;
                out.append(" pulling the handle at ").append(h.toShortString()).append(" gave ")
                        .append(got.isEmpty() ? "nothing" : got).append(";");
            } finally {
                AgentBridge.onServer(() -> {
                    StandIns.get().remove(kid);
                    return null;
                }, 10_000L);
            }
        }
        return (any ? "works;" : "gave nothing;") + out;
    }

    /** The bounds of what the wish changed, with room to walk round it, inside the snapshot's box; null if nothing. */
    static int[] around(Set<BlockPos> changed, int[] box) {
        if (changed == null || changed.isEmpty()) {
            return null;
        }
        int[] b = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE,
                Integer.MIN_VALUE};
        for (BlockPos p : changed) {
            b[0] = Math.min(b[0], p.getX());
            b[1] = Math.min(b[1], p.getY());
            b[2] = Math.min(b[2], p.getZ());
            b[3] = Math.max(b[3], p.getX());
            b[4] = Math.max(b[4], p.getY());
            b[5] = Math.max(b[5], p.getZ());
        }
        int[] pad = {-4, -2, -4, 4, 2, 4};
        for (int i = 0; i < 6; i++) {
            b[i] = i < 3 ? Math.max(box[i], b[i] + pad[i]) : Math.min(box[i], b[i] + pad[i]);
        }
        return b;
    }

    // ── held: a thing he carries and uses ───────────────────────────────────────────────────────

    /**
     * Every item the wish made ({@code wishes/memory/<id>.json} of kind item, which the world's starters never have) is
     * given to a stand-in by its own {@code give} function, held, and used as he would: a press of use, held for a
     * second and a half (a bow or crossbow charging), let go, and pressed again (a loaded crossbow fires). What it
     * shoots is counted.
     */
    static String held(MinecraftServer server, ServerLevel level, Area area, JsonObject spec) {
        java.nio.file.Path mem = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT)
                .resolve("wishes").resolve("memory");
        List<String> ids = new ArrayList<>();
        if (java.nio.file.Files.isDirectory(mem)) {
            try (var files = java.nio.file.Files.list(mem)) {
                for (java.nio.file.Path f : files.filter(x -> x.toString().endsWith(".json")).sorted().toList()) {
                    try {
                        JsonObject o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(f))
                                .getAsJsonObject();
                        if (o.has("kind") && "item".equals(o.get("kind").getAsString())) {
                            ids.add(f.getFileName().toString().replaceFirst("\\.json$", ""));
                        }
                    } catch (Exception ignored) {
                        // a memory this grader cannot read is no item of the wish's
                    }
                }
            } catch (java.io.IOException e) {
                return "could not read the wish's items: " + e.getMessage();
            }
        }
        if (ids.isEmpty()) {
            return null;
        }
        String want = spec.has("items") ? spec.get("items").getAsString() : null;
        String wantShot = want == null ? null : want.substring(want.indexOf(':') + 1);
        BlockPos stand = new BlockPos((area.x0() + area.x1()) / 2, area.y1() + 1, (area.z0() + area.z1()) / 2);
        StringBuilder out = new StringBuilder();
        boolean any = false;
        for (String id : ids) {
            ServerPlayer kid = AgentBridge.onServer(() -> {
                ServerPlayer p = StandIns.get().place(level, stand, "works-grader");
                if (p != null) {
                    p.getAbilities().mayfly = true;
                    p.getAbilities().flying = true;          // standing in the air above it, out of everything's way
                }
                return p;
            }, 30_000L);
            if (kid == null) {
                return "the wish made " + ids + ", and no stand-in player in this build to use them";
            }
            try {
                RubricGrader.waitTicks(server, 20);
                AgentBridge.onServer(() -> {
                    server.getCommands().performPrefixedCommand(kid.createCommandSourceStack().withPermission(2)
                            .withSuppressedOutput(), "function " + id + ":give");
                    return null;
                }, 10_000L);
                RubricGrader.waitTicks(server, 5);
                ItemStack got = AgentBridge.onServer(() -> select(kid, id), 10_000L);
                if (got.isEmpty()) {
                    out.append(" ").append(id).append(": its give handed him nothing;");
                    continue;
                }
                Set<java.util.UUID> before = AgentBridge.onServer(() -> shots(level, kid).keySet(), 10_000L);
                Map<java.util.UUID, String> fired = new LinkedHashMap<>();
                for (int press = 0; press < 3; press++) {
                    AgentBridge.onServer(() -> {
                        select(kid, id);                 // what joining hands him (the watch) must not take its place
                        return kid.gameMode.useItem(kid, level, kid.getMainHandItem(), InteractionHand.MAIN_HAND);
                    }, 10_000L);
                    RubricGrader.waitTicks(server, 1);          // a shot is counted while it is still in the air
                    AgentBridge.onServer(() -> shots(level, kid), 10_000L).forEach((u, k) -> {
                        if (!before.contains(u)) {
                            fired.put(u, k);
                        }
                    });
                    for (int t = 0; t < 30; t++) {
                        AgentBridge.onServer(() -> {
                            kid.doTick();
                            return null;
                        }, 10_000L);
                        RubricGrader.waitTicks(server, 1);
                    }
                    AgentBridge.onServer(() -> {
                        if (kid.isUsingItem()) {
                            kid.releaseUsingItem();
                        }
                        return null;
                    }, 10_000L);
                    RubricGrader.waitTicks(server, 3);
                    AgentBridge.onServer(() -> shots(level, kid), 10_000L).forEach((u, k) -> {
                        if (!before.contains(u)) {
                            fired.put(u, k);
                        }
                    });
                }
                Map<String, Integer> kinds = new TreeMap<>();
                fired.values().forEach(k -> kinds.merge(k, 1, Integer::sum));
                boolean ok = !fired.isEmpty() && (wantShot == null || kinds.keySet().stream().anyMatch(
                        k -> k.endsWith(wantShot)));
                any |= ok;
                out.append(" using ").append(got.getHoverName().getString()).append(" (").append(
                        BuiltInRegistries.ITEM.getKey(got.getItem())).append(") three times shot ")
                        .append(kinds.isEmpty() ? "nothing" : kinds).append(";");
            } finally {
                AgentBridge.onServer(() -> {
                    StandIns.get().remove(kid);
                    return null;
                }, 10_000L);
            }
        }
        return (any ? "works;" : "it did not shoot what was asked;") + out;
    }

    /**
     * Puts the wish's own item {@code id} (its {@code WishItem} tag) in his hand, in hotbar slot 4 (slot 0 is where the
     * watch is pinned, and the pin puts it back); empty when he has none.
     */
    private static final int HAND = 4;

    static ItemStack select(ServerPlayer kid, String id) {
        var inv = kid.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            var cd = st.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            if (!st.isEmpty() && cd != null && id.equals(cd.copyTag().getStringOr("WishItem", ""))) {
                if (i != HAND) {
                    ItemStack there = inv.getItem(HAND);
                    inv.setItem(HAND, st);
                    inv.setItem(i, there);
                }
                inv.setSelectedSlot(HAND);
                return inv.getItem(HAND);
            }
        }
        return ItemStack.EMPTY;
    }

    /** Projectiles round the stand-in, by id and kind. */
    static Map<java.util.UUID, String> shots(ServerLevel level, ServerPlayer kid) {
        Map<java.util.UUID, String> m = new HashMap<>();
        for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.projectile.Projectile.class,
                kid.getBoundingBox().inflate(48))) {
            m.put(e.getUUID(), BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).toString());
        }
        return m;
    }

    /** What he carries: "name (item id)" → how many. */
    static Map<String, Integer> bag(ServerPlayer kid) {
        Map<String, Integer> m = new TreeMap<>();
        for (int i = 0; i < kid.getInventory().getContainerSize(); i++) {
            ItemStack st = kid.getInventory().getItem(i);
            if (!st.isEmpty()) {
                m.merge(st.getHoverName().getString() + " (" + BuiltInRegistries.ITEM.getKey(st.getItem()) + ")",
                        st.getCount(), Integer::sum);
            }
        }
        return m;
    }

    // ── walk: a player going through his building ───────────────────────────────────────────────

    static String walk(MinecraftServer server, ServerLevel level, Area area, int[] bbox, Set<String> kinds,
                       List<Map.Entry<String, Integer>> wanted) {
        List<BlockPos> floor = AgentBridge.onServer(() -> {
            List<BlockPos> f = new ArrayList<>();
            for (int y = bbox[1]; y <= bbox[4]; y++) {
                for (int x = bbox[0]; x <= bbox[3]; x++) {
                    for (int zz = bbox[2]; zz <= bbox[5]; zz++) {
                        int z = (x - bbox[0]) % 2 == 0 ? zz : bbox[5] - (zz - bbox[2]);   // a snake, as he walks
                        BlockPos p = new BlockPos(x, y, z);
                        if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()
                                && level.getBlockState(p).isCollisionShapeFullBlock(level, p)) {
                            continue;
                        }
                        if (!level.getBlockState(p.above()).getCollisionShape(level, p.above()).isEmpty()) {
                            continue;
                        }
                        if (level.getBlockState(p.below()).getCollisionShape(level, p.below()).isEmpty()
                                && level.getBlockState(p).getCollisionShape(level, p).isEmpty()) {
                            continue;                // nothing to stand on
                        }
                        f.add(p);
                    }
                }
            }
            return f;
        }, 30_000L);
        if (floor.isEmpty()) {
            return "no floor to walk";
        }
        int stride = Math.max(1, floor.size() / 150);
        Map<BlockPos, CauseEffect.Cell> rest = read(server, level, area);
        ServerPlayer kid = AgentBridge.onServer(() -> StandIns.get().place(level, floor.get(0), "works-grader"),
                30_000L);
        if (kid == null) {
            return "no stand-in player in this build to walk it";
        }
        Map<BlockPos, String> seen = new LinkedHashMap<>();
        try {
            for (int i = 0; i < floor.size(); i += stride) {
                BlockPos p = floor.get(i);
                AgentBridge.onServer(() -> {
                    kid.teleportTo(p.getX() + 0.5, p.getY() + 0.1, p.getZ() + 0.5);
                    return null;
                }, 10_000L);
                RubricGrader.waitTicks(server, 4);
                seen.putAll(changes(kinds, rest, read(server, level, area)));
            }
            AgentBridge.onServer(() -> {
                kid.teleportTo(bbox[3] + 40.5, bbox[4] + 2, bbox[5] + 40.5);
                return null;
            }, 10_000L);
            RubricGrader.waitTicks(server, 100);
        } finally {
            AgentBridge.onServer(() -> {
                StandIns.get().remove(kid);
                return null;
            }, 10_000L);
        }
        RubricGrader.waitTicks(server, 20);
        int back = restored(seen, rest, read(server, level, area));
        return verdictOf("a player walking " + (floor.size() + stride - 1) / stride + " floor cells", wanted, seen,
                back);
    }
}
