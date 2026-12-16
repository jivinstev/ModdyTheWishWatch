package com.moddingfromamod.agent.tools;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.McpTool;
import com.moddingfromamod.agent.Schemas;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.place.At;
import com.moddingfromamod.place.PlaceFinder;
import com.moddingfromamod.redstone.ControlSpots;
import com.moddingfromamod.redstone.DeviceModule;
import com.moddingfromamod.redstone.Devices;
import com.moddingfromamod.redstone.Mounts;
import com.moddingfromamod.redstone.Control;
import com.moddingfromamod.redstone.Doorway;
import com.moddingfromamod.redstone.LevelView;
import com.moddingfromamod.redstone.MechanismPlan;
import com.moddingfromamod.redstone.MechanismPlanner;
import com.moddingfromamod.redstone.MechanismProof;
import com.moddingfromamod.redstone.MechanismStore;
import com.moddingfromamod.redstone.MechanismWorld;
import com.moddingfromamod.redstone.Module;
import com.moddingfromamod.redstone.PistonDoor;
import com.moddingfromamod.redstone.RsDir;
import com.moddingfromamod.redstone.RsPos;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Builds a working redstone mechanism into the world: the agent says WHAT (the mechanism and its controls) and
 * WHERE (the {@code at} places); every block, facing, wire route, repeater and casing is the planner's
 * ({@code redstone/}). The mechanism is then PROVED in the world — each control used for real and the outputs
 * checked, twice over — and taken back down if the proof fails, so a broken machine never stays.
 */
public final class BuildMechanismTool implements McpTool {

    static final List<String> MECHANISMS = List.of("piston_door", "iron_door", "lamps", "gate", "dispensers",
            "droppers", "note_blocks", "trap_floor", "hidden_stairs", "alarm", "sorter", "farm", "song");
    static final List<String> INSTRUMENTS = List.of("harp", "bell", "flute", "chime", "guitar", "xylophone", "bass",
            "basedrum", "snare", "hat", "iron_xylophone", "cow_bell", "didgeridoo", "bit", "banjo", "pling");
    static final List<String> CONTROL_KINDS = List.of("lever", "button", "pressure_plate", "logic");
    /** Always-on clocks ("every") per world before a new one is built switched off (the owner's cap; value measured later). */
    static final int CLOCK_CAP = 8;

    @Override
    public String name() {
        return "build_mechanism";
    }

    @Override
    public String description() {
        return "Build a WORKING redstone mechanism into the world, wired to the switches the child asked for. "
                + "Use it for anything that MOVES, LIGHTS, SHOOTS or PLAYS with a switch, button, pressure plate or "
                + "lever: doors, lights, gates, dispensers and droppers, note blocks. You choose only WHAT "
                + "(`mechanism`, `controls`, a few options) and WHERE (`at`); the tool works out every block: the "
                + "mechanism's own redstone (pistons, torches, lamps, repeaters) hidden in the wall and floor, and the "
                + "switches where you asked. A datapack it makes reads the switches and powers the mechanism, so no "
                + "wire has to find a way between them. It builds it, then TESTS it by using each control "
                + "for real. If the test fails it takes everything back down and says why; nothing half-working is "
                + "left. Mechanisms: "
                + "piston_door: a flush 2-tall door of the wall's own blocks (or `material`), in the doorway of the "
                + "wall at `at` (its existing doorway, 1 or 2 wide, or a new one). "
                + "iron_door: an iron door (1 or 2 wide) in that doorway. "
                + "For both doors a switch, button or plate OPENS it (shut the rest of the time); on:\"close\" when he "
                + "says the switch CLOSES it. A door shut the rest of the time always gets a way to open it from "
                + "inside. "
                + "lamps: `count` redstone lamps in the building at `at` (or round a spot outside), mounted as `mount` "
                + "says, lit by the switches (`inverted`: lit until switched off). "
                + "gate: the fence gate(s) near `at` (or a new one there) opened by the switches. "
                + "dispensers / droppers: `count` of them at `at` (on the ground, or as `mount` says), loaded with "
                + "`items`, facing `aim`; "
                + "a switch fires them (fireworks: aim up; arrows: aim at a place). "
                + "note_blocks: one note block per entry of `notes` (0-24) on `instrument`, played by the switches "
                + "(a doorbell is one note). "
                + "song: a TUNE (Happy Birthday, a doorbell that plays a tune, a music box, his own tune) played on a "
                + "row of note blocks at `at`, start to end, each time a switch is used: `tune` is the real song's "
                + "notes, one word per beat, `tempo` its speed and `instrument` its sound. "
                + "trap_floor: a hatch of `count` iron trapdoors (1-3 in a row, or 4: two by two) set into the floor "
                + "or the ground at `at`, over a pit dug under it with `under` at the bottom (drop, water or lava); a "
                + "switch or a plate drops the floor away (a pressure plate beside it: whoever steps on it falls in "
                + "as he walks on). "
                + "alarm: once set off (a plate, a tripwire spot, a lever, or a logic control: mob_near for monsters, "
                + "player_near for intruders) it keeps ringing (`notes` on `instrument`, default a bell) and flashing "
                + "`count` lights until its reset switch (a control with reset:true; a button is added if none) is "
                + "pressed. "
                + "sorter: a row of chests near `at` that sorts by itself (no switches: pass controls []): he puts "
                + "things in the first chest (a hopper on top to throw them on), each kind named in `items` goes to its "
                + "own chest (shown in a frame on its front) and everything else to the last chest. "
                + "farm: a crop farm at `at` that harvests itself: his own plantings there (sugar cane, bamboo, a "
                + "field of wheat, carrots, potatoes or beetroots, pumpkin or melon stems) are kept as a farm, or a new "
                + "field of `crop` (rows either side of a water channel, `count` long) is laid out on open ground; what "
                + "is ripe is cut (a crop replanted) into a chest beside it. controls []: it works by itself; a lever "
                + "control: only while the lever is on (\"harvests when I flip a lever\"). "
                + "hidden_stairs: a secret hatch of 2 iron trapdoors in the floor at `at` (\"<house>:inside\": just "
                + "inside the door, running into the room), over stairs down to a small room it digs underneath; a "
                + "switch opens it, and a button in the room opens it from below. "
                + "Remove one with remove_mechanism.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject s = Schemas.object();
        JsonObject mech = new JsonObject();
        mech.addProperty("type", "string");
        JsonArray kinds = new JsonArray();
        MECHANISMS.forEach(kinds::add);
        mech.add("enum", kinds);
        mech.addProperty("description", "Which mechanism. piston_door: a hidden door of the wall's own blocks.");
        s.getAsJsonObject("properties").add("mechanism", mech);
        Schemas.prop(s, "at", "string", At.describe("the mechanism",
                "its front",
                "For a door: the building whose doorway gets it (\"<house>:front\" is its entrance), or \"me:front\" "
                        + "for the wall he is looking at."));
        JsonObject controls = new JsonObject();
        controls.addProperty("type", "array");
        controls.addProperty("maxItems", 4);
        JsonObject item = new JsonObject();
        item.addProperty("type", "object");
        JsonObject props = new JsonObject();
        JsonObject kind = new JsonObject();
        kind.addProperty("type", "string");
        JsonArray ck = new JsonArray();
        CONTROL_KINDS.forEach(ck::add);
        kind.add("enum", ck);
        kind.addProperty("description", "A switch (lever) stays on or off; a button and a pressure plate are only on "
                + "while pressed or stood on.");
        props.add("kind", kind);
        JsonObject cat = new JsonObject();
        cat.addProperty("type", "string");
        cat.addProperty("description", "Where it goes, in the same <thing>:<spot> words: \"<house>:front\" puts it "
                + "outside beside the door, \"<house>:inside\" inside beside it, \"me:here\" where he stands.");
        props.add("at", cat);
        JsonObject tg = new JsonObject();
        tg.addProperty("type", "boolean");
        tg.addProperty("description", "A button or plate that TOGGLES: press once to switch it on and it stays on, "
                + "press again to switch it off (\"opens when I press it and closes when I press it again\").");
        props.add("toggle", tg);
        JsonObject hd = new JsonObject();
        hd.addProperty("type", "boolean");
        hd.addProperty("description", "A SECRET switch: a button (or lever) set low on the nearest wall beside that "
                + "place, where nobody would look, instead of one standing on the floor.");
        props.add("hidden", hd);
        JsonObject os = new JsonObject();
        os.addProperty("type", "boolean");
        os.addProperty("description", "Keep it OUTSIDE the building, beside its door, even when what it works is "
                + "inside (a doorbell's button). Without it, a switch for something inside a building, asked at its "
                + "front, goes just inside the door.");
        props.add("outside", os);
        JsonObject rs = new JsonObject();
        rs.addProperty("type", "boolean");
        rs.addProperty("description", "alarm only: this switch turns the alarm OFF (and a lever left on keeps it "
                + "switched off). Every other switch sets it off. Without one, a button to stop it is added.");
        props.add("reset", rs);
        JsonObject when = new JsonObject();
        when.addProperty("type", "object");
        when.addProperty("description", "Only for kind \"logic\": WHEN it switches on, for what a lever cannot tell "
                + "apart. {\"if\": one of player_near (only the players in `who`, or anyone; \"only me\" is his name), "
                + "mob_near (`who`: the game's own mob ids for a mob the game has, minecraft:creeper, minecraft:zombie...; "
                + "\"monster\" for any monster; wishmob_<id> only for a creature already made. Never sculpt a creature "
                + "for it to watch), paid (`item`, `count`: put in the barrel it places), "
                + "code (`code`: the order of the code buttons it places, e.g. \"2,0,1\"), every (`seconds` apart, on "
                + "for `for_seconds`: a clock), night, day, target_hit (a target block it places; on for `for_seconds`); "
                + "`radius` for the near ones}. A clock past the world's limit is built switched off.");
        props.add("when", when);
        item.add("properties", props);
        JsonArray req = new JsonArray();
        req.add("kind");
        req.add("at");
        item.add("required", req);
        controls.add("items", item);
        controls.addProperty("description", "The switches that work it, one entry each (at least one).");
        s.getAsJsonObject("properties").add("controls", controls);
        Schemas.prop(s, "material", "string", "Optional: what the door is MADE of, a block id (e.g. "
                + "\"minecraft:iron_block\" for a bank vault, \"minecraft:gold_block\"). Leave it out and the door is the "
                + "wall's own block, so it disappears into the wall when shut (a secret door). It must be a plain full "
                + "block a piston can push: not glass, not obsidian, not a chest.");
        JsonObject on = new JsonObject();
        on.addProperty("type", "string");
        JsonArray onv = new JsonArray();
        onv.add("open");
        onv.add("close");
        on.add("enum", onv);
        on.addProperty("description", "What switching it ON (or pressing, or standing on) does: \"open\" (the default) "
                + "or \"close\" (\"a door I can shut with a lever\"). The other way round happens when it is off.");
        s.getAsJsonObject("properties").add("on", on);
        Schemas.prop(s, "count", "integer", "How many lamps, dispensers or droppers (1-12; default 4 lamps, 1 else); "
                + "trap_floor: how many trapdoors (1-4, default 4).");
        Schemas.prop(s, "items", "string", "For dispensers/droppers: what to load, \"<item id>*<count>\" joined with ';' "
                + "(e.g. \"minecraft:arrow*64\", \"minecraft:firework_rocket*32\", \"minecraft:cookie*64\"). For a "
                + "sorter: the things that each get their own chest, joined with ';' (\"minecraft:diamond;"
                + "minecraft:dirt\"), up to " + com.moddingfromamod.redstone.Sorter.MAX + "; everything else goes in "
                + "a last chest.");
        Schemas.prop(s, "crop", "string", "farm: what a new field grows (wheat, carrots, potatoes, beetroots, "
                + "sugar_cane, bamboo, pumpkin, melon); leave it out to keep his own plantings at `at` as the farm.");
        Schemas.prop(s, "aim", "string", "For dispensers/droppers: up, down, north/south/east/west, or a place "
                + "(\"<thing>:<spot>\") to face. Default up.");
        Schemas.list(s, "notes", "For note_blocks: the notes, 0 (low F#) to 24 (high F#), one block each; 12 is "
                + "middle F#. Write them as numbers.", 24);
        Schemas.prop(s, "tune", "string", "song: the notes, one word per beat: a note name (C4, F#4, Bb3; middle C "
                + "is C4), notes together joined by + (C4+E4), - for a rest, :n to hold one n beats (G4:2). Write the "
                + "real melody he named, note for note (at most 25 different notes, 256 beats); it is moved by "
                + "octaves to fit the note blocks.");
        Schemas.prop(s, "tempo", "integer", "song: ticks per beat, 3 (fast) to 12 (slow); default 4 (five beats a "
                + "second).");
        Schemas.prop(s, "loop", "boolean", "song: true plays it over and over while its switch is on and stops "
                + "when it goes off (music while he is in the room, a lever that turns the music on and off; a "
                + "button then turns it on and off); default false: start to end once each time a switch is used.");
        Schemas.prop(s, "instrument", "string", "For note_blocks, song and alarm: harp (default), bell, flute, chime, guitar, "
                + "xylophone, bass, basedrum, snare, hat, iron_xylophone, cow_bell, didgeridoo, bit, banjo, pling.");
        Schemas.prop(s, "new_opening", "boolean", "Doors: cut a NEW doorway in the building's wall nearest `at` (a "
                + "secret passage, a hidden room) instead of using its entrance. Use a compass spot (\"<id>:west\") for "
                + "an outer wall; a room's spot (\"<id>:inside_2\") for the wall between that room and the rest of "
                + "the building (a hidden room's door).");
        Schemas.prop(s, "link", "string", "How the switches reach the mechanism: \"datapack\" (the default: its "
                + "datapack reads them and powers it, nothing to route) or \"wire\" (real redstone wire buried all "
                + "the way, which may not find a way through a busy building).");
        // `look` (thick | flush) is read but not offered: flush is only ever worse (a pillar of wall over each piston on
        // both faces), and the agent took "a secret door has no trim" to mean flush (measured, t081 and t095)
        Schemas.prop(s, "trim", "string", "piston_door: the door is set back in a thick wall where there is room; this is the block its visible surround is made of, "
                + "from the wish's words or the building's style (a vault: minecraft:iron_block; a castle gate: "
                + "minecraft:stone_bricks; a secret door: leave it out, so the surround is the wall's own block and reads as wall).");
        Schemas.prop(s, "mount", "string", "Lamps, dispensers and droppers: how they are mounted, from the wish's words. "
                + "ceiling: set into the ceiling (ceiling lights; a dispenser facing down: a shower, a rain of "
                + "items); pendant: hanging one block under the ceiling; wall: on the walls (lamps: lights on the "
                + "walls at head height; a dispenser: in the wall, firing out of the building: a cannon port, an "
                + "arrow slit); post: a lamp standing on a post (a street lamp, a lantern in the garden); floor: set "
                + "into the floor or the ground (a fountain facing up, lights in a dance floor or a path). Default: "
                + "lamps in a building go in its ceiling, lamps outside on posts; dispensers on the ground. Ceiling, "
                + "pendant and wall cannot be ON until switched off (inverted): use post or floor for that.");
        Schemas.prop(s, "inverted", "boolean", "Lamps and other devices: ON until a switch turns them OFF.");
        Schemas.prop(s, "under", "string", "trap_floor: what is at the bottom of the pit, from the wish's words: "
                + "drop (an empty pit, the default; \"falls in a hole\"), water (\"drops him into water\"; nobody "
                + "is hurt) or lava (\"a lava trap\").");
        Schemas.prop(s, "width", "integer", "Only for a NEW doorway: 1 or 2 wide (default 2). An existing doorway "
                + "keeps its own width.");
        Schemas.required(s, "mechanism", "at", "controls");
        return s;
    }

