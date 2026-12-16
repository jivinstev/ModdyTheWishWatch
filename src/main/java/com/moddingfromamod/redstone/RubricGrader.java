package com.moddingfromamod.redstone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.agent.AgentBridge;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * <b>The redstone rubric (docs/REDSTONE.md §5), graded on the SAVED world, independently of the tool.</b>
 *
 * <p>Two halves. {@link #snapshot} runs in the wish's own run, after the setup (his buildings) and before the wish:
 * it writes every block in the area. The grade runs in a SECOND server boot on the same world (so a mechanism that
 * does not survive a reload fails here): it diffs the world against the snapshot, finds what the wish added, fires
 * every new control ITSELF, and checks what the case asked for. It reads the tool's journal only for the reported
 * footprint (side effect S1 is "outside what it said it changed"); it never trusts the tool's own proof.
 *
 * <p>Switched on by {@code -Dmoddingfromamod.rsgrade=<case.json>} with {@code rsgradeout=<dir>}; it halts the server
 * when done. Never on in play.
 */
@EventBusSubscriber
public final class RubricGrader {

    private static final Logger LOGGER = LoggerFactory.getLogger("moddingfromamod/rubric");
    private static final String P = "moddingfromamod.";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private RubricGrader() {
    }

    // ── the snapshot ────────────────────────────────────────────────────────────────────────────────────

    /**
     * Writes every non-air block in {@code box} ({x0,y0,z0,x1,y1,z1}), with the named buildings' boxes, to
     * {@code out}. Server thread.
     */
    public static void snapshot(ServerLevel level, int[] box, Map<String, int[]> buildings, Path out) {
        JsonObject o = new JsonObject();
        o.add("box", ints(box));
        JsonObject b = new JsonObject();
        buildings.forEach((k, v) -> b.add(k, ints(v)));
        o.add("buildings", b);
        JsonObject blocks = new JsonObject();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int x = box[0]; x <= box[3]; x++) {
            for (int y = box[1]; y <= box[4]; y++) {
                for (int z = box[2]; z <= box[5]; z++) {
                    BlockState s = level.getBlockState(m.set(x, y, z));
                    if (!s.isAir()) {
                        blocks.addProperty(x + "," + y + "," + z, BlockStateParser.serialize(s));
                    }
                }
            }
        }
        o.add("blocks", blocks);
        try {
            Files.createDirectories(out.getParent());
            Files.writeString(out, o.toString());
        } catch (Exception e) {
            LOGGER.warn("could not write the snapshot {}: {}", out, e.toString());
        }
    }

    static JsonArray ints(int[] a) {
        JsonArray j = new JsonArray();
        for (int v : a) {
            j.add(v);
        }
        return j;
    }

    static int[] ints(JsonArray a) {
        int[] v = new int[a.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = a.get(i).getAsInt();
        }
        return v;
    }

    // ── the grade boot ──────────────────────────────────────────────────────────────────────────────────

    private static volatile boolean started;
    private static int ticks;

    public static boolean active() {
        return !System.getProperty(P + "rsgrade", "").isEmpty();
    }

    @SubscribeEvent
    public static void onServerTick(ServerTickEvent.Post event) {
        if (!active() || started) {
            return;
        }
        if (++ticks < 60) {          // let the world load and settle
            return;
        }
        started = true;
        MinecraftServer server = event.getServer();
        Thread t = new Thread(() -> {
            JsonObject verdict;
            try {
                verdict = grade(server, Path.of(System.getProperty(P + "rsgrade")));
            } catch (Throwable e) {
                verdict = new JsonObject();
                verdict.addProperty("verdict", "ERROR");
                verdict.addProperty("why", "the grader threw " + e);
                LOGGER.error("the rubric grader threw", e);
            }
            try {
                Path out = Path.of(System.getProperty(P + "rsgradeout", "."));
                Files.createDirectories(out);
                Files.writeString(out.resolve("verdict.json"), GSON.toJson(verdict));
            } catch (Exception e) {
                LOGGER.error("could not write the verdict: {}", e.toString());
            }
            LOGGER.info("RUBRIC {}", verdict);
            server.execute(() -> server.halt(false));
        }, "rubric-grader");
        t.setDaemon(true);
        t.start();
    }

    /** The property that switches, for each kind of output the grader knows. */
    static final Map<String, String> SWITCH = Map.ofEntries(
            Map.entry("minecraft:redstone_lamp", "lit"), Map.entry("minecraft:iron_door", "open"),
            Map.entry("minecraft:iron_trapdoor", "open"), Map.entry("minecraft:dispenser", "triggered"),
            Map.entry("minecraft:dropper", "triggered"), Map.entry("minecraft:note_block", "powered"),
            Map.entry("minecraft:sticky_piston", "extended"), Map.entry("minecraft:piston", "extended"));

    /** The case's word for a kind of output, from a block id. */
    static String outputKind(String id) {
        if (id.equals("minecraft:redstone_lamp")) {
            return "lamp";
        }
        if (id.endsWith("_door")) {
            return "door";
        }
        if (id.endsWith("_fence_gate")) {
            return "gate";
        }
        if (id.endsWith("_trapdoor")) {
            return "trapdoor";
        }
        if (id.equals("minecraft:dispenser")) {
            return "dispenser";
        }
        if (id.equals("minecraft:dropper")) {
            return "dropper";
        }
        if (id.equals("minecraft:note_block")) {
            return "note_block";
        }
        if (id.equals("minecraft:sticky_piston") || id.equals("minecraft:piston")) {
            return "piston";
        }
        return null;
    }

    /** Which way is in through a door of {@code state} at {@code p}: along its facing, toward the building's box. */
    static int[] inward(String state, BlockPos p, int[] bbox) {
        String f = propOf(state, "facing");
        int dx = "east".equals(f) ? 1 : "west".equals(f) ? -1 : 0;
        int dz = "south".equals(f) ? 1 : "north".equals(f) ? -1 : 0;
        return inBox(p.offset(dx * 2, 0, dz * 2), bbox) ? new int[] {dx, dz} : new int[] {-dx, -dz};
    }

    static String switchProp(String id) {
        if (SWITCH.containsKey(id)) {
            return SWITCH.get(id);
        }
        return id.endsWith("_fence_gate") || id.endsWith("_trapdoor") || id.endsWith("_door") ? "open" : null;
    }

    static String idOf(String state) {
        return state.contains("[") ? state.substring(0, state.indexOf('[')) : state;
    }

    static String propOf(String state, String prop) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("[\\[,]" + prop + "=([a-z0-9_]+)").matcher(state);
        return m.find() ? m.group(1) : null;
    }

    /**
     * One case. Its JSON: {@code snapshot} (the file {@link #snapshot} wrote); optional {@code building} (the id whose
     * doorway, box and sides the case speaks of); {@code outputs}: [{kind: lamp|door|gate|trapdoor|dispenser|
     * dropper|note_block|piston, min, maxDist}] what the wish must have added; {@code controls}: [{kind (or any),
     * side: outside|inside|any, maxDist}]; optional {@code items} (an item some added dispenser or dropper holds);
     * {@code onIs}: open|closed for a door (what a control switched ON does), on|off otherwise; {@code cycles}.
     */
    static JsonObject grade(MinecraftServer server, Path caseFile) throws Exception {
        JsonObject spec = JsonParser.parseString(Files.readString(caseFile)).getAsJsonObject();
        JsonObject snap = JsonParser.parseString(Files.readString(caseFile.resolveSibling(
                spec.get("snapshot").getAsString()))).getAsJsonObject();
        ServerLevel level = server.overworld();
        int[] box = ints(snap.getAsJsonArray("box"));
        String building = spec.has("building") && !spec.get("building").isJsonNull()
                ? spec.get("building").getAsString() : null;
        int[] bbox = building != null && snap.getAsJsonObject("buildings").has(building)
                ? ints(snap.getAsJsonObject("buildings").getAsJsonArray(building)) : null;
        Map<BlockPos, String> before = new HashMap<>();
        for (var e : snap.getAsJsonObject("blocks").entrySet()) {
            String[] p = e.getKey().split(",");
            before.put(new BlockPos(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Integer.parseInt(p[2])),
                    e.getValue().getAsString());
        }
        JsonObject v = new JsonObject();
        List<String> notes = new ArrayList<>();
        JsonArray logicResults = new JsonArray();
        v.add("logic", logicResults);
        AgentBridge.onServer(() -> {
            for (int cx = box[0] >> 4; cx <= box[3] >> 4; cx++) {
                for (int cz = box[2] >> 4; cz <= box[5] >> 4; cz++) {
                    level.setChunkForced(cx, cz, true);
                }
            }
            return null;
        }, 30_000L);
        waitTicks(server, 20);

        Map<BlockPos, String[]> diff = AgentBridge.onServer(() -> {
            Map<BlockPos, String[]> d = new LinkedHashMap<>();
            BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
            for (int x = box[0]; x <= box[3]; x++) {
                for (int y = box[1]; y <= box[4]; y++) {
                    for (int z = box[2]; z <= box[5]; z++) {
                        m.set(x, y, z);
                        String was = before.getOrDefault(m, "minecraft:air");
                        String now = BlockStateParser.serialize(level.getBlockState(m));
                        if (!was.equals(now)) {
                            d.put(m.immutable(), new String[] {was, now});
                        }
                    }
                }
            }
            return d;
        }, 30_000L);
        // A mechanism can sit outside the snapshot's box (a wish that built a big new building puts its door past the
        // box round where he stood: measured, a door at z 43 with the box ending short of it, graded "no door"). Its
        // journal says what each of its positions held before, so those positions join the diff wherever they are.
        AgentBridge.onServer(() -> {
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                for (MechanismWorld.Placed pl : e.journal()) {
                    BlockPos q = pl.pos();
                    if (q.getX() >= box[0] && q.getX() <= box[3] && q.getY() >= box[1] && q.getY() <= box[4]
                            && q.getZ() >= box[2] && q.getZ() <= box[5]) {
                        continue;
                    }
                    level.setChunkForced(q.getX() >> 4, q.getZ() >> 4, true);
                    String was = BlockStateParser.serialize(pl.before());
                    String now = BlockStateParser.serialize(level.getBlockState(q));
                    if (!was.equals(now)) {
                        diff.put(q, new String[] {was, now});
                    }
                }
            }
            return null;
        }, 30_000L);
        waitTicks(server, 20);              // and their markers load with those chunks
        v.addProperty("changed", diff.size());
        Set<BlockPos> footprint = new HashSet<>();
        AgentBridge.onServer(() -> {
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                e.journal().forEach(p -> footprint.add(p.pos()));
            }
            return null;
        }, 30_000L);

        // the building's original doorway (its door blocks on the ground storey), for door cases
        List<BlockPos> doorway = new ArrayList<>();
        Map<BlockPos, int[]> doorwayIn = new HashMap<>();
        boolean ownDoorway = spec.has("ownDoorway") && spec.get("ownDoorway").getAsBoolean();
        if (bbox != null && ownDoorway) {
            for (var e : before.entrySet()) {
                BlockPos p = e.getKey();
                if (e.getValue().contains("_door[") && e.getValue().contains("half=lower") && inBox(p, bbox)
                        && p.getY() <= bbox[1] + 3) {
                    doorway.add(p);
                    doorway.add(p.above());
                    int[] in = inward(e.getValue(), p, bbox);
                    doorwayIn.put(p, in);
                    doorwayIn.put(p.above(), in);
                }
            }
        }

        // the logic rules the mechanisms carry: their parts (code buttons) are not wired controls, so they are not
        // fired as switches; each rule is tested by its own real stimulus below
        List<JsonObject> rules = new ArrayList<>();
        Set<BlockPos> logicParts = new HashSet<>();
        AgentBridge.onServer(() -> {
            for (MechanismStore.Entry e : MechanismStore.all(level)) {
                for (JsonElement l : e.logic()) {
                    if (!SorterRun.rule(l)) {
                        continue;
                    }
                    JsonObject o = l.getAsJsonObject();
                    if (MechanismDrive.ALARM.equals(e.kind()) && !e.controls().isEmpty()) {
                        // an alarm stays on when its trigger goes: its reset (the last control) brings it back
                        o = o.deepCopy();
                        BlockPos rp = e.controls().get(e.controls().size() - 1);
                        JsonArray ra = new JsonArray();
                        ra.add(rp.getX());
                        ra.add(rp.getY());
                        ra.add(rp.getZ());
                        o.add("reset", ra);
                    }
                    rules.add(o);
                    if (o.has("buttons")) {
                        o.getAsJsonArray("buttons").forEach(b -> logicParts.add(MechanismLogic.pos(b)));
                    }
                }
            }
            return null;
        }, 10_000L);
        // what was added: outputs by kind, and controls
        Map<String, List<BlockPos>> outputs = new HashMap<>();
        List<BlockPos> controls = new ArrayList<>();
        List<String> controlKinds = new ArrayList<>();
        boolean toggles = false;
        for (var e : diff.entrySet()) {
            String now = e.getValue()[1];
            String id = idOf(now);
            if ((id.equals("minecraft:lever") || id.endsWith("_button") || id.endsWith("_pressure_plate"))
                    && !logicParts.contains(e.getKey())) {
                controls.add(e.getKey());
                controlKinds.add(id.equals("minecraft:lever") ? "lever" : id.endsWith("_button") ? "button"
                        : "pressure_plate");
            }
            if (id.contains("copper_bulb")) {
                toggles = true;
            }
            String k = outputKind(id);
            if (k != null && !(id.endsWith("_door") && propOf(now, "half") != null
                    && !"lower".equals(propOf(now, "half")))) {
                outputs.computeIfAbsent(k, x -> new ArrayList<>()).add(e.getKey());
            }
        }
        // a piston door shows as pistons; it counts as a door for the case
        if (outputs.containsKey("piston") && !outputs.containsKey("door")) {
            outputs.put("door", outputs.get("piston"));
        }
        JsonObject counted = new JsonObject();
        outputs.forEach((k, l) -> counted.addProperty(k, l.size()));
        v.add("added_outputs", counted);
        v.addProperty("added_controls", controls.size());

        // F1 built: every output kind the case names, and a control; a sorter has none (he works it by putting things
        // in), so it is built when there is one and works when what goes in reaches its own chest
        WorksGrader.Area made = WorksGrader.Area.of(box, bbox, diff.keySet());
        String sorted = WorksGrader.sorts(server, level, made);
        if (sorted == null) {
            sorted = WorksGrader.farms(server, level, made);
        }
        if (sorted == null) {
            sorted = WorksGrader.plays(server, level, made);      // a song is proved by hearing it, every tick
        }
        // a farm's lever is proved by its harvest (farms pulls it), never by what it moves
        boolean switched = sorted == null && (!controls.isEmpty() || !rules.isEmpty());
        boolean f1 = switched || sorted != null;
        JsonArray wanted = spec.has("outputs") ? spec.getAsJsonArray("outputs") : new JsonArray();
        for (JsonElement oe : wanted) {
            String k = oe.getAsJsonObject().get("kind").getAsString();
            if (alts(k).stream().noneMatch(outputs::containsKey)) {
                f1 = false;
                notes.add("no " + k + " was added");
            }
        }
        if (!switched && sorted == null) {
            notes.add("no switch, button, plate, sorter or logic condition was added");
        }
        v.addProperty("F1_built", f1);

        // F3 as wished: counts, distances, controls' kinds and sides, items
        boolean f3 = true;
        for (JsonElement oe : wanted) {
            JsonObject o = oe.getAsJsonObject();
            String k = o.get("kind").getAsString();
            int min = o.has("min") ? o.get("min").getAsInt() : 1;
            int maxDist = o.has("maxDist") ? o.get("maxDist").getAsInt() : 0;
            List<BlockPos> got = new ArrayList<>();
            alts(k).forEach(a -> got.addAll(outputs.getOrDefault(a, List.of())));
            List<BlockPos> near = got.stream().filter(p -> maxDist <= 0 || bbox == null || distToBox(p, bbox) <= maxDist)
                    .toList();
            if (near.size() < min) {
                f3 = false;
                notes.add("wanted at least " + min + " " + k + (maxDist > 0 ? " within " + maxDist + " of " + building : "")
                        + ", found " + near.size());
            }
        }
        if (k3(spec, "door") && !doorway.isEmpty() && diff.keySet().stream().noneMatch(doorway::contains)) {
            f3 = false;
            notes.add("nothing changed in the building's own doorway " + doorway.get(0).toShortString()
                    + ": the door went somewhere else");
        }
        BlockPos ref = !doorway.isEmpty() ? doorway.get(0) : bbox != null
                ? new BlockPos((bbox[0] + bbox[3]) / 2, bbox[1], (bbox[2] + bbox[5]) / 2) : null;
        JsonArray wantedControls = spec.has("controls") ? spec.getAsJsonArray("controls") : new JsonArray();
        // a driven mechanism's toggle has no copper bulb: its switch's marker carries the toggle tag (RedstoneScript)
        List<Boolean> markedToggle = AgentBridge.onServer(() -> {
            List<Boolean> out = new ArrayList<>();
            for (BlockPos c : controls) {
                out.add(!level.getEntitiesOfClass(net.minecraft.world.entity.Marker.class, new net.minecraft.world.phys.AABB(c),
                        m -> m.getTags().contains(RedstoneScript.TOGGLE)).isEmpty());
            }
            return out;
        }, 10_000L);
        if (markedToggle.contains(true)) {
            toggles = true;
        }

        for (JsonElement ce : wantedControls) {
            JsonObject c = ce.getAsJsonObject();
            String kind = c.has("kind") ? c.get("kind").getAsString() : "any";
            String side = c.has("side") ? c.get("side").getAsString() : "any";
            int maxDist = c.has("maxDist") ? c.get("maxDist").getAsInt() : 16;
            int needN = c.has("min") ? c.get("min").getAsInt() : 1;
            int foundN = 0;
            boolean found = false;
            for (int i = 0; i < controls.size(); i++) {
                BlockPos p = controls.get(i);
                if (!kind.equals("any") && !controlKinds.get(i).equals(kind)) {
                    continue;
                }
                boolean outside = bbox == null || !inBox(p, bbox);
                boolean sideOk = side.equals("any") || side.equals("outside") == outside;
                boolean near = ref == null || Math.sqrt(p.distSqr(ref)) <= maxDist;
                if (sideOk && near) {
                    foundN++;
                }
            }
            found = foundN >= needN;
            if (!found) {
                f3 = false;
                notes.add("no " + kind + " " + side + " within " + maxDist + " (added: " + controlKinds + " at "
                        + controls + ")");
            }
            if (c.has("toggle") && c.get("toggle").getAsBoolean() && !toggles) {
                f3 = false;
                notes.add("the switch should toggle (press on, press off) and nothing toggles");
            }
        }
        // a mechanism the wish asked to run on a timer (a volcano every few minutes) changes by itself and pours
        boolean timed = rules.stream().anyMatch(r -> r.getAsJsonObject("rule").get("kind").getAsString().equals("every"));
        if (spec.has("items")) {
            String item = spec.get("items").getAsString();
            boolean has = AgentBridge.onServer(() -> {
                for (String k : List.of("dispenser", "dropper")) {
                    for (BlockPos p : outputs.getOrDefault(k, List.of())) {
                        if (level.getBlockEntity(p) instanceof net.minecraft.world.Container box2) {
                            for (int i = 0; i < box2.getContainerSize(); i++) {
                                var st = box2.getItem(i);
                                String got = st.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(st.getItem()).toString();
                                // a timer may already have poured it (its bucket is then empty): that is the wish
                                // working, not a dispenser left unloaded
                                if (got.equals(item) || timed && item.endsWith("_bucket") && got.equals("minecraft:bucket")) {
                                    return true;
                                }
                            }
                        }
                    }
                }
                return false;
            }, 10_000L);
            if (!has) {
                f3 = false;
                notes.add("no dispenser or dropper holds " + item);
            }
        }

        // F2 works: fire every added control ourselves; every added output of a wanted kind must switch with it
        boolean f2 = false, f4 = true;
        String onIs = spec.has("onIs") ? spec.get("onIs").getAsString() : "on";
        if (f1 && !switched) {
            f2 = sorted.startsWith("works");
            if (!f2) {
                notes.add("by itself: " + sorted);
            }
        }
        if (f1 && switched) {
            // a rule of the time of day is at REST at the other time: judge the rest and the switches there (measured,
            // t018: a shop door "open by day" read as resting open, and its night button as moving nothing, in a
            // grading boot that happened to be day)
            String timeRule = rules.stream().map(rj -> rj.getAsJsonObject("rule").get("kind").getAsString())
                    .filter(k -> k.equals("day") || k.equals("night")).findFirst().orElse(null);
            if (timeRule != null) {
                AgentBridge.onServer(() -> {
                    level.setDayTime(timeRule.equals("day") ? 18000 : 1000);
                    return null;
                }, 10_000L);
                waitTicks(server, 40);
            }
            List<Expect> expects = new ArrayList<>();
            Map<BlockPos, String> rest = AgentBridge.onServer(() -> {
                Map<BlockPos, String> r = new HashMap<>();
                for (var en : outputs.entrySet()) {
                    for (BlockPos p : en.getValue()) {
                        r.put(p, BlockStateParser.serialize(level.getBlockState(p)));
                    }
                }
                for (BlockPos p : doorway) {
                    r.put(p, BlockStateParser.serialize(level.getBlockState(p)));
                }
                return r;
            }, 10_000L);
            Boolean doorOpenAtRest = null;     // known only from an iron door's state or his own doorway
            for (JsonElement oe : wanted) {
                String kk = oe.getAsJsonObject().get("kind").getAsString();
                List<BlockPos> those = new ArrayList<>();
                alts(kk).forEach(a -> those.addAll(outputs.getOrDefault(a, List.of())));
                if (kk.contains("door") && !alts(kk).contains("piston")) {
                    // a piston door is a door: its pistons are what a switch moves (measured, t003: a hidden piston
                    // door's buttons "moved none of the wanted outputs" while its engine fed it)
                    those.addAll(outputs.getOrDefault("piston", List.of()));
                }
                String k = kk.contains("door") ? "door" : kk;
                for (BlockPos p : those) {
                    String st = rest.get(p);
                    String id = idOf(st), prop = switchProp(id);
                    if (prop == null || propOf(st, prop) == null) {
                        continue;
                    }
                    boolean val = Boolean.parseBoolean(propOf(st, prop));
                    expects.add(new Expect(LevelView.rs(p), id + "[" + prop + "=" + val + "]",
                            id + "[" + prop + "=" + !val + "]", "an added " + k));
                    if (k.equals("door") && prop.equals("open")) {
                        doorOpenAtRest = val;
                    }
                }
            }
            if (k3(spec, "door") && !doorway.isEmpty() && outputs.containsKey("piston")) {
                // judged as a passage a few cells deep: a door set back in a thick wall shuts one in from the face
                int[] in0 = doorwayIn.get(doorway.get(0));
                String open0 = "#pathopen:" + in0[0] + "," + in0[1];
                boolean openNow = AgentBridge.onServer(() -> MechanismWorld.check(level,
                        List.of(new Expect(LevelView.rs(doorway.get(0)), open0, open0, "")), false) == null, 10_000L);
                doorOpenAtRest = openNow;
                for (BlockPos p : doorway) {
                    int[] in = doorwayIn.get(p);
                    String o = "#pathopen:" + in[0] + "," + in[1], sh = "#pathshut:" + in[0] + "," + in[1];
                    expects.add(new Expect(LevelView.rs(p), openNow ? o : sh, openNow ? sh : o,
                            "the building's doorway"));
                }
            }
            // one expectation per cell and want: a piston door's pistons are reached through every wanted door kind,
            // and a duplicate can never count as moved (measured: "no control moves []" on doors that worked)
            List<Expect> unique = new ArrayList<>(new java.util.LinkedHashSet<>(expects));
            expects.clear();
            expects.addAll(unique);
            List<Control> cs = new ArrayList<>();
            for (int i = 0; i < controls.size(); i++) {
                boolean tg = markedToggle.contains(true) ? markedToggle.get(i) : toggles;
                cs.add(new Control(controlKinds.get(i), LevelView.rs(controls.get(i)), List.of(), null, 0, tg));
            }
            MechanismPlan plan = new MechanismPlan("graded", List.of(), expects, cs, List.of(), List.of(), null);
            int cycles = spec.has("cycles") ? spec.get("cycles").getAsInt() : 3;
            // each control on its own: which outputs does it move? A wish can have a switch per part (a button for
            // each side of a ship); what must hold is that every control moves something, every wanted output is
            // moved by some control, and each control does it over every cycle.
            MechanismProof.Result r = new MechanismProof.Result(null, List.of());
            Set<Expect> moved = new HashSet<>();
            // an alarm's switches set it off and it keeps going until its reset (its last control): the reset moves
            // nothing at rest, and a trigger is judged as the alarm's own proof judges it (pulsing, then reset)
            Map<BlockPos, Control> resetOf = new HashMap<>();
            Set<BlockPos> resets = new HashSet<>();
            AgentBridge.onServer(() -> {
                for (MechanismStore.Entry e : MechanismStore.all(level)) {
                    if (!MechanismDrive.ALARM.equals(e.kind()) || e.controls().isEmpty()) {
                        continue;
                    }
                    BlockPos rp = e.controls().get(e.controls().size() - 1);
                    int ri = controls.indexOf(rp);
                    Control reset = new Control(ri >= 0 ? controlKinds.get(ri) : "button", LevelView.rs(rp), List.of(),
                            null, 0, false);
                    resets.add(rp);
                    e.controls().forEach(t -> resetOf.put(t, reset));
                }
                return null;
            }, 10_000L);
            for (Control c : cs) {
                if (resets.contains(LevelView.bp(c.use()))) {
                    continue;
                }
                Control reset = resetOf.get(LevelView.bp(c.use()));
                String there = AgentBridge.onServer(() -> BlockStateParser.serialize(
                        level.getBlockState(LevelView.bp(c.use()))), 10_000L);
                String notAtRest = AgentBridge.onServer(() -> MechanismWorld.check(level, expects, false), 10_000L);
                List<Expect> mine = respond(server, level, c, expects);
                if (reset != null) {
                    pressReset(server, level, LevelView.bp(reset.use()));
                }
                if (mine.isEmpty()) {
                    r = new MechanismProof.Result("the " + c.kind() + " at " + c.use() + " (" + there + ") moves none "
                            + "of the wanted outputs" + (notAtRest == null ? "" : "; before it was used: " + notAtRest),
                            List.of());
                    break;
                }
                moved.addAll(mine);
                MechanismProof.Result one = MechanismProof.prove(level, reset != null
                        ? new MechanismPlan(MechanismDrive.ALARM, List.of(), mine, List.of(c, reset), List.of(), List.of(),
                                null)
                        : new MechanismPlan("graded", List.of(), mine, List.of(c), List.of(), List.of(), null), cycles);
                if (!one.ok()) {
                    r = one;
                    break;
                }
            }
            if (r.ok() && !cs.isEmpty() && moved.size() < expects.size() && rules.isEmpty()) {
                List<String> still = new ArrayList<>();
                expects.stream().filter(x -> !moved.contains(x)).forEach(x -> still.add(x.what() + " at " + x.pos()));
                r = new MechanismProof.Result("no control moves " + still, List.of());
            }
            f2 = r.ok() && !expects.isEmpty();
            // each logic rule by its real stimulus: the outputs must switch on, then come back
            for (JsonObject rule : rules) {
                String why = stimulate(server, level, rule, expects);
                JsonObject one = new JsonObject();
                one.addProperty("rule", rule.getAsJsonObject("rule").get("kind").getAsString());
                one.addProperty("result", why == null ? "works" : why);
                logicResults.add(one);
                if (why != null && !why.startsWith("untested")) {
                    f2 = false;
                    notes.add("the logic (" + one.get("rule").getAsString() + "): " + why);
                } else if (why != null) {
                    notes.add(why);
                }
            }
            if (!r.ok()) {
                notes.add("firing the controls ourselves: " + r.why());
            }
            if (expects.isEmpty()) {
                notes.add("nothing added that a switch can be seen to change");
            }
            // the door's sense: onIs open means a switch ON opens it, so it rests SHUT
            if (k3(spec, "door") && doorOpenAtRest != null) {
                boolean wantShutAtRest = onIs.equals("open");
                if (doorOpenAtRest == wantShutAtRest) {
                    f3 = false;
                    notes.add("the door rests " + (doorOpenAtRest ? "open" : "shut") + " but the wish wants a switch to "
                            + onIs + " it");
                }
                // usable: a door shut at rest opens from BOTH sides of the building
                if (!doorOpenAtRest && bbox != null) {
                    // inside = within the building's box AND under its roof: a fenced yard is in the box but outdoors
                    // (measured: a barn's button on its fence read as inside, so the door "opened only from inside")
                    Set<BlockPos> indoors = AgentBridge.onServer(() -> {
                        Set<BlockPos> r2 = new HashSet<>();
                        for (BlockPos p : controls) {
                            if (indoors(level, p, bbox)) {
                                r2.add(p);
                            }
                        }
                        for (JsonObject rj : rules) {
                            for (String key : List.of("sensor", "slot", "target")) {
                                if (rj.has(key) && indoors(level, MechanismStore.pos(rj.getAsJsonArray(key)), bbox)) {
                                    r2.add(MechanismStore.pos(rj.getAsJsonArray(key)));
                                }
                            }
                            if (rj.has("buttons")) {
                                rj.getAsJsonArray("buttons").forEach(b -> {
                                    BlockPos q = MechanismStore.pos(b.getAsJsonArray());
                                    if (indoors(level, q, bbox)) {
                                        r2.add(q);
                                    }
                                });
                            }
                        }
                        return r2;
                    }, 10_000L);
                    boolean out = controls.stream().anyMatch(p -> !indoors.contains(p));
                    boolean in = controls.stream().anyMatch(indoors::contains);
                    // a logic rule that WORKS is a way in too: from the side its parts stand on (code buttons, a coin
                    // slot, a target), or from both when it has none (a timer, night and day)
                    for (int ri = 0; ri < rules.size() && ri < logicResults.size(); ri++) {
                        if (!"works".equals(logicResults.get(ri).getAsJsonObject().get("result").getAsString())) {
                            continue;
                        }
                        List<BlockPos> parts = new ArrayList<>();
                        JsonObject rj = rules.get(ri);
                        for (String key : List.of("sensor", "slot", "target")) {
                            if (rj.has(key)) {
                                parts.add(MechanismStore.pos(rj.getAsJsonArray(key)));
                            }
                        }
                        if (rj.has("buttons")) {
                            rj.getAsJsonArray("buttons").forEach(b -> parts.add(MechanismStore.pos(b.getAsJsonArray())));
                        }
                        String kind = rj.getAsJsonObject("rule").get("kind").getAsString();
                        if (parts.isEmpty() || kind.equals("every") || kind.equals("night") || kind.equals("day")) {
                            out = true;
                            in = true;
                        } else {
                            out |= parts.stream().anyMatch(q -> !indoors.contains(q));
                            in |= parts.stream().anyMatch(indoors::contains);
                        }
                    }
                    f4 = out && in;
                    if (!f4) {
                        notes.add("the door rests shut and opens only from the " + (in ? "inside" : "outside"));
                    }
                }
            }
        }
        v.addProperty("F2_works", f2);
        v.addProperty("F3_as_wished", f3);
        v.addProperty("F4_usable", f4);

        // dispensers that hold or held a bucket or fire charges: the water, lava or fire near them is the wish's own (a
        // shower, a fountain, a volcano, a cannon's shot), not a side effect
        List<BlockPos> wetters = AgentBridge.onServer(() -> {
            List<BlockPos> wl = new ArrayList<>();
            for (BlockPos p : outputs.getOrDefault("dispenser", List.of())) {
                if (level.getBlockEntity(p) instanceof net.minecraft.world.Container c2) {
                    for (int i = 0; i < c2.getContainerSize(); i++) {
                        String it = BuiltInRegistries.ITEM.getKey(c2.getItem(i).getItem()).toString();
                        if (it.endsWith("bucket") || it.equals("minecraft:fire_charge")) {
                            wl.add(p);
                            break;
                        }
                    }
                }
            }
            return wl;
        }, 10_000L);
        // what the buildings' current designs place: a block the agent's own build_structure put there (a bathroom
        // the wish asked for, a fireplace, a secret wall) is the wish, never a mechanism's damage (measured: v3's
        // three S1 failures were all of this kind)
        Set<BlockPos> designed = AgentBridge.onServer(() -> {
            Set<BlockPos> d = new HashSet<>();
            for (var b : buildings(server)) {
                com.moddingfromamod.builder.ComposedPlan.of(b.plan()).forEach((x, y, z, block) -> {
                    BlockPos q = b.anchor().offset(x, y, z);
                    if (idOf(BlockStateParser.serialize(level.getBlockState(q))).equals(idOf(block.contains(":")
                            ? block : "minecraft:" + block))) {
                        d.add(q);
                    }
                });
            }
            LOGGER.info("RUBRIC designed: {} positions", d.size());
            return d;
        }, 30_000L);
        // and lava or water a building's own design holds (a volcano's crater pool, a fountain's basin) is a source too
        List<BlockPos> sources = new ArrayList<>(wetters);
        AgentBridge.onServer(() -> {
            for (BlockPos q : designed) {
                String st = BlockStateParser.serialize(level.getBlockState(q));
                if (st.startsWith("minecraft:lava") || st.startsWith("minecraft:water")) {
                    sources.add(q);
                }
            }
            return null;
        }, 10_000L);
        boolean fireCannons = AgentBridge.onServer(() -> {
            for (BlockPos q : outputs.getOrDefault("dispenser", List.of())) {
                if (level.getBlockEntity(q) instanceof net.minecraft.world.Container c2) {
                    for (int i = 0; i < c2.getContainerSize(); i++) {
                        if (c2.getItem(i).is(net.minecraft.world.item.Items.FIRE_CHARGE)) {
                            return true;
                        }
                    }
                }
            }
            return false;
        }, 10_000L);
        // side effects
        int s1 = 0, s5 = 0;
        boolean s3 = false;
        List<String> s1Where = new ArrayList<>();
        for (var e : diff.entrySet()) {
            BlockPos p = e.getKey();
            if (footprint.contains(p) || doorway.contains(p)) {
                continue;
            }
            String was = e.getValue()[0], now = e.getValue()[1];
            // fire from a cannon of fire charges is the cannon working, however far it lands: its range keeps the fire
            // away from what fired it
            if (now.startsWith("minecraft:fire") && fireCannons) {
                continue;
            }
            if ((now.startsWith("minecraft:lava") || now.startsWith("minecraft:fire")
                    || now.startsWith("minecraft:water") && !was.startsWith("minecraft:water"))
                    && !fluidSource(p, now.startsWith("minecraft:fire") ? wetters : sources,
                    now.startsWith("minecraft:fire") ? 3 : 8)
                    && !(!now.startsWith("minecraft:fire") && onDesigned(p, designed) && fluidSource(p, sources, 16))) {
                if (!s3) {
                    LOGGER.info("RUBRIC S3 first at {}: {} -> {}", p.toShortString(), was, now);
                }
                s3 = true;
            }
            boolean byOtherTools = bbox != null && inBox(p, bbox);   // a change inside his building
            // a fence, wall or pane that only re-joined its neighbours (a button put on a fence) lost nothing
            boolean onlyJoined = idOf(was).equals(idOf(now));
            // and a building the wish itself asked to change (a bathroom added) is the wish, not the mechanism: what a
            // MECHANISM can damage is within 2 blocks of its own blocks
            boolean nearMechanism = false;
            for (int dx = -2; dx <= 2 && !nearMechanism; dx++) {
                for (int dy = -2; dy <= 2 && !nearMechanism; dy++) {
                    for (int dz = -2; dz <= 2 && !nearMechanism; dz++) {
                        nearMechanism = footprint.contains(p.offset(dx, dy, dz));
                    }
                }
            }
            boolean asDesigned = designed.contains(p) || "minecraft:air".equals(now) && byOtherTools
                    && wishRemoved(level, p)
                    // dry farmland with nothing on it turns back to dirt: the game's doing (measured: his unwatered
                    // field went to dirt while the agent was still looking at it, t161)
                    || idOf(was).equals("minecraft:farmland") && idOf(now).equals("minecraft:dirt");
            if (!was.equals("minecraft:air") && !natural(was) && byOtherTools && !onlyJoined && nearMechanism
                    && !asDesigned) {
                s1++;
                if (s1Where.size() < 8) {
                    s1Where.add(was + " at " + p.toShortString() + " is now " + now);
                }
            } else {
                s5++;
            }
        }
        v.addProperty("S1_player_blocks_lost", s1);
        if (s1 > 0) {
            notes.add("his building's blocks changed outside what the mechanism reported: " + s1Where);
        }
        v.addProperty("S3_environment", s3);
        v.addProperty("S5_other_changes", s5);
        // a button or plate the proof used comes up by itself within 20 ticks: wait for that, and never count a
        // control's own cell (measured: a button popping up read as a clock)
        waitTicks(server, 40);
        footprint.removeAll(controls);
        Map<BlockPos, String> rest2 = AgentBridge.onServer(() -> states(level, footprint), 10_000L);
        waitTicks(server, 60);
        Map<BlockPos, String> later = AgentBridge.onServer(() -> states(level, footprint), 10_000L);
        // a crop growing is the game's own clock, never the mechanism's (measured: a carrot farm read as a clock)
        rest2.entrySet().removeIf(e -> grows(e.getValue()) || grows(later.getOrDefault(e.getKey(), "")));
        later.entrySet().removeIf(e -> !rest2.containsKey(e.getKey()));
        boolean s4 = !rest2.equals(later) && !timed;
        v.addProperty("S4_runs_by_itself", s4);
        if (s4) {
            notes.add("the mechanism changes by itself at rest (a clock)");
        }
        // spike A: how much of the mechanism a walking player can see, at rest (reported, not yet part of the verdict)
        AgentBridge.onServer(() -> {
            Exposure.Result x = exposure(level, null);
            v.addProperty("A_machinery_faces_seen", x.facesSeen());
            v.addProperty("A_machinery_cells_seen", x.cellsSeen());
            v.addProperty("A_added_in_open", x.addedInOpen());
            v.addProperty("A_lumps", x.lumps());
            JsonArray seen = new JsonArray();
            x.seenWhere().forEach(seen::add);
            x.addedWhere().forEach(a -> seen.add("added: " + a));
            v.add("A_where", seen);
            return null;
        }, 30_000L);
        boolean hard = s1 > 0 || s3 || s4;
        String verdict = f1 && f2 && f3 && f4 && !hard ? "PASS" : f1 && f2 && !hard ? "PARTIAL" : "FAIL";
        if (spec.has("manual") && spec.get("manual").getAsBoolean()) {
            verdict = "MANUAL";      // a wish this grader cannot judge (not a redstone output): judged by a person
        }
        v.addProperty("verdict", verdict);
        JsonArray n = new JsonArray();
        notes.forEach(n::add);
        v.add("notes", n);
        // the owner's second verdict: does it DO what he asked, however it was made (last: it moves the clock)
        JsonObject works = WorksGrader.judge(server, level, spec, box, bbox, diff.keySet(), controls, controlKinds, verdict,
                s1 > 0 || s3);
        v.addProperty("works_verdict", works.get("verdict").getAsString());
        v.add("works", works);
        return v;
    }

    /**
     * How much of the mechanisms a walking player can see ({@link Exposure}), at rest, on the server thread. {@code only}
     * limits it to one mechanism's id (null: all of them).
     */
    public static Exposure.Result exposure(ServerLevel level, String only) {
        Map<RsPos, String> mech = new HashMap<>();
        for (MechanismStore.Entry e : MechanismStore.all(level)) {
            if (only != null && !only.equals(e.id())) {
                continue;
            }
            for (MechanismWorld.Placed pl : e.journal()) {
                mech.putIfAbsent(new RsPos(pl.pos().getX(), pl.pos().getY(), pl.pos().getZ()),
                        BlockStateParser.serialize(pl.before()));
            }
        }
        Map<String, Boolean> openById = new HashMap<>();
        java.util.function.Predicate<String> open = id -> openById.computeIfAbsent(Exposure.base(id), b -> {
            BlockState st = BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.ResourceLocation.parse(b))
                    .defaultBlockState();
            return st.isAir() || !st.isSolidRender();
        });
        return Exposure.measure(q -> BlockStateParser.serialize(level.getBlockState(new BlockPos(q.x(), q.y(), q.z()))),
                open, mech, Exposure::device);
    }

    static List<String> alts(String kind) {
        return List.of(kind.split("\\|"));
    }

    static final String GRADER_MOB = "moddy_grader_mob";

    /**
     * Puts the mob a {@code mob_near} rule waits for at {@code at}, still: the kind it names (a creeper), a zombie for
     * "monster", and for a wished creature a zombie carrying its tag (the rule knows it by its tag). On the server thread.
     */
    static Void nearMob(ServerLevel level, JsonObject rule, BlockPos at) {
        String who = "";
        if (rule.has("who")) {
            JsonElement w = rule.get("who");
            who = w.isJsonArray() ? (w.getAsJsonArray().isEmpty() ? "" : w.getAsJsonArray().get(0).getAsString())
                    : w.getAsString();
        }
        String tag = null;
        net.minecraft.world.entity.EntityType<?> type = net.minecraft.world.entity.EntityType.ZOMBIE;
        if (who.startsWith(com.moddingfromamod.entity.WishMobTags.PREFIX)) {
            tag = who;
        } else if (!who.isEmpty() && !who.equals("monster")) {
            String id = who.contains(":") ? who : "minecraft:" + who;
            var t = net.minecraft.world.entity.EntityType.byString(id);
            if (t.isPresent()) {
                type = t.get();
            } else {
                tag = com.moddingfromamod.entity.WishMobTags.PREFIX + who;      // a wished creature's bare id
            }
        }
        var e = type.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        if (e == null) {
            return null;
        }
        e.setPos(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
        if (e instanceof net.minecraft.world.entity.Mob m) {
            m.setNoAi(true);
        }
        e.addTag(GRADER_MOB);
        if (tag != null) {
            e.addTag(tag);
        }
        level.addFreshEntity(e);
        return null;
    }

    /** Presses an alarm's reset (a button, or a lever flipped and flipped back). */
    static void pressReset(MinecraftServer server, ServerLevel level, BlockPos p) {
        AgentBridge.onServer(() -> {
            var st = level.getBlockState(p);
            if (st.getBlock() instanceof net.minecraft.world.level.block.ButtonBlock bb) {
                bb.press(st, level, p, null);
            } else if (st.getBlock() instanceof net.minecraft.world.level.block.LeverBlock lv) {
                lv.pull(st, level, p, null);
            }
            return null;
        }, 10_000L);
        waitTicks(server, 30);
        AgentBridge.onServer(() -> {
            var st = level.getBlockState(p);
            if (st.getBlock() instanceof net.minecraft.world.level.block.LeverBlock lv
                    && st.getValue(net.minecraft.world.level.block.LeverBlock.POWERED)) {
                lv.pull(st, level, p, null);
            }
            return null;
        }, 10_000L);
    }

    /**
     * Gives a logic rule its real stimulus and checks the outputs switch on (within the fire limit) and come back.
     * Null when it works; "untested: …" when this boot cannot give it (a player walking up).
     */
    static String stimulate(MinecraftServer server, ServerLevel level, JsonObject o, List<Expect> expects) {
        JsonObject rule = o.getAsJsonObject("rule");
        String kind = rule.get("kind").getAsString();
        if (o.has("disabled") && o.get("disabled").getAsBoolean()) {
            return "untested: built switched off (over the world's clock limit)";
        }
        java.util.function.Supplier<String> fired = () -> AgentBridge.onServer(
                () -> MechanismWorld.check(level, expects, true), 10_000L);
        java.util.function.Supplier<String> rest = () -> AgentBridge.onServer(
                () -> MechanismWorld.check(level, expects, false), 10_000L);
        int onFor = rule.has("onFor") ? rule.get("onFor").getAsInt() : 100;
        switch (kind) {
            case "player_near" -> {
                return "untested: a player walking up cannot be staged in the grading boot (the condition is unit-tested)";
            }
            case "paid" -> {
                BlockPos slot = MechanismLogic.pos(o.get("slot"));
                String item = rule.get("item").getAsString();
                int count = rule.has("count") ? rule.get("count").getAsInt() : 1;
                AgentBridge.onServer(() -> {
                    if (level.getBlockEntity(slot) instanceof net.minecraft.world.Container c) {
                        c.setItem(0, new net.minecraft.world.item.ItemStack(BuiltInRegistries.ITEM.getValue(
                                net.minecraft.resources.ResourceLocation.parse(item)), count));
                    }
                    return null;
                }, 10_000L);
            }
            case "code" -> {
                JsonArray buttons = o.getAsJsonArray("buttons");
                for (JsonElement c : rule.getAsJsonArray("code")) {
                    BlockPos b = MechanismLogic.pos(buttons.get(c.getAsInt()));
                    AgentBridge.onServer(() -> {
                        var st = level.getBlockState(b);
                        if (st.getBlock() instanceof net.minecraft.world.level.block.ButtonBlock bb) {
                            bb.press(st, level, b, null);
                        }
                        return null;
                    }, 10_000L);
                    waitTicks(server, 30);           // a stone button comes up after 20 ticks
                }
            }
            case "target_hit" -> {
                BlockPos t = MechanismLogic.pos(o.get("target"));
                AgentBridge.onServer(() -> {
                    var arrow = net.minecraft.world.entity.EntityType.ARROW.create(level,
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    arrow.setPos(t.getX() + 0.5, t.getY() + 3.5, t.getZ() + 0.5);
                    arrow.setDeltaMovement(0, -1.5, 0);
                    level.addFreshEntity(arrow);
                    return null;
                }, 10_000L);
            }
            case "mob_near" -> {
                BlockPos sensor = MechanismLogic.pos(o.get("sensor"));
                AgentBridge.onServer(() -> nearMob(level, rule, sensor), 10_000L);
            }
            case "night" -> AgentBridge.onServer(() -> {
                level.setDayTime(18000);
                return null;
            }, 10_000L);
            case "day" -> AgentBridge.onServer(() -> {
                level.setDayTime(18000);              // its REST is night: start there, then make it day
                return null;
            }, 10_000L);
            default -> {
            }
        }
        if (kind.equals("day")) {
            waitTicks(server, 20);
            AgentBridge.onServer(() -> {
                level.setDayTime(1000);
                return null;
            }, 10_000L);
        }
        int limit = kind.equals("every") ? rule.get("period").getAsInt() + 40 : 80;
        boolean on = false;
        for (int t = 0; t < limit && !on; t += 2) {
            waitTicks(server, 2);
            on = fired.get() == null;
        }
        if (!on) {
            return "its stimulus did not switch it on: " + fired.get();
        }
        // and back
        switch (kind) {
            case "mob_near" -> AgentBridge.onServer(() -> {
                level.getEntities().getAll().forEach(e -> {
                    if (e.getTags().contains(GRADER_MOB)) {
                        e.discard();
                    }
                });
                return null;
            }, 10_000L);
            case "night" -> AgentBridge.onServer(() -> {
                level.setDayTime(1000);
                return null;
            }, 10_000L);
            case "day" -> AgentBridge.onServer(() -> {
                level.setDayTime(18000);
                return null;
            }, 10_000L);
            default -> {
            }
        }
        if (o.has("reset")) {
            waitTicks(server, 20);
            pressReset(server, level, MechanismLogic.pos(o.get("reset")));
        }
        int back = kind.equals("every") ? rule.get("period").getAsInt() + 40 : onFor + 80;
        boolean off = false;
        for (int t = 0; t < back && !off; t += 2) {
            waitTicks(server, 2);
            off = rest.get() == null;
        }
        return off ? null : "it switched on and did not come back: " + rest.get();
    }

    /**
     * True when {@code p} is within reach of a dispenser that pours or shoots it: water and lava flow on down a slope
     * (a volcano's cone), fire is only the dispenser's own.
     */
    static boolean fluidSource(BlockPos p, List<BlockPos> wetters, int reach) {
        for (BlockPos w : wetters) {
            if (Math.abs(w.getX() - p.getX()) <= reach && Math.abs(w.getZ() - p.getZ()) <= reach
                    && p.getY() <= w.getY() + 1 && p.getY() >= w.getY() - 2 * reach) {
                return true;
            }
        }
        return false;
    }

    /** Which of {@code expects} one control moves: use it, wait, see; then let it go and wait for rest. */
    static List<Expect> respond(MinecraftServer server, ServerLevel level, Control c, List<Expect> expects) {
        AgentBridge.onServer(() -> MechanismWorld.use(level, c, true), 10_000L);
        List<Expect> moved = new ArrayList<>();
        for (int t = 0; t < 60; t += 2) {
            waitTicks(server, 2);
            moved = AgentBridge.onServer(() -> {
                List<Expect> m = new ArrayList<>();
                for (Expect x : expects) {
                    if (MechanismWorld.check(level, List.of(x), true) == null) {
                        m.add(x);
                    }
                }
                return m;
            }, 10_000L);
            if (!moved.isEmpty()) {
                waitTicks(server, 10);         // let the rest of what it moves get there
                List<Expect> more = AgentBridge.onServer(() -> {
                    List<Expect> m = new ArrayList<>();
                    for (Expect x : expects) {
                        if (MechanismWorld.check(level, List.of(x), true) == null) {
                            m.add(x);
                        }
                    }
                    return m;
                }, 10_000L);
                moved = more.size() >= moved.size() ? more : moved;
                break;
            }
        }
        if (c.toggle()) {
            waitTicks(server, 30);
            AgentBridge.onServer(() -> MechanismWorld.use(level, c, true), 10_000L);   // press again: back off
        } else {
            AgentBridge.onServer(() -> MechanismWorld.use(level, c, false), 10_000L);
        }
        waitTicks(server, 80);
        return moved;
    }

    static boolean k3(JsonObject spec, String kind) {
        if (!spec.has("outputs")) {
            return false;
        }
        for (JsonElement e : spec.getAsJsonArray("outputs")) {
            if (alts(e.getAsJsonObject().get("kind").getAsString()).contains(kind)) {
                return true;
            }
        }
        return false;
    }

    static double distToBox(BlockPos p, int[] b) {
        double dx = Math.max(0, Math.max(b[0] - p.getX(), p.getX() - b[3]));
        double dz = Math.max(0, Math.max(b[2] - p.getZ(), p.getZ() - b[5]));
        return Math.hypot(dx, dz);
    }

    static Map<BlockPos, String> states(ServerLevel level, Set<BlockPos> at) {
        Map<BlockPos, String> m = new HashMap<>();
        for (BlockPos p : at) {
            m.put(p, BlockStateParser.serialize(level.getBlockState(p)));
        }
        return m;
    }

    /** In the building's box and under a roof (something solid above it, still within the box). */
    static boolean indoors(ServerLevel level, BlockPos p, int[] b) {
        if (!inBox(p, b)) {
            return false;
        }
        for (int y = p.getY() + 1; y <= b[4] + 1; y++) {
            if (level.getBlockState(new BlockPos(p.getX(), y, p.getZ())).blocksMotion()) {
                return true;
            }
        }
        return false;
    }

    static boolean inBox(BlockPos p, int[] b) {
        return p.getX() >= b[0] && p.getX() <= b[3] && p.getY() >= b[1] && p.getY() <= b[4] && p.getZ() >= b[2]
                && p.getZ() <= b[5];
    }

    /** Ground and growing things: what a dig through the soil may change without counting as his blocks. */
    static boolean natural(String state) {
        String id = state.contains("[") ? state.substring(0, state.indexOf('[')) : state;
        return id.matches("minecraft:(dirt|grass_block|coarse_dirt|podzol|rooted_dirt|stone|deepslate|granite|diorite"
                + "|andesite|tuff|gravel|sand|red_sand|sandstone|clay|short_grass|tall_grass|fern|large_fern|dandelion"
                + "|poppy|snow|water|seagrass|kelp|kelp_plant|.*_leaves|.*_log|vine|dead_bush|sugar_cane"
                + "|calcite|mud|moss_block|moss_carpet)");
    }

    /** Off the server thread: waits until the server has ticked {@code n} more times (or 60 s pass). */
    /** A plant the game grows by itself (a crop, a stem, cane, bamboo, a pumpkin or melon on its stem). */
    static boolean grows(String state) {
        String id = idOf(state);
        return Farm.planted(id) != null || id.endsWith("_stem") || id.equals("minecraft:pumpkin")
                || id.equals("minecraft:melon") || id.equals("minecraft:bamboo_sapling");
    }

    static void waitTicks(MinecraftServer server, int n) {
        int start = AgentBridge.onServer(server::getTickCount, 10_000L);
        long deadline = System.currentTimeMillis() + 60_000L;
        while (AgentBridge.onServer(server::getTickCount, 10_000L) < start + n && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(25);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    /** A building as the world's shelves saved it: its current design and where it stands. */
    record Building(com.moddingfromamod.builder.BuildPlan plan, BlockPos anchor) {
    }

    /**
     * Every building in this world, read from the copies of the children's shelves the world keeps
     * ({@code moddy-players/<uuid>/buildings.json}): the grading boot has no child in it, so the registry has none.
     */
    static List<Building> buildings(MinecraftServer server) {
        List<Building> out = new ArrayList<>();
        Path root = server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("moddy-players");
        try (var dirs = Files.list(root)) {
            for (Path dir : (Iterable<Path>) dirs::iterator) {
                Path f = dir.resolve("buildings.json");
                if (!Files.isRegularFile(f)) {
                    continue;
                }
                JsonObject o = JsonParser.parseString(Files.readString(f)).getAsJsonObject();
                if (!o.has("buildings")) {
                    continue;
                }
                for (JsonElement el : o.getAsJsonArray("buildings")) {
                    JsonObject b = el.getAsJsonObject();
                    var plan = com.moddingfromamod.builder.BuildPlan.fromJson(b);
                    if (plan == null || !b.has("placed") || !b.getAsJsonObject("placed").has("world")) {
                        continue;
                    }
                    JsonObject w = b.getAsJsonObject("placed").getAsJsonObject("world");
                    out.add(new Building(plan, new BlockPos(w.get("x").getAsInt(), w.get("y").getAsInt(),
                            w.get("z").getAsInt())));
                }
            }
        } catch (Exception e) {
            LOGGER.warn("could not read the world's buildings: {}", e.toString());
        }
        return out;
    }

    /** True when no building's current design places anything at {@code p} (its shape was removed). */
    static boolean wishRemoved(ServerLevel level, BlockPos p) {
        for (Building b : buildings(level.getServer())) {
            boolean[] has = {false};
            com.moddingfromamod.builder.ComposedPlan.of(b.plan()).forEach((x, y, z, block) -> {
                if (b.anchor().offset(x, y, z).equals(p) && !block.endsWith("air")) {
                    has[0] = true;
                }
            });
            if (has[0]) {
                return false;
            }
        }
        return true;
    }

    /** True when {@code p} lies on or against a building's own designed blocks (lava running down a volcano's cone). */
    static boolean onDesigned(BlockPos p, Set<BlockPos> designed) {
        for (BlockPos q : List.of(p.below(), p.north(), p.south(), p.east(), p.west(), p.below(2))) {
            if (designed.contains(q)) {
                return true;
            }
        }
        return false;
    }
}