    @Override
    public ToolResult call(JsonObject args) {
        String mechanism = str(args, "mechanism");
        if (!MECHANISMS.contains(mechanism)) {
            return ToolResult.error("mechanism must be one of " + MECHANISMS + ", not '" + mechanism + "'.");
        }
        String at = str(args, "at");
        if (At.parse(at) == null) {
            return ToolResult.error("at must read \"<thing>:<spot>\" (a building's id, a creature or me), not '"
                    + at + "'.");
        }
        if (mechanism.equals("sorter")) {
            return sorter(at, str(args, "items"));       // no switches: it sorts by itself
        }
        if (mechanism.equals("farm")) {
            // by itself, or a lever beside its chest when he asked to work it with a switch
            JsonElement fc = args.get("controls");
            boolean lever = fc != null && fc.isJsonArray() && fc.getAsJsonArray().size() > 0;
            int fcount = args.has("count") && args.get("count").isJsonPrimitive() ? args.get("count").getAsInt() : 0;
            return farm(at, str(args, "crop"), fcount, lever);
        }
        List<String[]> asked = new ArrayList<>();
        List<String[]> resets = new ArrayList<>();
        JsonElement ce = args.get("controls");
        if (ce == null || !ce.isJsonArray() || ce.getAsJsonArray().isEmpty()) {
            return ToolResult.error("controls needs at least one {kind, at}: a mechanism nobody can switch is no use.");
        }
        for (JsonElement e : ce.getAsJsonArray()) {
            if (!e.isJsonObject()) {
                return ToolResult.error("each control is an object {kind, at}.");
            }
            String k = str(e.getAsJsonObject(), "kind").toLowerCase(Locale.ROOT);
            String a = str(e.getAsJsonObject(), "at");
            if (!CONTROL_KINDS.contains(k)) {
                return ToolResult.error("a control's kind is one of " + CONTROL_KINDS + ", not '" + k + "'.");
            }
            if (At.parse(a) == null) {
                return ToolResult.error("a control's at must read \"<thing>:<spot>\", not '" + a + "'.");
            }
            boolean tog = e.getAsJsonObject().has("toggle") && e.getAsJsonObject().get("toggle").getAsBoolean();
            boolean hid = e.getAsJsonObject().has("hidden") && e.getAsJsonObject().get("hidden").getAsBoolean();
            boolean outs = e.getAsJsonObject().has("outside") && e.getAsJsonObject().get("outside").getAsBoolean();
            boolean rst = e.getAsJsonObject().has("reset") && e.getAsJsonObject().get("reset").getAsBoolean();
            if (rst && !mechanism.equals("alarm")) {
                rst = false;                  // only an alarm has a reset
            }
            if (rst && !(k.equals("button") || k.equals("lever"))) {
                return ToolResult.error("an alarm's reset is a button or a lever.");
            }
            if (rst) {
                resets.add(new String[] {k, a, "", "", "", "reset"});
                continue;
            }
            if (tog && k.equals("lever")) {
                tog = false;                  // a lever already stays where it is put
            }
            if (hid && k.equals("pressure_plate")) {
                return ToolResult.error("a hidden control is a button or a lever on a wall; a pressure plate cannot be one.");
            }
            String whenJson = "";
            if (k.equals("logic")) {
                JsonElement w = e.getAsJsonObject().get("when");
                if (w == null || !w.isJsonObject() || !w.getAsJsonObject().has("if")
                        || !com.moddingfromamod.redstone.Logic.KINDS.contains(w.getAsJsonObject().get("if").getAsString())) {
                    return ToolResult.error("a logic control needs when: {\"if\": one of "
                            + com.moddingfromamod.redstone.Logic.KINDS + ", …}.");
                }
                whenJson = w.toString();
            }
            asked.add(new String[] {k, a, tog ? "toggle" : "", hid ? "hidden" : "", whenJson, outs ? "outside" : ""});
        }
        if (resets.size() > 1) {
            return ToolResult.error("an alarm has one reset switch.");
        }
        if (mechanism.equals("alarm")) {
            if (asked.isEmpty()) {
                return ToolResult.error("an alarm needs at least one switch that sets it off (a plate, a lever, or a "
                        + "logic control such as mob_near), besides its reset.");
            }
            // its reset is always its LAST switch (MechanismDrive marks it, MechanismProof uses it to stop the alarm)
            asked.add(resets.isEmpty() ? new String[] {"button", at, "", "", "", "reset"} : resets.get(0));
        }
        String material = str(args, "material");
        String onArg = str(args, "on").toLowerCase(Locale.ROOT);
        if (!onArg.isEmpty() && !onArg.equals("open") && !onArg.equals("close")) {
            return ToolResult.error("on is \"open\" or \"close\".");
        }
        boolean opens = !onArg.equals("close");
        int count = args.has("count") && args.get("count").isJsonPrimitive() ? args.get("count").getAsInt() : 0;
        if (count < 0 || count > 12) {
            return ToolResult.error("count is 1 to 12.");
        }
        String items = str(args, "items");
        String itemsWhy = itemsProblem(items);
        if (itemsWhy != null) {
            return ToolResult.error(itemsWhy);
        }
        List<Integer> notes = new ArrayList<>();
        if (args.has("notes") && args.get("notes").isJsonArray()) {
            for (JsonElement n : args.getAsJsonArray("notes")) {
                try {
                    notes.add(Integer.parseInt(n.getAsString().trim()));
                } catch (RuntimeException e) {
                    return ToolResult.error("notes are numbers from 0 to 24, not '" + n + "'.");
                }
            }
        }
        String instrument = str(args, "instrument").isEmpty() ? (mechanism.equals("alarm") ? "bell" : "harp")
                : str(args, "instrument").toLowerCase(Locale.ROOT);
        if (!INSTRUMENTS.contains(instrument)) {
            return ToolResult.error("instrument is one of " + INSTRUMENTS + ".");
        }
        boolean songLoop = false;
        if (mechanism.equals("song")) {
            com.moddingfromamod.redstone.Tune tune = com.moddingfromamod.redstone.Tune.parse(str(args, "tune"));
            if (!tune.ok()) {
                return ToolResult.error("tune: " + tune.why() + ".");
            }
            int tempo = args.has("tempo") && args.get("tempo").isJsonPrimitive() ? args.get("tempo").getAsInt() : 4;
            if (tempo < 3 || tempo > 12) {
                return ToolResult.error("tempo is 3 (fast) to 12 (slow) ticks a beat.");
            }
            if (tune.beats().size() * tempo > 1600) {
                return ToolResult.error("that tune plays for " + tune.beats().size() * tempo / 20 + " seconds; a "
                        + "song plays for at most 80: a faster tempo, or the part he knows best.");
            }
            items = str(args, "tune");          // the song's tune rides in items, its tempo in count (Spec)
            count = tempo;
            if (args.has("loop") && args.get("loop").isJsonPrimitive() && args.get("loop").getAsBoolean()) {
                songLoop = true;                // rides in Spec.under (a song has no pit under it)
                for (String[] a : asked) {
                    if ("button".equals(a[0])) {
                        a[2] = "toggle";        // a button turns looping music on, and off again
                    }
                }
            }
            notes = new ArrayList<>(tune.pitches());
        }
        boolean inverted = args.has("inverted") && args.get("inverted").isJsonPrimitive()
                && args.get("inverted").getAsBoolean();
        boolean newOpening = args.has("new_opening") && args.get("new_opening").isJsonPrimitive()
                && args.get("new_opening").getAsBoolean();
        String link = str(args, "link").toLowerCase(Locale.ROOT);
        if (!link.isEmpty() && !link.equals("datapack") && !link.equals("wire")) {
            return ToolResult.error("link is \"datapack\" (the default) or \"wire\".");
        }
        String mount = str(args, "mount").toLowerCase(Locale.ROOT);
        try {
            com.moddingfromamod.redstone.Mounts.Mount.parse(mount);
        } catch (IllegalArgumentException e) {
            return ToolResult.error(e.getMessage() + ".");
        }
        String look = str(args, "look").toLowerCase(Locale.ROOT);
        if (!look.isEmpty() && !look.equals("thick") && !look.equals("flush")) {
            return ToolResult.error("look is \"thick\" (set back in a thick wall: the default where it fits) or "
                    + "\"flush\" (in the wall itself).");
        }
        String under = str(args, "under").toLowerCase(Locale.ROOT);
        if (!under.isEmpty() && com.moddingfromamod.redstone.TrapFloor.Under.parse(under) == null) {
            return ToolResult.error("under is \"drop\", \"water\" or \"lava\".");
        }
        if (songLoop) {
            under = "loop";
        }
        String trim = str(args, "trim");
        if (!trim.isEmpty() && !trim.contains(":")) {
            trim = "minecraft:" + trim;
        }
        Spec spec = new Spec(mechanism, at, asked, 0, material, opens, count, items, str(args, "aim"), notes,
                instrument, inverted, newOpening, !link.equals("wire"), mount, look, trim, under);
        int width = args.has("width") && args.get("width").isJsonPrimitive() ? args.get("width").getAsInt() : 2;
        if (width != 1 && width != 2) {
            return ToolResult.error("width is 1 or 2.");
        }

        // a building still going up would lay its blocks over the mechanism: wait for it first (up to 30 s)
        for (int i = 0; i < 150 && AgentBridge.onServer(com.moddingfromamod.builder.Builder::anyBuilding, 5_000L); i++) {
            try {
                Thread.sleep(200);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        // 1-3: resolve, plan and place on the server thread
        Built built;
        try {
            Spec sp = new Spec(spec.mechanism(), spec.at(), spec.asked(), width, spec.material(), spec.opens(),
                    spec.count(), spec.items(), spec.aim(), spec.notes(), spec.instrument(), spec.inverted(),
                    spec.newOpening(), spec.linked(), spec.mount(), spec.look(), spec.trim(), spec.under());
            built = AgentBridge.onServer(() -> buildOnServer(sp), 30_000L);
        } catch (RuntimeException e) {
            return ToolResult.error("Could not build it: " + e.getMessage());
        }
        if (built.error != null) {
            return built.error;
        }
        // 3b: a driven mechanism: the world's redstone engine must be running (installed once per world)
        if (built.plan.linked()) {
            String why = com.moddingfromamod.redstone.MechanismDrive.ensureEngine();
            if (why != null) {
                undoDriven(built);
                return ToolResult.error("Built it, but " + why + ", so it was taken back down and the world is as it "
                        + "was. Try again, or link \"wire\".");
            }
        }
        // 4: prove it, off the server thread (it waits for the game to tick)
        MechanismProof.Result proof = com.moddingfromamod.redstone.MechanismDrive.song(built.plan)
                ? MechanismProof.prove(built.level, built.plan, 1, 120 + 5 * built.plan.controls().size() * 80)
                : MechanismProof.prove(built.level, built.plan);
        if (!proof.ok()) {
            String drive = built.plan.linked() ? AgentBridge.onServer(
                    () -> com.moddingfromamod.redstone.MechanismDrive.describe(built.level, built.id, built.plan), 5_000L)
                    : "";
            undoDriven(built);
            return ToolResult.error("Built it, TESTED it, and it did not work, so it was taken back down and the world is "
                    + "as it was. What failed: " + proof.why() + drive + ". Try a different spot or control, or tell the "
                    + "child this one could not be made here.");
        }
        String id = AgentBridge.onServer(() -> {
            String fresh = built.id != null ? built.id : MechanismStore.freshId(built.level, mechanism);
            List<BlockPos> controls = built.plan.controls().stream().map(c -> LevelView.bp(c.use())).toList();
            MechanismStore.put(built.level, new MechanismStore.Entry(fresh, mechanism, built.owner,
                    built.level.dimension().location().toString(), built.summary, built.placed, controls, built.logic));
            return fresh;
        }, 30_000L);
        StringBuilder b = new StringBuilder();
        b.append("Built and TESTED '").append(id).append("': ").append(built.summary).append('\n');
        for (int i = 0; i < built.plan.controls().size(); i++) {
            Control c = built.plan.controls().get(i);
            String w = i < built.where.size() ? built.where.get(i) : "";
            b.append("- a ").append(c.kind().replace('_', ' ')).append(" at ").append(c.use().x()).append(' ')
                    .append(c.use().y()).append(' ').append(c.use().z())
                    .append(w.isEmpty() ? "" : ": " + w).append('\n');
        }
        b.append("Test: ").append(String.join("; ", proof.steps())).append('\n');
        built.plan.notes().forEach(n -> b.append("Note: ").append(n).append('\n'));
        if (built.plan.linked()) {
            b.append("TELL HIM where each switch is, in the words above, and that he can pick a switch up and put it "
                    + "down anywhere near the mechanism to move it there.\n");
            b.append("Driven by the redstone engine (datapack '").append(com.moddingfromamod.redstone.RedstoneScript.ENGINE)
                    .append("'): no wire runs from the switches; the engine reads them and powers the mechanism's own "
                            + "redstone. Its parts are marked: tag ").append(com.moddingfromamod.redstone.RedstoneScript.inTag(id, 0))
                    .append(" (and .1, .2…) at each switch, ").append(com.moddingfromamod.redstone.RedstoneScript.outTag(id))
                    .append(" where its power arrives.\n");
        }
        b.append(built.shutAtRest ? "It is SHUT now; a switch on (or a press) opens it."
                        : built.plan.kind().equals("piston_door") || built.plan.kind().equals("iron door")
                        ? "It is OPEN now; a switch on shuts it." : "It is in its resting state now.")
                .append(" Tell the child which switch does what. remove_mechanism id '").append(id)
                .append("' takes it all back out.");
        return ToolResult.ok(b.toString());
    }

    /**
     * A sorter ({@link com.moddingfromamod.redstone.Sorter}): no switches; a row of chests, the way in first, a chest for
     * each kind he named with its frame, the last for everything else. Placed, TESTED with one of each kind and one thing
     * of none (taken back out after), and stored with its sorting as the mechanism's logic.
     */
    ToolResult sorter(String at, String itemsArg) {
        List<String> kinds = new ArrayList<>();
        for (String part : itemsArg.split("[;,]")) {
            String id = part.trim().toLowerCase(Locale.ROOT);
            int star = id.indexOf('*');
            if (star >= 0) {
                id = id.substring(0, star).trim();
            }
            if (id.isEmpty()) {
                continue;
            }
            if (!id.contains(":")) {
                id = "minecraft:" + id;
            }
            net.minecraft.resources.ResourceLocation rl = net.minecraft.resources.ResourceLocation.tryParse(id);
            if (rl == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(rl)
                    || id.equals("minecraft:air")) {
                return ToolResult.error("'" + part.trim() + "' is not an item: items lists the item ids to sort, joined "
                        + "with ';' (\"minecraft:diamond;minecraft:dirt\").");
            }
            if (!kinds.contains(id)) {
                kinds.add(id);
            }
        }
        if (kinds.isEmpty()) {
            return ToolResult.error("A sorter needs items: the things that each get their own chest, joined with ';' "
                    + "(\"minecraft:diamond;minecraft:dirt\"); everything else goes in a last chest.");
        }
        record Made(ServerLevel level, List<MechanismWorld.Placed> placed, com.moddingfromamod.redstone.Sorter.Plan plan,
                    String owner, String id) {
        }
        Object r;
        try {
            r = AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                ServerPlayer player = com.moddingfromamod.agent.ActingChild.of(server);
                if (player == null) {
                    return ToolResult.noPlayerOnline("Nobody is in the world to build it for.");
                }
                PlaceFinder.Place place = PlaceFinder.find(server, player, at,
                        com.moddingfromamod.builder.BuildSpots.FRONT);
                if (!place.ok()) {
                    return ToolResult.error("Could not find " + at + ": " + place.why());
                }
                ServerLevel level = place.level();
                LevelView view = new LevelView(level);
                BlockPos feet = place.block();
                RsDir in;
                if ("building".equals(place.kind())) {
                    in = snap(place.ox() - (feet.getX() + 0.5), place.oz() - (feet.getZ() + 0.5));
                } else {
                    double rot = Math.toRadians(player.getYRot());
                    in = snap(-Math.sin(rot), Math.cos(rot));
                }
                var plan = com.moddingfromamod.redstone.Sorter.plan(view, LevelView.rs(feet).up(-1), in, kinds.size());
                if (!plan.ok()) {
                    return ToolResult.error("No sorter could go at " + at + ": " + plan.why() + ". Try another spot.");
                }
                // nothing of anyone's may be in the way: another mechanism keeps its cells clear
                Set<RsPos> clear = MechanismStore.keepClear(level);
                for (com.moddingfromamod.redstone.RsCell c : plan.cells()) {
                    if (clear.contains(c.pos())) {
                        return ToolResult.error("Another mechanism stands where the sorter would go at " + at
                                + ". Try another spot.");
                    }
                }
                List<MechanismWorld.Placed> placed = MechanismWorld.place(level, new MechanismPlan("sorter",
                        plan.cells(), List.of(), List.of(), List.of(), new ArrayList<>(), null));
                net.minecraft.core.Direction front = net.minecraft.core.Direction.byName(plan.front().id());
                for (int i = 0; i < plan.chests().size(); i++) {
                    com.moddingfromamod.redstone.SorterRun.hang(level, LevelView.bp(plan.chests().get(i)), front,
                            kinds.get(i));
                }
                // the id is held at once, so a second mechanism built at the same moment cannot mint it too
                String mid = MechanismStore.freshId(level, "sorter");
                MechanismStore.put(level, new MechanismStore.Entry(mid, "sorter", player.getGameProfile().getName(),
                        level.dimension().location().toString(), "", placed, List.of(), new JsonArray()));
                return new Made(level, placed, plan, player.getGameProfile().getName(), mid);
            }, 30_000L);
        } catch (RuntimeException e) {
            return ToolResult.error("Could not build it: " + e.getMessage());
        }
        if (r instanceof ToolResult tr) {
            return tr;
        }
        Made m = (Made) r;
        net.minecraft.core.Direction front = net.minecraft.core.Direction.byName(m.plan().front().id());
        List<BlockPos> chests = m.plan().chests().stream().map(LevelView::bp).toList();
        BlockPos in = LevelView.bp(m.plan().input()), rest = LevelView.bp(m.plan().rest());
        JsonObject logic = com.moddingfromamod.redstone.SorterRun.json(chests, kinds, in, rest, front);
        // TEST it: one of each kind and one of none in the way in; each must reach its own chest
        String other = java.util.stream.Stream.of("minecraft:stick", "minecraft:cobblestone", "minecraft:feather")
                .filter(x -> !kinds.contains(x)).findFirst().orElseThrow();
        String why = AgentBridge.onServer(() -> {
            if (!(m.level().getBlockEntity(in) instanceof net.minecraft.world.Container c)) {
                return "the way-in chest is missing";
            }
            for (int i = 0; i <= kinds.size(); i++) {
                String id = i < kinds.size() ? kinds.get(i) : other;
                c.setItem(i, new net.minecraft.world.item.ItemStack(
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.ResourceLocation.parse(id))));
            }
            return null;
        }, 10_000L);
        java.util.function.Supplier<String> sorted = () -> AgentBridge.onServer(() -> {
            for (int i = 0; i <= kinds.size(); i++) {
                BlockPos to = i < kinds.size() ? chests.get(i) : rest;
                String id = i < kinds.size() ? kinds.get(i) : other;
                if (!(m.level().getBlockEntity(to) instanceof net.minecraft.world.Container c)) {
                    return "a chest is missing";
                }
                boolean has = false;
                for (int k = 0; k < c.getContainerSize(); k++) {
                    has |= !c.getItem(k).isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM
                            .getKey(c.getItem(k).getItem()).toString().equals(id);
                }
                if (!has) {
                    return id + " did not reach " + (i < kinds.size() ? "its chest" : "the everything-else chest");
                }
            }
            return null;
        }, 10_000L);
        if (why == null) {
            // the sorter runs as a mechanism's logic, so it has to be stored to run; it is taken out again on failure
            AgentBridge.onServer(() -> {
                JsonArray la = new JsonArray();
                la.add(logic);
                MechanismStore.put(m.level(), new MechanismStore.Entry(m.id(), "sorter", m.owner(),
                        m.level().dimension().location().toString(), "", m.placed(), List.of(), la));
                return null;
            }, 10_000L);
            String last = inGame(m.level(), 120, sorted, w -> w == null);
            why = last == null ? null : "it did not sort in time";
        }
        // the test's things come back out, whatever happened
        AgentBridge.onServer(() -> {
            for (BlockPos p : java.util.stream.Stream.concat(java.util.stream.Stream.of(in, rest), chests.stream())
                    .toList()) {
                if (m.level().getBlockEntity(p) instanceof net.minecraft.world.Container c) {
                    c.clearContent();
                }
            }
            return null;
        }, 10_000L);
        if (why != null) {
            String w = why;
            AgentBridge.onServer(() -> {
                MechanismStore.remove(m.level(), m.id());
                com.moddingfromamod.redstone.SorterRun.unhang(m.level(), chests);
                MechanismWorld.takeBack(m.level(), m.placed());
                return null;
            }, 30_000L);
            return ToolResult.error("Built a sorter, TESTED it, and it did not work (" + w + "), so it was taken back "
                    + "down. Try another spot.");
        }
        String summary = "a sorter of " + kinds.size() + " chest(s) (" + String.join(", ", kinds.stream()
                .map(k -> k.replace("minecraft:", "").replace('_', ' ')).toList()) + ") and one for everything else; "
                + "the way in is the chest at " + where(LevelView.rs(in)) + " with a hopper on top";
        AgentBridge.onServer(() -> {
            JsonArray la = new JsonArray();
            la.add(logic);
            MechanismStore.put(m.level(), new MechanismStore.Entry(m.id(), "sorter", m.owner(),
                    m.level().dimension().location().toString(), summary, m.placed(), List.of(), la));
            return null;
        }, 10_000L);
        return ToolResult.ok("Built and TESTED '" + m.id() + "': " + summary + ". Test: one of each kind and one other "
                + "thing went into the way in, and each reached its own chest. Each sorted chest shows its kind in an "
                + "item frame on its front: TELL HIM to put things in the first chest (or throw them on the hopper on "
                + "top), and that changing what a frame shows changes what that chest takes. remove_mechanism id '"
                + m.id() + "' takes it back out and gives back what is in its chests.");
    }

    /**
     * A farm ({@link com.moddingfromamod.redstone.Farm}): his own plantings near {@code at} adopted, or a new field laid
     * out; a chest with a hopper beside it, and a lever when he asked for one. Placed, TESTED (a plant made ripe stands
     * in for time; it must be cut and reach the chest), put back as it was, and stored with its keeping as the
     * mechanism's logic.
     */
    ToolResult farm(String at, String cropArg, int count, boolean lever) {
        com.moddingfromamod.redstone.Farm.Crop want = com.moddingfromamod.redstone.Farm.crop(cropArg);
        if (cropArg != null && !cropArg.isBlank() && want == null) {
            return ToolResult.error("'" + cropArg + "' is not a crop a farm grows: crop is one of wheat, carrots, "
                    + "potatoes, beetroots, sugar_cane, bamboo, pumpkin, melon.");
        }
        record Made(ServerLevel level, List<MechanismWorld.Placed> placed, com.moddingfromamod.redstone.Farm.Plan plan,
                    String owner, String id) {
        }
        Object r;
        try {
            r = AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                ServerPlayer player = com.moddingfromamod.agent.ActingChild.of(server);
                if (player == null) {
                    return ToolResult.noPlayerOnline("Nobody is in the world to build it for.");
                }
                PlaceFinder.Place place = PlaceFinder.find(server, player, at,
                        com.moddingfromamod.builder.BuildSpots.FRONT);
                if (!place.ok()) {
                    return ToolResult.error("Could not find " + at + ": " + place.why());
                }
                ServerLevel level = place.level();
                LevelView view = new LevelView(level);
                BlockPos feet = place.block();
                RsDir in;
                if ("building".equals(place.kind())) {
                    in = snap(place.ox() - (feet.getX() + 0.5), place.oz() - (feet.getZ() + 0.5));
                } else {
                    double rot = Math.toRadians(player.getYRot());
                    in = snap(-Math.sin(rot), Math.cos(rot));
                }
                RsPos ground = LevelView.rs(feet).up(-1);
                // his own plantings there come first: a farm made of what he planted
                var plan = com.moddingfromamod.redstone.Farm.adopt(view, ground, want, lever);
                if (plan == null) {
                    plan = com.moddingfromamod.redstone.Farm.field(view, ground, in,
                            want != null ? want : com.moddingfromamod.redstone.Farm.Crop.WHEAT, count > 0 ? count : 7,
                            lever);
                }
                if (!plan.ok()) {
                    return ToolResult.error("No farm could go at " + at + ": " + plan.why() + ". Try another spot.");
                }
                Set<RsPos> clear = MechanismStore.keepClear(level);
                for (com.moddingfromamod.redstone.RsCell c : plan.cells()) {
                    if (clear.contains(c.pos())) {
                        return ToolResult.error("Another mechanism stands where the farm would go at " + at
                                + ". Try another spot.");
                    }
                }
                List<MechanismWorld.Placed> placed = MechanismWorld.place(level, new MechanismPlan("farm",
                        plan.cells(), List.of(), List.of(), List.of(), new ArrayList<>(), null));
                // the id is held at once, so a second mechanism built at the same moment cannot mint it too
                String mid = MechanismStore.freshId(level, "farm");
                MechanismStore.put(level, new MechanismStore.Entry(mid, "farm", player.getGameProfile().getName(),
                        level.dimension().location().toString(), "", placed, List.of(), new JsonArray()));
                return new Made(level, placed, plan, player.getGameProfile().getName(), mid);
            }, 30_000L);
        } catch (RuntimeException e) {
            return ToolResult.error("Could not build it: " + e.getMessage());
        }
        if (r instanceof ToolResult tr) {
            return tr;
        }
        Made m = (Made) r;
        var plan = m.plan();
        List<BlockPos> plants = plan.plants().stream().map(LevelView::bp).toList();
        BlockPos chest = LevelView.bp(plan.chest());
        BlockPos lv = plan.lever() == null ? null : LevelView.bp(plan.lever());
        JsonObject logic = com.moddingfromamod.redstone.FarmRun.json(plan.crop(), plants, chest, lv);
        // TEST it: up to three plants made ripe (standing in for time; a carrot may give back only its replant),
        // switched on if it has a lever; they must be cut and the harvest reach the chest. Everything it touched is put
        // back after: his plants as they were, the chest empty
        List<BlockPos> tps = plants.subList(0, Math.min(3, plants.size()));
        BlockPos tp = tps.get(0);
        java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = AgentBridge.onServer(() -> {
            java.util.Map<BlockPos, net.minecraft.world.level.block.state.BlockState> b = new java.util.HashMap<>();
            for (BlockPos q : tps) {
                for (int dy = 0; dy <= 3; dy++) {
                    b.putIfAbsent(q.above(dy), m.level().getBlockState(q.above(dy)));
                }
                for (net.minecraft.core.Direction d : net.minecraft.core.Direction.Plane.HORIZONTAL) {
                    b.putIfAbsent(q.relative(d), m.level().getBlockState(q.relative(d)));
                }
            }
            // every state is taken before any plant is ripened (they are each other's neighbours)
            tps.forEach(q -> com.moddingfromamod.redstone.FarmRun.ripen(m.level(), q, plan.crop()));
            if (lv != null) {
                var ls = m.level().getBlockState(lv);
                if (ls.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) {
                    m.level().setBlock(lv, ls.setValue(
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, true), 3);
                }
            }
            // the test keeps only the test plant, so nothing else of his ripe is cut into a chest that is emptied after
            JsonArray la = new JsonArray();
            la.add(com.moddingfromamod.redstone.FarmRun.json(plan.crop(), tps, chest, lv));
            MechanismStore.put(m.level(), new MechanismStore.Entry(m.id(), "farm", m.owner(),
                    m.level().dimension().location().toString(), "", m.placed(), List.of(), la));
            return b;
        }, 10_000L);
        java.util.function.Supplier<Boolean> reached = () -> AgentBridge.onServer(() ->
                m.level().getBlockEntity(chest) instanceof net.minecraft.world.Container c && !c.isEmpty(), 10_000L);
        boolean worked = inGame(m.level(), 120, reached, hit -> hit);
        AgentBridge.onServer(() -> {
            if (m.level().getBlockEntity(chest) instanceof net.minecraft.world.Container c) {
                c.clearContent();
            }
            // top down, so a stalk does not break itself putting back
            before.entrySet().stream().sorted((a, b) -> b.getKey().getY() - a.getKey().getY())
                    .forEach(e -> m.level().setBlock(e.getKey(), e.getValue(), 2));
            if (lv != null) {
                var ls = m.level().getBlockState(lv);
                if (ls.hasProperty(net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED)) {
                    m.level().setBlock(lv, ls.setValue(
                            net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED, false), 3);
                }
            }
            // anything that fell loose while testing is picked up
            m.level().getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class,
                    new net.minecraft.world.phys.AABB(tp).inflate(5)).forEach(net.minecraft.world.entity.Entity::discard);
            if (!worked) {
                MechanismStore.remove(m.level(), m.id());
                MechanismWorld.takeBack(m.level(), m.placed());
            }
            return null;
        }, 30_000L);
        if (!worked) {
            return ToolResult.error("Built a farm, TESTED it (a ripe " + plan.crop().plain() + " was not cut into the "
                    + "chest in time), so it was taken back down. Try another spot.");
        }
        String what = plan.crop().plain();
        String summary = (plan.adopted() ? "his own " + plan.plants().size() + " " + what + " kept as a farm"
                : "a new field of " + plan.plants().size() + " " + what + " either side of a water channel")
                + "; what is ripe is cut " + (lv != null ? "while its lever at " + where(plan.lever()) + " is on"
                : "by itself as it grows") + (plan.crop().way == com.moddingfromamod.redstone.Farm.Way.CROP
                ? " and replanted" : "") + ", and goes into the chest at " + where(plan.chest())
                + " (a hopper on top)";
        AgentBridge.onServer(() -> {
            JsonArray la = new JsonArray();
            la.add(logic);
            MechanismStore.put(m.level(), new MechanismStore.Entry(m.id(), "farm", m.owner(),
                    m.level().dimension().location().toString(), summary, m.placed(), List.of(), la));
            return null;
        }, 10_000L);
        return ToolResult.ok("Built and TESTED '" + m.id() + "': " + summary + ". Test: a ripe " + what + " was cut and "
                + "reached the chest (and was put back). TELL HIM where the chest is"
                + (lv != null ? " and that the lever by it harvests" : "") + "; crops grow at the game's own pace. "
                + "remove_mechanism id '" + m.id() + "' takes it back out and gives back what is in its chest.");
    }

    static DevicePlanner devicePlanner(boolean driven) {
        return driven ? DeviceModule::planDriven : DeviceModule::plan;
    }

    /** Wired (a bus) or driven (a feed per device): the same arguments either way. */
    interface DevicePlanner {
        DeviceModule.Result plan(com.moddingfromamod.redstone.WorldView w, String kind, List<DeviceModule.Device> devices,
                                 boolean follows, Set<RsPos> foreign, List<String> notes);
    }

    /** Takes a mechanism back down after a failure, its markers and datapack included. */
    static void undoDriven(Built built) {
        AgentBridge.onServer(() -> {
            MechanismWorld.takeBack(built.level, built.placed);
            if (built.id != null) {
                com.moddingfromamod.redstone.MechanismDrive.unmark(built.level, built.id);
                MechanismStore.release(built.id);
            }
            return null;
        }, 60_000L);
    }

    /** What the server-thread half made: the plan, what it placed, or the error to return. */
    static final class Built {
        ServerLevel level;
        MechanismPlan plan;
        List<MechanismWorld.Placed> placed;
        String owner = "", summary = "";
        ToolResult error;
        boolean shutAtRest;
        /** A driven mechanism's id, chosen when its markers were put (null for a wired one). */
        String id;
        /** Where each control is, in a child's words (empty for a logic rule). */
        List<String> where = new ArrayList<>();
        com.google.gson.JsonArray logic = new com.google.gson.JsonArray();

        static Built fail(ToolResult r) {
            Built b = new Built();
            b.error = r;
            return b;
        }
    }

    /** Everything the agent asked for, parsed. */
    record Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens,
                int count, String items, String aim, List<Integer> notes, String instrument, boolean inverted,
                boolean newOpening, boolean linked, String mount, String look, String trim, String under) {
        Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens, int count,
             String items, String aim, List<Integer> notes, String instrument, boolean inverted, boolean newOpening,
             boolean linked, String mount, String look, String trim) {
            this(mechanism, at, asked, width, material, opens, count, items, aim, notes, instrument, inverted,
                    newOpening, linked, mount, look, trim, "");
        }
        Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens, int count,
             String items, String aim, List<Integer> notes, String instrument, boolean inverted, boolean newOpening,
             boolean linked, String mount) {
            this(mechanism, at, asked, width, material, opens, count, items, aim, notes, instrument, inverted,
                    newOpening, linked, mount, "", "");
        }
        Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens, int count,
             String items, String aim, List<Integer> notes, String instrument, boolean inverted, boolean newOpening,
             boolean linked) {
            this(mechanism, at, asked, width, material, opens, count, items, aim, notes, instrument, inverted,
                    newOpening, linked, "");
        }
        Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens, int count,
             String items, String aim, List<Integer> notes, String instrument, boolean inverted, boolean newOpening) {
            this(mechanism, at, asked, width, material, opens, count, items, aim, notes, instrument, inverted,
                    newOpening, true);
        }
        Spec(String mechanism, String at, List<String[]> asked, int width, String material, boolean opens, int count,
             String items, String aim, List<Integer> notes, String instrument, boolean inverted) {
            this(mechanism, at, asked, width, material, opens, count, items, aim, notes, instrument, inverted, false);
        }
    }

    static Built buildOnServer(String mechanism, String at, List<String[]> asked, int width, String wanted,
                               boolean opens) {
        return buildOnServer(new Spec(mechanism, at, asked, width, wanted, opens, 0, "", "", List.of(), "harp", false));
    }

    static Built buildOnServer(Spec spec) {
        List<String[]> asked = spec.asked();
        var server = AgentBridge.serverOrNull();
        ServerPlayer player = com.moddingfromamod.agent.ActingChild.of(server);
        if (player == null) {
            return Built.fail(ToolResult.noPlayerOnline("Nobody is in the world to build it for."));
        }
        PlaceFinder.Place place = PlaceFinder.find(server, player, spec.at(), com.moddingfromamod.builder.BuildSpots.FRONT);
        if (!place.ok()) {
            return Built.fail(ToolResult.error("Could not find " + spec.at() + ": " + place.why()));
        }
        ServerLevel level = place.level();
        LevelView view = new LevelView(level);
        BlockPos feet = place.block();
        RsPos start;
        RsDir in;
        if ("building".equals(place.kind())) {
            start = LevelView.rs(feet);
            in = snap(place.ox() - (feet.getX() + 0.5), place.oz() - (feet.getZ() + 0.5));
        } else {
            // a body (him, a creature): the wall he is looking at, from where he stands
            start = LevelView.rs(player.blockPosition());
            double r = Math.toRadians(player.getYRot());
            in = snap(-Math.sin(r), Math.cos(r));
        }
        int[] box = place.buildId() == null ? null : PlaceFinder.buildingBox(place.buildId());
        boolean isDoor = spec.mechanism().equals("piston_door") || spec.mechanism().equals("iron_door");
        Doorway.Found door = null;
        if (isDoor) {
            door = box != null ? Doorway.inBuilding(view, box, start, spec.width(), spec.newOpening(),
                    spec.mechanism().equals("iron_door") ? 1 : 4)
                    : Doorway.find(view, start, in, spec.width());
            if (!door.ok()) {
                // a door already set back in that wall fills the room behind it, so no doorway is found there: say
                // which mechanism stands there rather than that the wall has no room
                BlockPos s0 = LevelView.bp(start);
                String owner = MechanismStore.all(level).stream()
                        .filter(e -> e.journal().stream().anyMatch(pl -> pl.pos().distManhattan(s0) <= 4))
                        .map(MechanismStore.Entry::id).findFirst().orElse(null);
                if (owner != null) {
                    return Built.fail(ToolResult.error("'" + owner + "' is already there. To change it, remove_mechanism '"
                            + owner + "' first and build the new one; or pick another wall or spot. Nothing was built."));
                }
                return Built.fail(ToolResult.error("No door could go there: " + door.why() + "."));
            }
        } else if (box != null) {
            Doorway.Found d = Doorway.inBuilding(view, box, start, 2);
            door = d.ok() ? d : null;     // only to put switches "at the door"
        }
        RsPos ground = LevelView.rs(feet).up(-1);
        List<String> notesBefore = new ArrayList<>();
        Module module;
        String summary;
        boolean shutAtRest = false;
        RsPos centre;
        List<RsPos> trapSwitches = null;      // a trap floor's switch spots, on the way in
        List<RsPos> stairsBelow = null;       // hidden stairs: where the button in the room below goes
        java.util.Set<RsPos> trapHatch = java.util.Set.of();
        String wall = door == null ? null : door.wallBlock();
        switch (spec.mechanism()) {
            case "piston_door" -> {
                String towerTop = conducts(level, wall) ? wall : "minecraft:stone";
                String material = wall;
                if (!spec.material().isEmpty()) {
                    String why = doorBlockProblem(level, spec.material());
                    if (why != null) {
                        return Built.fail(ToolResult.error("The door cannot be made of " + spec.material() + ": " + why
                                + ". Leave material out for the wall's own block, or pick a plain full block."));
                    }
                    material = spec.material().contains(":") ? spec.material() : "minecraft:" + spec.material();
                } else if (doorBlockProblem(level, wall) != null) {
                    material = towerTop;           // a glass wall: the door is stone rather than nothing
                }
                String why = "flush".equals(spec.look()) ? null : thickProblem(view, door.frame(), door.width(), box);
                if (!spec.trim().isEmpty() && why == null) {
                    String bad = doorBlockProblem(level, spec.trim());
                    if (bad != null) {
                        return Built.fail(ToolResult.error("The surround cannot be made of " + spec.trim() + ": " + bad
                                + ". Leave trim out for the wall's own block."));
                    }
                }
                if (why == null) {
                    module = PistonDoor.thick(door.frame(), door.width(), material, towerTop, wall, spec.opens(),
                            spec.trim());
                } else {
                    module = PistonDoor.plan(door.frame(), door.width(), material, towerTop, wall, spec.opens());
                    if ("thick".equals(spec.look())) {
                        notesBefore.add("it is flush in the wall, not set back: " + why);
                    }
                }
                shutAtRest = spec.opens();
                summary = "a hidden piston door " + door.width() + " wide and 2 tall in the "
                        + (door.existing() ? "doorway" : "new doorway") + " at " + where(door.frame().origin())
                        + ", made of " + material;
                centre = door.frame().origin();
            }
            case "iron_door" -> {
                List<DeviceModule.Device> devs = new ArrayList<>();
                for (int u = 0; u < door.width(); u++) {
                    devs.add(Devices.ironDoor(door.frame().at(u, 0, 0), door.frame().in(), u == 1));
                }
                DeviceModule.Result r = devicePlanner(spec.linked())
                        .plan(view, "iron door", devs, spec.opens(), keep(level, view, devs),
                        new ArrayList<>(List.of("an iron door: " + (spec.opens() ? "switched on (or pressed) it OPENS"
                                : "switched on it CLOSES"))));
                if (!r.ok()) {
                    return Built.fail(ToolResult.error("The iron door could not be wired: " + r.why() + "."));
                }
                module = r.module();
                shutAtRest = spec.opens();
                summary = "an iron door " + door.width() + " wide in the " + (door.existing() ? "doorway" : "new doorway")
                        + " at " + where(door.frame().origin());
                centre = door.frame().origin();
            }
            case "trap_floor" -> {
                // outside a building (its front, a side) the hatch runs away from it; inside, into the room
                boolean outside = box != null && (start.x() < box[0] || start.x() > box[3] || start.z() < box[2]
                        || start.z() > box[5]);
                RsDir along = outside ? in.opposite() : in;
                int n = spec.count() > 0 ? Math.min(spec.count(), com.moddingfromamod.redstone.TrapFloor.MAX) : 4;
                com.moddingfromamod.redstone.TrapFloor.Under under =
                        com.moddingfromamod.redstone.TrapFloor.Under.parse(spec.under());
                com.moddingfromamod.redstone.TrapFloor.Plan tp =
                        com.moddingfromamod.redstone.TrapFloor.plan(view, ground, along, n, under);
                if (!tp.ok()) {
                    return Built.fail(ToolResult.error("No trap floor could go at " + spec.at() + ": " + tp.why()
                            + ". Try another spot."));
                }
                DeviceModule.Result r = devicePlanner(spec.linked()).plan(view, "trap floor", tp.devices(), true,
                        keep(level, view, tp.devices()), new ArrayList<>(List.of("a trap floor: switched on (or "
                                + "stood on) the trapdoors drop open")));
                if (!r.ok()) {
                    return Built.fail(ToolResult.error("The trap floor could not be wired: " + r.why()
                            + ". Try fewer trapdoors, or another spot."));
                }
                List<com.moddingfromamod.redstone.RsCell> cells = new ArrayList<>(r.module().cells());
                cells.addAll(com.moddingfromamod.redstone.TrapFloor.freeWalls(tp.walls(), r.module().cells()));
                Module m0 = r.module();
                module = new Module(m0.kind(), cells, m0.expects(), m0.ports(), m0.channelY(), m0.notes(), m0.driven());
                String bottom = under == null || under == com.moddingfromamod.redstone.TrapFloor.Under.DROP
                        ? "a drop" : under.name().toLowerCase(Locale.ROOT);
                trapSwitches = com.moddingfromamod.redstone.TrapFloor.switchSpots(ground, along, n, outside);
                trapHatch = new java.util.HashSet<>(tp.hatch());
                summary = "a trap floor of " + tp.hatch().size() + " iron trapdoor(s) at " + where(ground)
                        + " over a pit with " + bottom + " at the bottom";
                centre = ground;
            }
            case "hidden_stairs" -> {
                // where he pointed, or a step or two aside when something of his stands there
                RsDir side = in.clockwise();
                RsPos hg = ground;
                com.moddingfromamod.redstone.HiddenStairs.Plan hp = null;
                for (int[] o : new int[][] {{0, 0}, {0, 1}, {0, -1}, {-1, 0}, {0, 2}, {0, -2}, {-1, 1}, {-1, -1}}) {
                    RsPos g = ground.plus(in.dx() * o[0] + side.dx() * o[1], 0, in.dz() * o[0] + side.dz() * o[1]);
                    com.moddingfromamod.redstone.HiddenStairs.Plan p0 = com.moddingfromamod.redstone.HiddenStairs.plan(
                            view, g, in, "minecraft:stone_brick_stairs");
                    if (hp == null || p0.ok()) {
                        hp = p0;
                        hg = g;
                    }
                    if (p0.ok()) {
                        break;
                    }
                }
                if (!hp.ok()) {
                    return Built.fail(ToolResult.error("No hidden stairs could go at " + spec.at() + ": " + hp.why()
                            + ". Try another spot (they need about 7 blocks of floor ahead, over plain ground)."));
                }
                DeviceModule.Result r = devicePlanner(spec.linked()).plan(view, "hidden stairs", hp.devices(), true,
                        keep(level, view, hp.devices()), new ArrayList<>(List.of("hidden stairs: switched on (or "
                                + "pressed) the hatch opens over the stairs down")));
                if (!r.ok()) {
                    return Built.fail(ToolResult.error("The hidden stairs could not be wired: " + r.why()
                            + ". Try another spot."));
                }
                List<com.moddingfromamod.redstone.RsCell> cells = new ArrayList<>(r.module().cells());
                cells.addAll(com.moddingfromamod.redstone.TrapFloor.freeWalls(hp.walls(), r.module().cells()));
                Module m0 = r.module();
                module = new Module(m0.kind(), cells, m0.expects(), m0.ports(), m0.channelY(), m0.notes(), m0.driven());
                RsDir across = in.clockwise();
                trapSwitches = new ArrayList<>();
                for (int[] rc : new int[][] {{0, 2}, {1, -2}, {-1, 1}, {-1, -1}, {-2, 0}}) {
                    trapSwitches.add(hg.plus(in.dx() * rc[0] + across.dx() * rc[1], 0,
                            in.dz() * rc[0] + across.dz() * rc[1]));
                }
                trapHatch = new java.util.HashSet<>(hp.hatch());
                stairsBelow = hp.below();
                summary = "hidden stairs: a hatch of 2 iron trapdoors in the floor at " + where(hg)
                        + " over " + com.moddingfromamod.redstone.HiddenStairs.STEPS + " steps down to a "
                        + "room under it (3 by 3) at " + where(hp.room()) + ", with a button in the room to open it "
                        + "from below";
                centre = hg;
            }
            default -> {
                int n = spec.count() > 0 ? spec.count() : defaultCount(spec.mechanism(), spec.notes().size());
                List<DeviceModule.Device> devs = new ArrayList<>();
                String what;
                switch (spec.mechanism()) {
                    case "lamps" -> {
                        Mounts.Mount m = Mounts.Mount.parse(spec.mount());
                        if (m == null) {
                            m = box == null ? Mounts.Mount.POST : spec.inverted() ? Mounts.Mount.FLOOR
                                    : Mounts.Mount.CEILING;
                        }
                        what = mountLamps(view, level, box, ground, n, m, spec, devs, notesBefore);
                        if (what == null) {
                            return Built.fail(ToolResult.error(mountRefusal(spec, m, box)));
                        }
                    }
                    case "gate" -> {
                        List<RsPos> gates = existingGates(level, ground, box, n);
                        if (gates.isEmpty()) {
                            gates = List.of(ground.up(1));
                        }
                        for (RsPos g : gates) {
                            var st = level.getBlockState(LevelView.bp(g));
                            String id = st.getBlock() instanceof net.minecraft.world.level.block.FenceGateBlock
                                    ? net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(st.getBlock()).toString()
                                    : "minecraft:oak_fence_gate";
                            RsDir f = st.hasProperty(net.minecraft.world.level.block.FenceGateBlock.FACING)
                                    ? RsDir.valueOf(st.getValue(net.minecraft.world.level.block.FenceGateBlock.FACING).name())
                                    : in;
                            devs.add(Devices.fenceGate(g, f, id));
                        }
                        what = devs.size() + " gate(s)";
                    }
                    case "dispensers", "droppers" -> {
                        boolean dropper = spec.mechanism().equals("droppers");
                        Mounts.Mount m = Mounts.Mount.parse(spec.mount());
                        if (m == null && box != null && spec.aim().equalsIgnoreCase("down") && !spec.inverted()) {
                            m = Mounts.Mount.CEILING;     // aimed down inside a building: from the ceiling
                        }
                        if (m != null && m != Mounts.Mount.FLOOR) {
                            what = mountDispensers(view, level, box, n, m, spec, dropper, devs);
                            if (what == null) {
                                return Built.fail(ToolResult.error(mountRefusal(spec, m, box)));
                            }
                            break;
                        }
                        String facing = aimFacing(server, player, spec.aim(), ground);
                        boolean bucket = spec.items().contains("_bucket");
                        boolean turned = false;
                        for (RsPos g : Devices.groundRing(view, ground, n, 1)) {
                            String f = facing;
                            // a bucket is only poured into an OPEN block; aimed at a floor or a wall it is thrown out
                            // as an item instead and the dispenser is left empty (measured: a shower aimed down)
                            if (bucket && !openFront(view, g.up(1), f)) {
                                for (String alt : List.of("up", "north", "south", "east", "west")) {
                                    if (openFront(view, g.up(1), alt)) {
                                        f = alt;
                                        turned = true;
                                        break;
                                    }
                                }
                            }
                            devs.add(Devices.dispenser(g.up(1), f, spec.items(), dropper));
                        }
                        if (turned) {
                            notesBefore.add("a bucket only pours into an open block, so a dispenser that faced a floor "
                                    + "or a wall was turned to face open air");
                        }
                        what = devs.size() + " " + spec.mechanism() + " facing " + facing
                                + (spec.items().isEmpty() ? " (empty)" : ", loaded with " + spec.items().replace(";", ", "));
                    }
                    case "alarm" -> {
                        // a siren of two notes, high then low each time it pulses, and lights that flash with it
                        List<Integer> notes = spec.notes().isEmpty() ? List.of(18, 12) : spec.notes();
                        List<RsPos> spots = Devices.groundRing(view, ground, notes.size(), 1);
                        for (int i = 0; i < spots.size(); i++) {
                            devs.add(Devices.noteBlock(spots.get(i).up(1), Math.max(0, Math.min(24, notes.get(i))),
                                    spec.instrument()));
                        }
                        Mounts.Mount m = Mounts.Mount.parse(spec.mount());
                        if (m == null) {
                            m = box == null ? Mounts.Mount.POST : Mounts.Mount.CEILING;
                        }
                        String lights = n <= 0 ? "" : mountLamps(view, level, box, ground, n, m, spec, devs, notesBefore);
                        what = "an alarm: " + spots.size() + " " + spec.instrument() + " note block(s)"
                                + (lights == null || lights.isEmpty() ? "" : " and " + lights)
                                + ", ringing and flashing from when it is set off until its reset is pressed";
                    }
                    case "song" -> {
                        com.moddingfromamod.redstone.Tune tune = com.moddingfromamod.redstone.Tune.parse(spec.items());
                        List<DeviceModule.Device> row = Devices.songRow(view, ground, tune.pitches(), spec.instrument());
                        if (row == null) {
                            return Built.fail(ToolResult.error("There was no room at " + spec.at() + " for a row of "
                                    + tune.pitches().size() + " note blocks (flat solid ground, open above and on both "
                                    + "sides): try an open spot outside, or a tune with fewer different notes."));
                        }
                        devs.addAll(row);
                        what = "a song of " + tune.notes() + " notes on a row of " + row.size() + " "
                                + spec.instrument() + " note blocks, played start to end each time a switch is used";
                    }
                    case "note_blocks" -> {
                        List<Integer> notes = spec.notes().isEmpty() ? List.of(12) : spec.notes();
                        List<RsPos> spots = Devices.groundRing(view, ground, notes.size(), 1);
                        for (int i = 0; i < spots.size(); i++) {
                            devs.add(Devices.noteBlock(spots.get(i).up(1), Math.max(0, Math.min(24, notes.get(i))),
                                    spec.instrument()));
                        }
                        what = devs.size() + " note block(s) (" + spec.instrument() + ")";
                    }
                    default -> {
                        return Built.fail(ToolResult.error("Unknown mechanism " + spec.mechanism() + "."));
                    }
                }
                if (devs.isEmpty()) {
                    return Built.fail(ToolResult.error("There was no room for any " + spec.mechanism() + " at "
                            + spec.at() + " (they need flat solid ground with room above)."));
                }
                if (!spec.linked() && devs.stream().anyMatch(DeviceModule.Device::direct)) {
                    return Built.fail(ToolResult.error("A ceiling, pendant or wall mount is driven by the datapack: "
                            + "leave `link` out, or mount them on the floor or a post."));
                }
                DeviceModule.Result r = devicePlanner(spec.linked())
                        .plan(view, spec.mechanism(), devs, !spec.inverted(),
                        keep(level, view, devs),
                        new ArrayList<>(List.of(spec.inverted() ? "on at rest; a switch turns them OFF"
                                : "a switch turns them ON")));
                if (!r.ok()) {
                    return Built.fail(ToolResult.error("The " + spec.mechanism() + " could not be wired: " + r.why()
                            + ". Try fewer, or a flatter spot."));
                }
                module = r.module();
                summary = what + " at " + spec.at();
                centre = devs.get(0).feed();
            }
        }

        // never over another mechanism (measured: a second door built in the first one's new doorway, over its blocks)
        for (com.moddingfromamod.redstone.RsCell cell : module.cells()) {
            if (MechanismStore.protects(level, LevelView.bp(cell.pos()))) {
                String owner = MechanismStore.all(level).stream()
                        .filter(e -> e.journal().stream().anyMatch(pl -> pl.pos().equals(LevelView.bp(cell.pos()))))
                        .map(MechanismStore.Entry::id).findFirst().orElse("another mechanism");
                return Built.fail(ToolResult.error("'" + owner + "' is already there. To change it, remove_mechanism '"
                        + owner + "' first and build the new one; or pick another wall or spot. Nothing was built."));
            }
        }
        // A door shut at rest with no switch on a side would shut someone in on that side: add a button there, beside
        // the door. An outer door needs one inside; a door in an inner wall has a room each way and needs one on both
        // (measured, t026: a hotel room's door got only the lobby's button, so a guest in the room was shut in).
        String addedInside = null;
        if (shutAtRest && place.buildId() != null && door != null) {
            List<Integer> sides = new ArrayList<>();
            for (String[] c : asked) {
                if (c[0].equals("logic")) {
                    continue;      // a timer or a code is not a way out for a person shut inside
                }
                PlaceFinder.Place cp = PlaceFinder.find(server, player, c[1], com.moddingfromamod.builder.BuildSpots.FRONT);
                if (cp.ok()) {
                    sides.add(switchSide(cp, place.buildId(), door, isDoor));
                }
            }
            List<Integer> missing = ControlSpots.missingSides(door.inner(), sides);
            if (!missing.isEmpty()) {
                asked = new ArrayList<>(asked);
                for (int s : missing) {
                    asked.add(new String[] {"button", place.buildId() + ":inside", "", "", "", "side:" + s});
                }
                addedInside = door.inner()
                        ? "a button on " + (missing.size() == 2 ? "each side" : "the other side") + " of the door, so "
                        + "nobody is shut in on either side"
                        : "a button inside beside the door, so nobody is shut in";
            }
        }
        // hidden stairs shut at rest: a button in the room below always, so nobody is shut in down there
        if (stairsBelow != null) {
            asked = new ArrayList<>(asked);
            asked.add(new String[] {"button", spec.at(), "", "", "", "below"});
            addedInside = "a button in the room at the bottom, so nobody is shut in down there";
        }
        // controls: each resolved, then the first spot the planner can wire
        Set<RsPos> foreign = new java.util.HashSet<>(view.foreignRedstone(centre.plus(-24, -10, -24),
                centre.plus(24, 10, 24)));
        foreign.addAll(MechanismStore.keepClear(level));
        List<MechanismPlanner.ControlAsk> chosen = new ArrayList<>();
        List<String> notHidden = new ArrayList<>();
        List<LogicParts> logicAsks = new ArrayList<>();
        MechanismPlan plan = null;
        for (String[] c : asked) {
            // a switch for something IN or ON a building (lights, cannons, bells), asked at that building's front door,
            // goes inside it: the front is the way in, and a switch there was measured on the grass beside a ship's hull
            boolean keepOutside = c.length > 5 && "outside".equals(c[5]);
            if (!isDoor && !keepOutside && trapSwitches == null && !c[0].equals("logic") && place.buildId() != null
                    && c[1].equals(place.buildId() + ":front")) {
                c = c.clone();
                c[1] = place.buildId() + ":inside";
            }
            PlaceFinder.Place cp = PlaceFinder.find(server, player, c[1], com.moddingfromamod.builder.BuildSpots.FRONT);
            if (!cp.ok()) {
                return Built.fail(ToolResult.error("Could not find the " + c[0] + "'s place " + c[1] + ": " + cp.why()));
            }
            RsPos spot = LevelView.rs(cp.block());
            // a switch at the mechanism's own building goes beside its door: inside for "inside", else outside
            // ...except a spot of its own the agent named (a shower, a bed, a desk): the switch goes THERE (measured: a
            // shower's plate put by the front door)
            String cspot = cp.r() == null ? null : cp.r().spot();
            boolean doorSpot = cspot == null || cspot.equals("front") || cspot.equals("inside") || cspot.equals("door")
                    || List.of("north", "south", "east", "west").contains(cspot);
            boolean sameBuilding = cp.buildId() != null && cp.buildId().equals(place.buildId()) && door != null
                    && (doorSpot || isDoor);
            // a button this tool added for one side of the door (a way out of a room) goes on that side
            int forcedSide = c.length > 5 && c[5].startsWith("side:") ? Integer.parseInt(c[5].substring(5)) : 0;
            boolean insideAsk = sameBuilding && "inside".equals(cspot);
            int wantSide = forcedSide != 0 && door != null ? forcedSide : insideAsk ? 1 : 0;
            List<RsPos> tries = forcedSide != 0 && door != null
                    ? ControlSpots.atDoor(door.frame(), door.width(), c[0], forcedSide)
                    : sameBuilding
                    ? ControlSpots.atDoor(door.frame(), door.width(), c[0], "inside".equals(cp.r().spot()) ? 1 : -1)
                    : door != null && ControlSpots.nearDoor(door.frame(), door.width(), spot)
                    ? ControlSpots.atDoor(door.frame(), door.width(), c[0], ControlSpots.side(door.frame(), spot))
                    : ControlSpots.around(spot.up(-1));
            boolean below = c.length > 5 && "below".equals(c[5]);
            if (trapSwitches != null && !c[0].equals("logic") && !below) {
                // a trap's switch asked at the trap goes on the way in to it; never on the hatch itself
                List<RsPos> t = new ArrayList<>(c[1].equals(spec.at()) ? trapSwitches : List.of());
                t.addAll(tries);
                java.util.Set<RsPos> hatch = trapHatch;
                t.removeIf(g -> hatch.contains(g) || hatch.contains(g.up(-1)) || hatch.contains(g.up(1)));
                tries = t;
            }
            if (c[0].equals("logic")) {
                JsonObject when = com.google.gson.JsonParser.parseString(c[4]).getAsJsonObject();
                // never on another mechanism's control or logic: two rules in one cell and the second never fired
                // its own mechanism (measured, t012: a bell's clock and the classroom doors' clock in one cell)
                java.util.Set<RsPos> usedSpots = new java.util.HashSet<>();
                for (MechanismStore.Entry e : MechanismStore.all(level)) {
                    e.controls().forEach(b -> usedSpots.add(LevelView.rs(b)));
                }
                for (MechanismPlanner.ControlAsk a : chosen) {
                    usedSpots.add(a.ground().up(1));
                }
                RsPos lground = spot.up(-1);
                if (usedSpots.contains(lground.up(1)) || usedSpots.contains(lground)) {
                    for (RsPos r : Devices.groundRing(view, lground, 12, 2)) {
                        if (!usedSpots.contains(r.up(1)) && !usedSpots.contains(r) && !foreign.contains(r.up(1))) {
                            lground = r;
                            break;
                        }
                    }
                }
                LogicParts lp = logicParts(level, view, lground, when);
                List<MechanismPlanner.ControlAsk> withIt = new ArrayList<>(chosen);
                withIt.add(new MechanismPlanner.ControlAsk("logic", lp.sensorGround, null, false));
                MechanismPlan p = planIt(spec.linked(), view, module, withIt, foreign);
                if (!p.ok()) {
                    return Built.fail(ToolResult.error("The logic at " + c[1] + " could not be wired: " + p.why()
                            + ". Nothing was built."));
                }
                chosen = withIt;
                plan = p;
                logicAsks.add(lp);
                continue;
            }
            boolean toggle = c.length > 2 && "toggle".equals(c[2]);
            boolean hidden = c.length > 3 && "hidden".equals(c[3]);
            List<MechanismPlanner.ControlAsk> options = new ArrayList<>();
            // a switch asked for at a building stays on it (measured: a ship's button put on the grass beside the hull)
            int[] cbox = cp.buildId() == null ? null : PlaceFinder.buildingBox(cp.buildId());
            boolean onBuilding = !below && cbox != null && com.moddingfromamod.redstone.SwitchPlaces.inBox(spot, cbox);
            if (below) {
                // the room the stairs dig is not there yet, so the usual search (which reads the world as it is)
                // cannot see its floor: the spots the stairs give, as they will be
                tries = List.of();
                for (RsPos g : stairsBelow) {
                    options.add(new MechanismPlanner.ControlAsk(c[0], g, null, false));
                }
            }
            // indoors a lever or button goes on a wall at hand height, as a light switch does (measured: a floor
            // lever in the middle of a room read as odd)
            if (!hidden && spec.linked() && onBuilding && !c[0].equals("pressure_plate")) {
                // by the door when there is one; else the nearest wall to where it was asked (a room's middle has none)
                boolean byDoor = sameBuilding || door != null && ControlSpots.nearDoor(door.frame(), door.width(), spot);
                for (RsPos guess : tries) {
                    RsPos g = groundNear(view, guess);
                    if (g != null) {
                        options.addAll(handSpots(view, g.up(1), c[0], toggle, byDoor ? 3 : 8));
                    }
                }
            }
            if (hidden) {
                for (RsPos guess : tries) {
                    RsPos g = groundNear(view, guess);
                    if (g != null) {
                        options.addAll(wallSpots(view, g.up(1), c[0], toggle));
                    }
                }
            } else {
                for (RsPos guess : tries) {
                    RsPos g = groundNear(view, guess);
                    if (g != null) {
                        options.add(new MechanismPlanner.ControlAsk(c[0], g, null, toggle));
                    }
                }
            }
            if (onBuilding) {
                options.removeIf(o -> !com.moddingfromamod.redstone.SwitchPlaces.inBox(o.face() == null
                        ? o.ground().up(1) : o.ground().step(o.face()), cbox));
                // and somewhere he can walk to: a floor in the air is not a place to use a switch (measured: a ship's
                // buttons put up the mast, and the agent told him to build a ladder)
                com.moddingfromamod.builder.WalkThrough walk = walker(level, cbox);
                if (reachesAny(walk, cbox)) {     // a walk that reaches nothing of it (a floating island) says nothing
                    List<MechanismPlanner.ControlAsk> beforeWalk = new ArrayList<>(options);
                    options.removeIf(o -> !canUse(walk, o));
                    // a switch for someone INSIDE: when the walk from outside cannot get in (a yard fenced with no
                    // gate), the inside is judged on its own, as the cells past the door (measured, t014: the barn
                    // door's inside button fell back to a spot outside its side wall, so a shut door shut him in)
                    if (options.isEmpty() && wantSide != 0 && door != null) {
                        for (MechanismPlanner.ControlAsk o : beforeWalk) {
                            RsPos at = o.face() == null ? o.ground().up(1) : o.ground().step(o.face());
                            if (ControlSpots.side(door.frame(), at) * wantSide > 0) {
                                options.add(o);
                            }
                        }
                    }
                }
            }
            String last = options.isEmpty() ? (hidden ? "there is no wall near " + c[1] + " to hide it on"
                    : "there is no ground to stand it on near " + c[1]) : null;
            MechanismPlan ok = null;
            for (MechanismPlanner.ControlAsk ask : options) {
                List<MechanismPlanner.ControlAsk> withIt = new ArrayList<>(chosen);
                withIt.add(ask);
                MechanismPlan p = planIt(spec.linked(), view, module, withIt, foreign);
                if (p.ok()) {
                    ok = p;
                    chosen = withIt;
                    break;
                }
                last = p.why();
            }
            com.moddingfromamod.builder.WalkThrough walk2 = onBuilding ? walker(level, cbox) : null;
            boolean reachable = walk2 != null && reachesAny(walk2, cbox);
            if (ok == null && !hidden && !below) {
                // every usual spot blocked (another mechanism's wiring is there, say): further out, up to 6 blocks
                outer:
                for (int r = 2; r <= 6; r++) {
                    for (int dx = -r; dx <= r; dx++) {
                        for (int dz = -r; dz <= r; dz++) {
                            if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                                continue;
                            }
                            RsPos g = groundNear(view, spot.up(-1).plus(dx, 0, dz));
                            if (g == null || onBuilding && (!com.moddingfromamod.redstone.SwitchPlaces.inBox(g.up(1),
                                    cbox) || reachable && !canUse(walk2, new MechanismPlanner.ControlAsk(c[0], g)))) {
                                continue;
                            }
                            if (wantSide != 0 && ControlSpots.side(door.frame(), g.up(1)) * wantSide <= 0) {
                                continue;      // asked inside (or on one side): never a spot past the door
                            }
                            List<MechanismPlanner.ControlAsk> withIt = new ArrayList<>(chosen);
                            withIt.add(new MechanismPlanner.ControlAsk(c[0], g, null, toggle));
                            MechanismPlan p = planIt(spec.linked(), view, module, withIt, foreign);
                            if (p.ok()) {
                                ok = p;
                                chosen = withIt;
                                break outer;
                            }
                            last = p.why();
                        }
                    }
                }
            }
            if (ok == null && hidden) {
                // no wall there lets its wire go down out of sight: an ordinary switch, and say so
                for (RsPos guess : tries) {
                    RsPos g = groundNear(view, guess);
                    if (g == null) {
                        continue;
                    }
                    List<MechanismPlanner.ControlAsk> withIt = new ArrayList<>(chosen);
                    withIt.add(new MechanismPlanner.ControlAsk(c[0], g, null, toggle));
                    MechanismPlan p = planIt(spec.linked(), view, module, withIt, foreign);
                    if (p.ok()) {
                        ok = p;
                        chosen = withIt;
                        notHidden.add(c[0] + " at " + c[1]);
                        break;
                    }
                    last = p.why();
                }
            }
            if (ok == null && onBuilding) {
                return Built.fail(ToolResult.error("There was no room for the " + c[0] + " on " + cp.buildId() + " near "
                        + c[1] + " (" + last + "). Nothing was built. Try another spot on it, or build a little deck or "
                        + "wall there first."));
            }
            if (ok == null) {
                return Built.fail(ToolResult.error("The " + c[0] + " at " + c[1] + " could not be wired: " + last
                        + ". Nothing was built."));
            }
            plan = ok;
        }
        if (addedInside != null) {
            plan.notes().add("Added " + addedInside + ".");
        }
        plan.notes().addAll(notesBefore);
        if (!notHidden.isEmpty()) {
            plan.notes().add("Could not hide the " + String.join(", ", notHidden) + " in a wall there (no wall whose "
                    + "wiring could go down out of sight), so it stands on the floor. Tell him, or try a spot by an "
                    + "outside wall.");
        }
        // the logic rules: each logic control's cell, in order, gets its rule and its parts (placed last, not wired)
        com.google.gson.JsonArray logic = new com.google.gson.JsonArray();
        if (!logicAsks.isEmpty()) {
            List<com.moddingfromamod.redstone.RsCell> cells = new ArrayList<>(plan.cells());
            int li = 0;
            int clocks = countClocks(level);
            for (Control ctl : plan.controls()) {
                if (!ctl.kind().equals("logic")) {
                    continue;
                }
                LogicParts lp = logicAsks.get(li++);
                cells.addAll(lp.cells);
                JsonObject o = lp.json.deepCopy();
                o.add("cell", arr(ctl.use()));
                if (o.getAsJsonObject("rule").get("kind").getAsString().equals("every")) {
                    if (clocks >= CLOCK_CAP) {
                        o.addProperty("disabled", true);
                        plan.notes().add("This world already has " + clocks + " always-on clocks, the most it runs (each "
                                + "one costs the game time every tick), so this one is built SWITCHED OFF. Tell him: "
                                + "taking out another clocked mechanism (remove_mechanism) frees a slot.");
                    }
                    clocks++;
                }
                lp.describe.forEach(plan.notes()::add);
                logic.add(o);
            }
            plan = new MechanismPlan(plan.kind(), cells, plan.expects(), plan.controls(), plan.replaced(), plan.notes(),
                    null, plan.feeds());
        }
        Built b = new Built();
        b.logic = logic;
        b.level = level;
        b.plan = plan;
        b.owner = player.getGameProfile().getName();
        b.summary = summary + (plan.replaced().isEmpty() ? "" : "; it replaced " + plan.replaced().size() + " block(s)");
        b.shutAtRest = shutAtRest;
        String bname = place.buildId() == null ? null : "the " + place.buildId().replace('_', ' ');
        for (Control ctl : plan.controls()) {
            if (ctl.kind().equals("logic")) {
                b.where.add("");
                continue;
            }
            boolean onWall = !ctl.cells().isEmpty() && "wall".equals(ctl.cells().get(0).props().get("face"));
            b.where.add(com.moddingfromamod.redstone.SwitchPlaces.describe(ctl.use(), onWall, box, bname,
                    door == null ? null : door.frame(), door == null ? 0 : door.width()));
        }
        b.placed = MechanismWorld.place(level, plan);
        if (plan.linked()) {
            b.id = MechanismStore.reserve(level, spec.mechanism());
            if (spec.mechanism().equals("song")) {
                com.moddingfromamod.redstone.MechanismDrive.markSong(level, b.id, plan,
                        com.moddingfromamod.redstone.Tune.parse(spec.items()), spec.count(), "loop".equals(spec.under()));
            } else {
                com.moddingfromamod.redstone.MechanismDrive.mark(level, b.id, plan);
            }
        }
        return b;
    }

    /** A wired plan, or one driven by its datapack (no wire from any switch: {@link MechanismPlanner#planLinked}). */
    static MechanismPlan planIt(boolean linked, LevelView view, com.moddingfromamod.redstone.Module module,
                                List<MechanismPlanner.ControlAsk> asks, Set<RsPos> foreign) {
        return linked ? MechanismPlanner.planLinked(view, module, asks, foreign)
                : MechanismPlanner.plan(view, module, asks, foreign);
    }

    /** The walk from outside over a building's box and 8 blocks round it, as it stands now. */
    static com.moddingfromamod.builder.WalkThrough walker(ServerLevel level, int[] b) {
        net.minecraft.core.BlockPos.MutableBlockPos m = new net.minecraft.core.BlockPos.MutableBlockPos();
        return com.moddingfromamod.builder.WalkThrough.world((x, y, z) -> {
            var st = level.getBlockState(m.set(x, y, z));
            if (st.isAir()) {
                return null;
            }
            // a mechanism's iron door is opened by its switches, so he can go through it (measured: a house whose iron
            // door was built first read as sealed, and its lamps' lever fell back to the floor)
            if (st.is(net.minecraft.world.level.block.Blocks.IRON_DOOR) && MechanismStore.protects(level, m)) {
                return "minecraft:oak_door[half=" + st.getValue(net.minecraft.world.level.block.DoorBlock.HALF)
                        .getSerializedName() + "]";
            }
            return net.minecraft.commands.arguments.blocks.BlockStateParser.serialize(st);
        }, b[0] - 8, b[1] - 6, b[2] - 8, b[3] + 8, b[4] + 4, b[5] + 8, b[0], b[3], b[2], b[5]);
    }

    /** The walk from outside reaches somewhere inside this box at all. */
    /**
     * Which side of the door's wall a switch asked at {@code cp} will stand on (+1 the frame's inside, -1 its outside,
     * 0 not by this door): the rule the placement uses. At the mechanism's own building, "inside" goes on the inside
     * of the door and a front, side or door spot outside it; anywhere else, the side the spot itself is on.
     */
    static int switchSide(PlaceFinder.Place cp, String buildId, Doorway.Found door, boolean isDoor) {
        String cspot = cp.r() == null ? null : cp.r().spot();
        boolean doorSpot = cspot == null || cspot.equals("front") || cspot.equals("inside") || cspot.equals("door")
                || List.of("north", "south", "east", "west").contains(cspot);
        if (cp.buildId() != null && cp.buildId().equals(buildId) && (doorSpot || isDoor)) {
            return "inside".equals(cspot) ? 1 : -1;
        }
        RsPos at = LevelView.rs(cp.block());
        return ControlSpots.reaches(door.frame(), at, 1) ? 1 : ControlSpots.reaches(door.frame(), at, -1) ? -1 : 0;
    }

    static boolean reachesAny(com.moddingfromamod.builder.WalkThrough walk, int[] b) {
        for (int x = b[0]; x <= b[3]; x++) {
            for (int z = b[2]; z <= b[5]; z++) {
                for (int y = b[1]; y <= b[1] + 2; y++) {
                    if (walk.standsAt(x, y, z)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** He can reach this switch on foot: standing in front of a wall switch, or on or beside a floor one. */
    static boolean canUse(com.moddingfromamod.builder.WalkThrough walk, MechanismPlanner.ControlAsk o) {
        if (o.face() != null) {
            RsPos front = o.ground().step(o.face());          // a wall switch: he stands in the cell in front of it
            return walk.standsAt(front.x(), front.y() - 1, front.z()) || walk.standsAt(front.x(), front.y(), front.z());
        }
        RsPos use = o.ground().up(1);
        if (walk.standsAt(use.x(), use.y(), use.z())) {
            return true;
        }
        for (RsDir d : RsDir.values()) {
            RsPos n = use.step(d);
            if (walk.standsAt(n.x(), n.y(), n.z())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Wall spots at HAND height for a lever or button indoors: a solid block a block above the floor, with the floor
     * cell in front of it walkable (air at feet and at hand height, solid below); nearest first, within 3 blocks.
     */
    static List<MechanismPlanner.ControlAsk> handSpots(LevelView view, RsPos feet, String kind, boolean toggle,
                                                        int radius) {
        List<MechanismPlanner.ControlAsk> out = new ArrayList<>();
        var AIR = com.moddingfromamod.redstone.WorldView.Kind.AIR;
        for (int r = 1; r <= radius; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    RsPos a = feet.plus(dx, 1, dz);
                    var k = view.kind(a);
                    if (!(k == com.moddingfromamod.redstone.WorldView.Kind.SOLID
                            || k == com.moddingfromamod.redstone.WorldView.Kind.NATURAL) || !view.conductor(a)) {
                        continue;
                    }
                    for (RsDir f : RsDir.values()) {
                        RsPos front = a.step(f);
                        if (view.kind(front) == AIR && view.kind(front.up(-1)) == AIR && view.conductor(front.up(-2))) {
                            out.add(new MechanismPlanner.ControlAsk(kind, a, f, toggle));
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * Wall faces for a hidden control near {@code feet} (the level a player stands at): a solid block at that level
     * with open, walkable air in front of it, within 3 blocks; nearest first.
     */
    static List<MechanismPlanner.ControlAsk> wallSpots(LevelView view, RsPos feet, String kind, boolean toggle) {
        List<MechanismPlanner.ControlAsk> out = new ArrayList<>();
        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    RsPos a = feet.plus(dx, 0, dz);
                    var k = view.kind(a);
                    if (!(k == com.moddingfromamod.redstone.WorldView.Kind.SOLID
                            || k == com.moddingfromamod.redstone.WorldView.Kind.NATURAL) || !view.conductor(a)) {
                        continue;
                    }
                    for (RsDir f : RsDir.values()) {
                        RsPos front = a.step(f);
                        if (view.kind(front) == com.moddingfromamod.redstone.WorldView.Kind.AIR
                                && view.kind(front.up(1)) == com.moddingfromamod.redstone.WorldView.Kind.AIR
                                && view.conductor(front.up(-1))) {
                            out.add(new MechanismPlanner.ControlAsk(kind, a, f, toggle));
                        }
                    }
                }
            }
        }
        return out;
    }

    /** A logic control's rule, its visible parts (not wired) and where its sensor stands. */
    static final class LogicParts {
        RsPos sensorGround;
        final List<com.moddingfromamod.redstone.RsCell> cells = new ArrayList<>();
        final JsonObject json = new JsonObject();
        final List<String> describe = new ArrayList<>();
    }

    static com.google.gson.JsonArray arr(RsPos p) {
        com.google.gson.JsonArray a = new com.google.gson.JsonArray();
        a.add(p.x());
        a.add(p.y());
        a.add(p.z());
        return a;
    }

    static int countClocks(ServerLevel level) {
        int n = 0;
        for (MechanismStore.Entry e : MechanismStore.all(level)) {
            for (JsonElement l : e.logic()) {
                if (!com.moddingfromamod.redstone.SorterRun.rule(l)) {
                    continue;
                }
                JsonObject o = l.getAsJsonObject();
                if (o.getAsJsonObject("rule").get("kind").getAsString().equals("every")
                        && !(o.has("disabled") && o.get("disabled").getAsBoolean())) {
                    n++;
                }
            }
        }
        return n;
    }

    /** Builds a logic control's rule from `when`, and places its parts near `ground` (the block under the spot). */
    static LogicParts logicParts(ServerLevel level, LevelView view, RsPos ground, JsonObject when) {
        LogicParts lp = new LogicParts();
        lp.sensorGround = ground;
        String kind = when.get("if").getAsString();
        JsonObject rule = new JsonObject();
        rule.addProperty("kind", kind);
        int onFor = 20 * (when.has("for_seconds") ? Math.max(1, Math.min(60, when.get("for_seconds").getAsInt())) : 5);
        rule.addProperty("onFor", onFor);
        rule.addProperty("radius", when.has("radius") ? Math.max(1, Math.min(16, when.get("radius").getAsInt())) : 4);
        if (when.has("who")) {
            com.google.gson.JsonArray who = new com.google.gson.JsonArray();
            JsonElement w = when.get("who");
            if (w.isJsonArray()) {
                w.getAsJsonArray().forEach(x -> who.add(x.getAsString()));
            } else {
                who.add(w.getAsString());
            }
            rule.add("who", who);
        }
        List<RsPos> ring = Devices.groundRing(view, ground, 6, 1);
        switch (kind) {
            case "paid" -> {
                String item = when.has("item") ? when.get("item").getAsString() : "minecraft:emerald";
                rule.addProperty("item", item.contains(":") ? item : "minecraft:" + item);
                rule.addProperty("count", when.has("count") ? Math.max(1, when.get("count").getAsInt()) : 1);
                if (!ring.isEmpty()) {
                    RsPos barrel = ring.get(0).up(1);
                    lp.cells.add(com.moddingfromamod.redstone.RsCell.of(barrel, "minecraft:barrel",
                            com.moddingfromamod.redstone.RsCell.Role.CONTROL, "facing", "up", "open", "false"));
                    lp.json.add("slot", arr(barrel));
                    lp.describe.add("The coin slot is the barrel at " + where(barrel) + ": put "
                            + rule.get("count").getAsInt() + " " + rule.get("item").getAsString() + " in it.");
                }
            }
            case "code" -> {
                List<Integer> code = new ArrayList<>();
                for (String x : (when.has("code") ? when.get("code").getAsString() : "1,0,2").split(",")) {
                    code.add(Integer.parseInt(x.trim()));
                }
                int n = code.stream().mapToInt(Integer::intValue).max().orElse(2) + 1;
                com.google.gson.JsonArray codeArr = new com.google.gson.JsonArray();
                code.forEach(codeArr::add);
                rule.add("code", codeArr);
                com.google.gson.JsonArray buttons = new com.google.gson.JsonArray();
                List<RsPos> row = Devices.groundRing(view, ground, n, 1);
                for (int i = 0; i < row.size(); i++) {
                    RsPos b = row.get(i).up(1);
                    lp.cells.add(com.moddingfromamod.redstone.RsCell.of(b, "minecraft:stone_button",
                            com.moddingfromamod.redstone.RsCell.Role.CONTROL, "face", "floor", "facing", "north",
                            "powered", "false"));
                    buttons.add(arr(b));
                }
                lp.json.add("buttons", buttons);
                StringBuilder d = new StringBuilder("The code buttons are numbered 0.." + (row.size() - 1) + ":");
                for (int i = 0; i < row.size(); i++) {
                    d.append(" ").append(i).append(" at ").append(where(row.get(i).up(1))).append(';');
                }
                d.append(" the code is ").append(code).append(" (tell him, or let him find it).");
                lp.describe.add(d.toString());
            }
            case "every" -> {
                int secs = when.has("seconds") ? Math.max(2, Math.min(600, when.get("seconds").getAsInt())) : 30;
                rule.addProperty("period", secs * 20);
                rule.addProperty("onFor", Math.min(onFor, secs * 20 - 10));
            }
            case "target_hit" -> {
                if (!ring.isEmpty()) {
                    RsPos t = ring.get(0).up(1);
                    lp.cells.add(com.moddingfromamod.redstone.RsCell.of(t, "minecraft:target",
                            com.moddingfromamod.redstone.RsCell.Role.CONTROL, "power", "0"));
                    lp.json.add("target", arr(t));
                    lp.describe.add("The target is at " + where(t) + ": an arrow that hits it switches it on.");
                }
            }
            default -> {
            }
        }
        lp.json.add("rule", rule);
        lp.json.add("sensor", arr(ground.up(1)));
        return lp;
    }

    /** Redstone already round {@code devs}, and every other mechanism's blocks with a block's clearance. */
    static Set<RsPos> keep(ServerLevel level, LevelView view, List<DeviceModule.Device> devs) {
        RsPos c = devs.isEmpty() ? new RsPos(0, 0, 0) : devs.get(0).feed();
        Set<RsPos> k = new java.util.HashSet<>(view.foreignRedstone(c.plus(-24, -12, -24), c.plus(24, 10, 24)));
        k.addAll(MechanismStore.keepClear(level));
        return k;
    }

    static String where(RsPos p) {
        return p.x() + " " + p.y() + " " + p.z();
    }

    static int defaultCount(String mechanism, int notes) {
        return switch (mechanism) {
            case "lamps" -> 4;
            case "alarm" -> 2;
            case "note_blocks" -> Math.max(1, notes);
            default -> 1;
        };
    }

    /** Fence gates already standing near {@code ground} (or in the building's box), nearest first. */
    static List<RsPos> existingGates(ServerLevel level, RsPos ground, int[] box, int n) {
        List<RsPos> out = new ArrayList<>();
        int r = 8;
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = -1; dy <= 3; dy++) {
                    RsPos p = ground.plus(dx, dy, dz);
                    if (level.getBlockState(LevelView.bp(p)).getBlock()
                            instanceof net.minecraft.world.level.block.FenceGateBlock) {
                        out.add(p);
                    }
                }
            }
        }
        out.sort(java.util.Comparator.comparingInt(p -> p.manhattan(ground)));
        return out.subList(0, Math.min(Math.max(n, 1), out.size()));
    }

    /** The lamps for a mount, added to {@code devs}; the words for the reply, or null when none fit. */
    static String mountLamps(LevelView view, net.minecraft.server.level.ServerLevel level, int[] box, RsPos ground,
                             int n, Mounts.Mount m, Spec spec, List<DeviceModule.Device> devs, List<String> notes) {
        if (m.direct() && spec.inverted()) {
            notes.add("lights on until switched off cannot hang from a ceiling or a wall (that needs a torch under "
                    + "them to turn them round), so they stand on posts instead");
            m = Mounts.Mount.POST;
        }
        if (m.direct() && box == null) {
            return null;
        }
        java.util.Set<RsPos> clear = MechanismStore.keepClear(level);
        switch (m) {
            case CEILING, PENDANT -> {
                boolean hung = m == Mounts.Mount.PENDANT;
                for (Mounts.Spot sp : Mounts.ceiling(view, box, n, clear, 3, m == Mounts.Mount.PENDANT)) {
                    devs.add(Devices.lamp(sp.device()).direct(sp.feed(), sp.caps()));
                    hung |= view.kind(sp.device()) == com.moddingfromamod.redstone.WorldView.Kind.AIR;
                }
                return devs.isEmpty() ? null : devs.size() + " lamp(s) " + (hung
                        ? "hanging from the ceiling" + (m == Mounts.Mount.PENDANT ? "" : " (its roof is one block thick, "
                        + "so they hang just under it)") : "set into the ceiling");
            }
            case WALL -> {
                for (Mounts.Spot sp : Mounts.wall(view, box, n, 2, null, false, 3, clear)) {
                    devs.add(Devices.lamp(sp.device()).direct(sp.feed(), sp.caps()));
                }
                return devs.isEmpty() ? null : devs.size() + " lamp(s) on the walls at head height";
            }
            case POST -> {
                List<RsPos> spots = box != null ? Devices.floorGrid(view, box, n, clear, 4)
                        : Devices.groundRing(view, ground, n, 2);
                for (RsPos p : spots) {
                    if (view.kind(p.up(1)) == com.moddingfromamod.redstone.WorldView.Kind.AIR
                            && view.kind(p.up(2)) == com.moddingfromamod.redstone.WorldView.Kind.AIR
                            && (box == null || view.kind(p.up(3)) == com.moddingfromamod.redstone.WorldView.Kind.AIR)) {
                        devs.add(Devices.lamp(p.up(2)));
                    }
                }
                return devs.isEmpty() ? null : devs.size() + " lamp(s) on posts";
            }
            default -> {
                List<RsPos> at2 = box != null ? Devices.floorGrid(view, box, n, clear, spec.linked() ? 3 : 4)
                        : Devices.groundRing(view, ground, n, 2);
                at2.forEach(p -> devs.add(Devices.lamp(p)));
                return devs.isEmpty() ? null : devs.size() + " lamp(s) set into the " + (box != null ? "floor"
                        : "ground");
            }
        }
    }

    /** Dispensers (or droppers) in a ceiling (facing down), or in a wall facing out; the reply's words, or null. */
    static String mountDispensers(LevelView view, net.minecraft.server.level.ServerLevel level, int[] box, int n,
                                  Mounts.Mount m, Spec spec, boolean dropper, List<DeviceModule.Device> devs) {
        if (box == null || spec.inverted()) {
            return null;
        }
        String what = dropper ? "dropper(s)" : "dispenser(s)";
        if (m == Mounts.Mount.WALL) {
            RsDir side = null;
            String a = spec.aim().toLowerCase(Locale.ROOT);
            if (List.of("north", "south", "east", "west").contains(a)) {
                side = RsDir.valueOf(a.toUpperCase(Locale.ROOT));
            }
            for (Mounts.Spot sp : Mounts.wall(view, box, n, 1, side, true, 2, MechanismStore.keepClear(level))) {
                devs.add(Devices.dispenser(sp.device(), sp.facing(), spec.items(), dropper)
                        .direct(sp.feed(), sp.caps()));
            }
            return devs.isEmpty() ? null : devs.size() + " " + what + " in the walls firing out" + (side == null ? ""
                    : " to the " + side.id()) + (spec.items().isEmpty() ? "" : ", loaded with "
                    + spec.items().replace(";", ", "));
        }
        for (Mounts.Spot sp : Mounts.ceiling(view, box, n, MechanismStore.keepClear(level), 3,
                m == Mounts.Mount.PENDANT)) {
            devs.add(Devices.dispenser(sp.device(), "down", spec.items(), dropper).direct(sp.feed(), sp.caps()));
        }
        return devs.isEmpty() ? null : devs.size() + " " + what + " in the ceiling facing down"
                + (spec.items().isEmpty() ? "" : ", loaded with " + spec.items().replace(";", ", "));
    }

    static String mountRefusal(Spec spec, Mounts.Mount m, int[] box) {
        if (box == null && m.direct()) {
            return "A " + m.id() + " mount needs a building at `at` (a ceiling or walls to go in); outside, use post or "
                    + "floor.";
        }
        if (spec.inverted() && !spec.mechanism().equals("lamps")) {
            return "Dispensers in a ceiling or a wall cannot be on at rest.";
        }
        return "There was no room for " + spec.mechanism() + " mounted " + m.id() + " in " + spec.at() + " (a "
                + (m == Mounts.Mount.WALL ? "solid wall with open air on both sides, away from the door"
                : m == Mounts.Mount.POST ? "clear floor with two blocks of air above"
                : "solid ceiling over the floor" + (m == Mounts.Mount.PENDANT ? ", at least 4 blocks up" : ""))
                + "). Try another mount.";
    }

    /** A dispenser's facing from `aim`: up/down/a compass word, or toward a place; up when nothing is said. */
    /** True when the block in front of a dispenser at {@code at} facing {@code facing} is open (air or replaceable). */
    static boolean openFront(LevelView view, RsPos at, String facing) {
        RsPos front = switch (facing) {
            case "up" -> at.up(1);
            case "down" -> at.up(-1);
            default -> at.step(RsDir.valueOf(facing.toUpperCase(Locale.ROOT)));
        };
        return view.kind(front) == com.moddingfromamod.redstone.WorldView.Kind.AIR;
    }

    static String aimFacing(net.minecraft.server.MinecraftServer server, ServerPlayer player, String aim, RsPos from) {
        String a = aim == null ? "" : aim.trim().toLowerCase(Locale.ROOT);
        if (a.isEmpty() || a.equals("up") || a.equals("sky")) {
            return "up";
        }
        if (List.of("down", "north", "south", "east", "west").contains(a)) {
            return a;
        }
        if (At.parse(a) != null) {
            PlaceFinder.Place t = PlaceFinder.find(server, player, a, com.moddingfromamod.builder.BuildSpots.FRONT);
            if (t.ok()) {
                return snap(t.r().x() - (from.x() + 0.5), t.r().z() - (from.z() + 0.5)).id();
            }
        }
        return "up";
    }

    /**
     * The real ground in {@code guess}'s column: the block a control stands on, with room above it. A doorway is
     * often a step above the ground outside (a raised floor) or below it, so the guess is searched 2 up to 3 down.
     */
    static RsPos groundNear(LevelView view, RsPos guess) {
        for (int dy = 2; dy >= -3; dy--) {
            RsPos g = guess.up(dy);
            var above = view.kind(g.up(1));
            var k = view.kind(g);
            if ((k == com.moddingfromamod.redstone.WorldView.Kind.SOLID
                    || k == com.moddingfromamod.redstone.WorldView.Kind.NATURAL) && view.conductor(g)
                    && above == com.moddingfromamod.redstone.WorldView.Kind.AIR
                    && view.kind(g.up(2)) == com.moddingfromamod.redstone.WorldView.Kind.AIR) {
                return g;
            }
        }
        return null;
    }

    /** Null when {@code items} reads "<item id>*<count>;…" with real items. */
    static String itemsProblem(String items) {
        if (items.isEmpty()) {
            return null;
        }
        for (String part : items.split(";")) {
            String[] ic = part.trim().split("\\*");
            var rl = net.minecraft.resources.ResourceLocation.tryParse(ic[0].contains(":") ? ic[0] : "minecraft:" + ic[0]);
            if (rl == null || !net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(rl)) {
                return "items: there is no item '" + ic[0] + "' (write \"minecraft:arrow*64;minecraft:cookie*16\").";
            }
            if (ic.length > 1) {
                try {
                    int n = Integer.parseInt(ic[1].trim());
                    if (n < 1 || n > 576) {
                        return "items: a count is 1 to 576 (a dispenser holds 9 stacks).";
                    }
                } catch (NumberFormatException e) {
                    return "items: '" + part + "' should read <item>*<count>.";
                }
            }
        }
        return null;
    }

    /** Null when {@code id} is a block a door can be made of: full, solid, pushable, no block entity. */
    static String doorBlockProblem(ServerLevel level, String id) {
        var rl = net.minecraft.resources.ResourceLocation.tryParse(id.contains(":") ? id : "minecraft:" + id);
        if (rl == null || !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(rl)) {
            return "there is no such block";
        }
        var state = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(rl).defaultBlockState();
        if (state.hasBlockEntity()) {
            return "it holds things, and a piston cannot move it";
        }
        if (state.getPistonPushReaction() != net.minecraft.world.level.material.PushReaction.NORMAL) {
            return "a piston cannot push it";
        }
        if (!state.isCollisionShapeFullBlock(level, BlockPos.ZERO)) {
            return "it is not a full block, so the door would have gaps";
        }
        return null;
    }

    static boolean conducts(ServerLevel level, String id) {
        var rl = net.minecraft.resources.ResourceLocation.tryParse(id);
        if (rl == null || !net.minecraft.core.registries.BuiltInRegistries.BLOCK.containsKey(rl)) {
            return false;
        }
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(rl).defaultBlockState()
                .isRedstoneConductor(level, BlockPos.ZERO);
    }

    static RsDir snap(double dx, double dz) {
        if (Math.abs(dx) >= Math.abs(dz)) {
            return dx >= 0 ? RsDir.EAST : RsDir.WEST;
        }
        return dz >= 0 ? RsDir.SOUTH : RsDir.NORTH;
    }

    static String str(JsonObject o, String k) {
        return o != null && o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString().trim() : "";
    }

    /** Why the thick door cannot go here (null when it can): the room inside must be open where it builds. */
    static String thickProblem(LevelView view, com.moddingfromamod.redstone.Frame f, int width, int[] box) {
        if (box == null) {
            return "it is not in a building's wall";
        }
        java.util.Set<RsPos> passage = new java.util.HashSet<>();
        for (int u = 0; u < width; u++) {
            for (int w = 1; w <= 3; w++) {
                passage.add(f.at(u, 0, w));
                passage.add(f.at(u, 1, w));
            }
        }
        for (RsPos p : PistonDoor.thickRoom(f, width)) {
            com.moddingfromamod.redstone.WorldView.Kind k = view.kind(p);
            boolean open = k == com.moddingfromamod.redstone.WorldView.Kind.AIR
                    || k == com.moddingfromamod.redstone.WorldView.Kind.NATURAL;
            // the surround may run into wall already there (a side wall in a small room); the way through may not
            boolean fine = open || !passage.contains(p) && k == com.moddingfromamod.redstone.WorldView.Kind.SOLID;
            if (!fine) {
                return "there is no room inside the wall (" + view.blockId(p).replace("minecraft:", "") + " at "
                        + p + ")";
            }
        }
        return null;
    }

    /**
     * Polls {@code probe} until {@code done} holds or {@code ticks} GAME ticks have passed (and at least six seconds),
     * at most 40 seconds of wall time. A self-test counted in wall time fails a working machine on a server that is
     * ticking slowly, and takes it back down.
     */
    static <T> T inGame(net.minecraft.server.level.ServerLevel level, int ticks, java.util.function.Supplier<T> probe,
            java.util.function.Predicate<T> done) {
        long start = AgentBridge.onServer(level::getGameTime, 10_000L);
        long wall = System.currentTimeMillis();
        T last = probe.get();
        while (!done.test(last)) {
            long ms = System.currentTimeMillis() - wall;
            long gone = AgentBridge.onServer(level::getGameTime, 10_000L) - start;
            if (ms > 40_000L || (gone >= ticks && ms > 6_000L)) {
                break;
            }
            try {
                Thread.sleep(100);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                break;
            }
            last = probe.get();
        }
        return last;
    }
}
