package com.moddingfromamod.agent.tools;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.McpTool;
import com.moddingfromamod.agent.Schemas;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.agent.nav.ArtifactLocator;
import com.moddingfromamod.agent.nav.ArtifactLocator.Artifact;
import com.moddingfromamod.builder.BuildRegistry;
import com.moddingfromamod.wish.reveal.TravelRing;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * <b>Take the child to something he already made.</b>
 *
 * <p>From real play, two consecutive wishes (paraphrased):
 *
 * <blockquote><i>"take me to the closest McTrain"</i> — the agent called {@code list_trains},
 * got the right answer, and then built a <b>second</b> McTrain at his feet, 2,900 blocks from the
 * one he meant. His next wish asked for the long McTrain he had been building, not the new one:
 * find it and take him there.</blockquote>
 *
 * <p>The first wish was marked <b>granted</b>, so no completion metric saw it. Nothing was missing:
 * {@code tp} is on the command allowlist and {@code list_trains} had already printed the
 * coordinates. The whole flow is shaped around <i>manifesting</i> something — {@code conjure_at}
 * locks where the wish will appear and the brief says "just build normally" — so a wish whose
 * answer is <i>move the child</i> had no verb in that shape, and the agent reached for the one it
 * had.
 *
 * <p>This is that verb. It builds nothing, which is the point.
 */
public final class TakeMeToTool implements McpTool {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger(TakeMeToTool.class);

    @Override
    public String name() {
        return "take_me_to";
    }

    @Override
    public String description() {
        return "Teleport the child to something he ALREADY made — "
                + "a building, a machine. "
                + "Use this whenever the wish is about GOING somewhere rather than making "
                + "something: \"take me to my castle\", \"teleport me to "
                + "my slushie machine\", \"where's "
                + "my dragon\", \"I want to go back to it\". It BUILDS NOTHING. Building a second "
                + "one where he is standing is not an answer to \"take me to it\" — he already has "
                + "the one he means, possibly thousands of blocks away, and a fresh copy is a "
                + "different thing that merely fits the words. If he asks you to build another one "
                + "here, that is a normal build wish, not this. It needs no plan_wish first: "
                + "going somewhere changes nothing in the world. "
                + "To go to a KIND of place instead (\"take me to a jungle\", \"a village\"), pass `place`: "
                + "the nearest one is found and he is taken there. To go to another dimension (\"take me to "
                + "the Nether\"), pass `dimension`. To go to a mod's structure, pass `structure` (its id). To go to a "
                + "CREATURE near him, his or not (\"take me to the wither storm\", \"take me to that ghast\", \"where's my "
                + "dragon\"), pass `creature`: its kind or name in his words, another mod's creatures too; he lands in front "
                + "of it, facing it, on a glass pad at its height if it is flying. To go to another player (\"take me to "
                + "Sam\"), pass `player`: never a tp you write yourself.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject s = Schemas.object();
        Schemas.prop(s, "what", "string", "What he called it — a name or an id, in his own words "
                + "(\"my castle\", \"the big tower\"). Leave it out only if he has made just one thing.");
        Schemas.prop(s, "place", "string", "Instead of `what`: a kind of place the finding compass knows, one of "
                + String.join(", ", placeWords()) + ", or ANY biome this world has, every installed mod's too, by its id (somemod:crystal_caves) or its name "
                + "in his words (\"the Candy Cavity\"). The nearest one is found and he is taken there: onto its "
                + "ground, or into its caves when it is underground.");
        Schemas.prop(s, "dimension", "string", "Instead of `what`: a dimension, one of " + String.join(", ", dimensions())
                + ". He lands on safe ground there.");
        Schemas.prop(s, "structure", "string", "Instead of `what`: an installed mod's structure id (like somemod:sky_temple). "
                + "The nearest one is found, in the dimension it stands in, and he is put on the ground there.");
        Schemas.prop(s, "player", "string", "Instead of `what`: another player's name. He is taken to that player, where this "
                + "world lets players visit each other (the same rule a tp to them answers to); the other player is told.");
        Schemas.prop(s, "creature", "string", "Instead of `what`: a creature near him (within about "
                + (int) com.moddingfromamod.wishbuilder.GoToServer.NEARBY_REACH + " blocks), his or anyone's, any mod's: "
                + "its kind or name in his words (\"wither storm\", \"ghast\", \"Sir Fluffy\"), an entity id "
                + "(witherstormmod:wither_storm), nearby:<entity id> for the nearest of that kind, or one of his creatures' "
                + "uuid. He is taken to where it is now, in front of it, facing it. Another player's creature is a visit: "
                + "the world's player_reach rule decides.");
        return s;
    }

    private static List<String> placeWords() {
        List<String> out = new ArrayList<>();
        for (String id : com.moddingfromamod.wishbuilder.BuilderGoTo.ids()) {
            if (com.moddingfromamod.wishbuilder.BuilderGoTo.word(id) != null) {
                out.add(com.moddingfromamod.wishbuilder.BuilderGoTo.word(id));
            }
        }
        return out;
    }

    private static List<String> dimensions() {
        List<String> out = new ArrayList<>();
        for (String id : com.moddingfromamod.wishbuilder.BuilderGoTo.ids()) {
            if (com.moddingfromamod.wishbuilder.BuilderGoTo.dimension(id) != null) {
                out.add(com.moddingfromamod.wishbuilder.BuilderGoTo.dimension(id));
            }
        }
        for (var p : com.moddingfromamod.wishbuilder.BuilderGoTo.installed()) {   // #401: a mod's dimensions
            if (p.id().startsWith(com.moddingfromamod.wishbuilder.BuilderGoTo.DIM)) {
                out.add(p.dimension());
            }
        }
        return out;
    }

    private static String arg(JsonObject args, String key) {
        return args.has(key) && !args.get(key).isJsonNull() && !args.get(key).getAsString().isBlank()
                ? args.get(key).getAsString().strip() : null;
    }

    @Override
    public ToolResult call(JsonObject args) {
        // The trip a branch starts (TravelRing): the teleport waits for the Go somewhere ring, so the answer waits for
        // the landing, and says so when he was not moved after all.
        TravelRing.Trip[] trip = new TravelRing.Trip[1];
        ToolResult r = route(args, trip);
        return landed(r, trip[0]);
    }

    /** {@code r}, once the trip it started has landed; an error when he was not moved after all. */
    static ToolResult landed(ToolResult r, TravelRing.Trip trip) {
        if (trip == null || r == null || r.isError()) {
            return r;
        }
        trip.await(TravelRing.LANDING_WAIT_MS);
        var out = trip.outcome();
        if (out == TravelRing.Outcome.STAYED_UNSAFE
                || out == TravelRing.Outcome.CALLED_OFF) {
            return ToolResult.error("He was NOT moved after all: " + trip.why() + ". Tell him so.");
        }
        return r;
    }

    private ToolResult route(JsonObject args, TravelRing.Trip[] trip) {
        if (arg(args, "structure") != null) {
            return toStructure(arg(args, "structure"), trip);   // #401: a mod's structure, in the dimension it stands in
        }
        if (arg(args, "player") != null) {
            return toPlayer(arg(args, "player"), trip);   // another player, where this world lets players visit
        }
        if (arg(args, "creature") != null) {
            return toCreature(arg(args, "creature"), trip);   // #401: one of his creatures, where it stands now
        }
        if (args.has("dimension") && !args.get("dimension").isJsonNull() && !args.get("dimension").getAsString().isBlank()) {
            return toDimension(args.get("dimension").getAsString().strip(), trip);   // A7: another dimension
        }
        if (args.has("place") && !args.get("place").isJsonNull() && !args.get("place").getAsString().isBlank()) {
            return toPlace(args.get("place").getAsString().strip(), trip);   // A7: a kind of place, not a thing he made
        }
        String what = args.has("what") && !args.get("what").isJsonNull()
                ? args.get("what").getAsString() : "";
        final com.moddingfromamod.marshal.WishRun run = com.moddingfromamod.agent.AgentContext.currentRun();
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                List<Artifact> known = everythingWithAPosition();
                ArtifactLocator.Match m = ArtifactLocator.resolve(what, known);

                if (m.isAmbiguous()) {
                    StringBuilder sb = new StringBuilder("Which one does he mean? ");
                    sb.append(m.miss()).append(":\n");
                    for (Artifact a : m.ambiguous()) {
                        sb.append("  - ").append(a.describe()).append('\n');
                    }
                    // ASK, do not pick. He arrives somewhere plausible either way, so a wrong
                    // guess is indistinguishable from a right one from where he is standing.
                    sb.append("Ask him which, then call take_me_to again with that name.");
                    return ToolResult.ok(sb.toString());
                }
                if (!m.found()) {
                    StringBuilder sb = new StringBuilder("Cannot take him there — " + m.miss() + ".");
                    // a building he HAS whose position is not known here — say so, plainly,
                    // rather than let the agent build a second one or guess where the first is.
                    String lost = lostBuilding(what);
                    if (lost != null) {
                        sb.append("\n").append(lost);
                    }
                    if (!known.isEmpty()) {
                        sb.append("\nThings he has made that I can take him to:\n");
                        for (Artifact a : known) {
                            sb.append("  - ").append(a.describe()).append('\n');
                        }
                    }
                    return ToolResult.ok(sb.toString());
                }

                Artifact a = m.best();
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                Went went = take(server, p, a, trip, null);
                if (went.refused() != null) {
                    return ToolResult.error(went.refused());
                }
                if (run != null) {
                    run.wentTo(a.id());   // so it can be taught as `wishvisit <id>`
                }
                return ToolResult.ok("Took him to " + a.describe() + ".\n"
                        + "He is standing at " + went.at() + ", right by it. Nothing was "
                        + "built — this is the one he already had.\n"
                        + "He came from " + went.from() + "; if he asks to go back, that "
                        + "is the spot.\n"
                        + "To make this a button on the watch, teach add_template commands "
                        + "[\"" + VISIT + " " + a.id() + "\"] — it FINDS the " + a.kind() + " each time, "
                        + "wherever it is then.");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * A7: take him to the nearest place of a kind (a biome, a structure), found by the finding compass's own search
     * ({@code item/Locate.find}). Refused, unsearched, where a world keeps a wish on his own base (as {@code WishLocate}
     * answers {@code locate}): every place a search finds is off it.
     */
    private ToolResult toPlace(String place, TravelRing.Trip[] trip) {
        String word = com.moddingfromamod.wishbuilder.BuilderGoTo.word(
                com.moddingfromamod.wishbuilder.BuilderGoTo.PREFIX + place.toLowerCase(java.util.Locale.ROOT)
                        .replace(' ', '_').replace("minecraft:", ""));
        com.moddingfromamod.item.LocateTargets.Target closed = word == null ? null
                : com.moddingfromamod.item.LocateTargets.of(word);
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                com.moddingfromamod.item.LocateTargets.Target t = closed;
                if (t == null) {   // any biome this world has, every mod's too, by its id or its name
                    var m = com.moddingfromamod.item.LocateTargets.biome(place, biomeIds(server));
                    if (!m.choices().isEmpty()) {
                        return ToolResult.ok("More than one biome is called '" + place + "': "
                                + String.join(", ", m.choices()) + ". He was not moved. Ask him which, then call "
                                + "take_me_to again with that id as `place`.");
                    }
                    if (!m.found()) {
                        return ToolResult.error("'" + place + "' is not a place I can take him: one of "
                                + String.join(", ", placeWords()) + ", or any biome this world has, by its id "
                                + "(like somemod:crystal_caves) or its name.");
                    }
                    t = m.target();
                }
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                var rules = com.moddingfromamod.world.WorldRulesService.current();
                if (rules.baseReach()) {
                    var bases = com.moddingfromamod.world.WorldModuleHost.liveBases();
                    return ToolResult.error("REFUSED — on this world a wish only takes him around his own "
                            + (bases == null ? "base" : bases.noun()) + ", and " + t.said()
                            + " is somewhere off it. He was not moved. Tell him so.");
                }
                ServerLevel level = p.level();
                var found = com.moddingfromamod.item.Locate.find(level, p.blockPosition(), t);
                if (found.isEmpty()) {
                    return ToolResult.ok(com.moddingfromamod.item.LocateTargets.notFound(t)
                            + " He was not moved; tell him so.");
                }
                BlockPos at = landing(level, found.get(), t);
                BlockPos from = p.blockPosition();
                trip[0] = TravelRing.go(p, TravelRing.Target.at(
                        level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot(), p.getXRot()).thisWish());
                LOGGER.info("took {} to {} at {} (from {})", p.getScoreboardName(), t.word(), at.toShortString(),
                        from.toShortString());
                return ToolResult.ok("Took him to " + t.said() + ". He is standing at " + at.toShortString()
                        + ". He came from " + from.toShortString() + "; if he asks to go back, that is the spot.");
            }, 60_000L);   // a rare mod biome far off is a longer search than a village
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /** Every biome this world has, vanilla's and every installed mod's, as ids. */
    static List<String> biomeIds(net.minecraft.server.MinecraftServer server) {
        List<String> out = new ArrayList<>();
        server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.BIOME).listElementIds()
                .forEach(k -> out.add(k.location().toString()));
        return out;
    }

    /**
     * A7: take him to another dimension. The End: its obsidian platform, made as the game makes it for anyone arriving.
     * The Nether: his own spot scaled down (as a portal would), on the nearest safe ground, or a small obsidian ledge in
     * the air where none is near. The Overworld: the world's spawn, on the ground. The world's base reach refuses it.
     */
    private ToolResult toDimension(String dimension, TravelRing.Trip[] trip) {
        String d = dimension.toLowerCase(java.util.Locale.ROOT).replace(' ', '_');
        String id = com.moddingfromamod.wishbuilder.BuilderGoTo.DIM + (d.contains(":") ? d : "minecraft:" + d);
        if (com.moddingfromamod.wishbuilder.BuilderGoTo.dimension(id) == null) {
            return ToolResult.error("'" + dimension + "' is not a dimension I can take him to: one of "
                    + String.join(", ", dimensions()) + ".");
        }
        String said = com.moddingfromamod.wishbuilder.BuilderGoTo.said(id);
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                var rules = com.moddingfromamod.world.WorldRulesService.current();
                if (rules.baseReach()) {
                    var bases = com.moddingfromamod.world.WorldModuleHost.liveBases();
                    return ToolResult.error("REFUSED — on this world a wish only takes him around his own "
                            + (bases == null ? "base" : bases.noun()) + ", and " + said
                            + " is somewhere off it. He was not moved. Tell him so.");
                }
                var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                        net.minecraft.resources.ResourceLocation.parse(com.moddingfromamod.wishbuilder.BuilderGoTo.dimension(id)));
                ServerLevel level = server.getLevel(key);
                if (level == null) {
                    return ToolResult.ok("This world has no " + said + ". He was not moved; tell him so.");
                }
                if (p.level() == level) {
                    return ToolResult.ok("He is already in " + said + ". He was not moved; tell him so.");
                }
                BlockPos at = arrival(level, p);
                BlockPos from = p.blockPosition();
                String fromWorld = p.level().dimension().location().toString();
                trip[0] = TravelRing.go(p, TravelRing.Target.at(
                        level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot(), p.getXRot()).thisWish());
                LOGGER.info("took {} to {} at {} (from {} in {})", p.getScoreboardName(), level.dimension().location(),
                        at.toShortString(), from.toShortString(), fromWorld);
                return ToolResult.ok("Took him to " + said + ". He is standing at " + at.toShortString() + ". He came from "
                        + from.toShortString() + " in " + fromWorld + "; to go back, take him to that dimension.");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * #401: take him to the nearest of an installed mod's structure, searched in the dimension its world generation
     * places it in (from his spot scaled as a portal scales it), and put him on the ground there: the same search and
     * ground {@code locate} answers with ({@link WishLocate}). The world's base reach refuses it.
     */
    private ToolResult toStructure(String id, TravelRing.Trip[] trip) {
        String sid = id.toLowerCase(java.util.Locale.ROOT);
        String pick = com.moddingfromamod.wishbuilder.BuilderGoTo.STRUCTURE + sid;
        String said = com.moddingfromamod.wishbuilder.BuilderGoTo.modPlace(pick) != null
                ? com.moddingfromamod.wishbuilder.BuilderGoTo.said(pick) : com.moddingfromamod.wishbuilder.BuilderGoTo.readable(sid);
        if (net.minecraft.resources.ResourceLocation.tryParse(sid) == null) {
            return ToolResult.error("'" + id + "' is not a structure id: write it like somemod:sky_temple.");
        }
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                var rules = com.moddingfromamod.world.WorldRulesService.current();
                if (rules.baseReach()) {
                    var bases = com.moddingfromamod.world.WorldModuleHost.liveBases();
                    return ToolResult.error("REFUSED — on this world a wish only takes him around his own "
                            + (bases == null ? "base" : bases.noun()) + ", and a " + said
                            + " is somewhere off it. He was not moved. Tell him so.");
                }
                var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.STRUCTURE,
                        net.minecraft.resources.ResourceLocation.parse(sid));
                if (server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.STRUCTURE).get(key).isEmpty()) {
                    return ToolResult.error("There is no structure called '" + sid + "' in this world.");
                }
                ServerLevel level = p.level();
                BlockPos from = p.blockPosition();
                List<String> where = com.moddingfromamod.modfacts.ModFactsStore.whereOf(sid);
                var place = com.moddingfromamod.wishbuilder.BuilderGoTo.modPlace(pick);
                if ((where == null || where.isEmpty()) && place != null) {
                    where = List.of(place.dimension());   // the dimension the Builder's pick says it stands in
                }
                String dim = WishLocate.searchDimension(level.dimension().location().toString(), where);
                for (ServerLevel other : server.getAllLevels()) {
                    if (other != level && other.dimension().location().toString().equals(dim)) {
                        double k = level.dimensionType().coordinateScale() / other.dimensionType().coordinateScale();
                        from = BlockPos.containing(from.getX() * k, from.getY(), from.getZ() * k);
                        level = other;
                        break;
                    }
                }
                var t = new com.moddingfromamod.item.LocateTargets.Target(sid,
                        com.moddingfromamod.item.LocateTargets.Kind.STRUCTURE, List.of(sid), said);
                var found = structureSearch.find(level, from, t);
                if (found.isEmpty()) {
                    LOGGER.info("take_me_to structure {}: none found in {} from {}", sid, level.dimension().location(),
                            from.toShortString());
                    return ToolResult.ok("There is no " + said + " anywhere near. He was not moved; tell him so.");
                }
                BlockPos at = found.get();
                BlockPos ground = WishLocate.groundAt(level, at.getX(), at.getZ());
                if (ground == null) {
                    return ToolResult.ok("The nearest " + said + " has no open ground to stand on (rock or lava all the "
                            + "way down). He was not moved; tell him so.");
                }
                BlockPos land = standingAt(level, ground);
                BlockPos was = p.blockPosition();
                String fromWorld = p.level().dimension().location().toString();
                trip[0] = TravelRing.go(p, TravelRing.Target.at(
                        level, land.getX() + 0.5, land.getY(), land.getZ() + 0.5, p.getYRot(), p.getXRot()).thisWish());
                LOGGER.info("took {} to {} at {} in {} (from {} in {})", p.getScoreboardName(), sid, land.toShortString(),
                        level.dimension().location(), was.toShortString(), fromWorld);
                return ToolResult.ok("Took him to a " + said + ". He is standing at " + land.toShortString() + " in "
                        + level.dimension().location() + ". He came from " + was.toShortString() + " in " + fromWorld + ".");
            }, 120_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /** The structure search: vanilla's ({@code Locate.find}). A GameTest's world generates no structures, so it hands in one. */
    public interface StructureSearch {
        java.util.Optional<BlockPos> find(ServerLevel level, BlockPos from, com.moddingfromamod.item.LocateTargets.Target t);
    }

    public static volatile StructureSearch structureSearch = com.moddingfromamod.item.Locate::find;

    /**
     * Take him to another player playing here: the world's {@code player_reach} rule, the visit cooldown and the line
     * the other player reads are {@code PlayerVisits.decide}'s, the same a {@code tp} to him answers to, so every path
     * agrees. He lands beside the other player.
     */
    private ToolResult toPlayer(String name, TravelRing.Trip[] trip) {
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                if (com.moddingfromamod.world.PlayerVisits.mode() != com.moddingfromamod.agent.PlayerReach.Mode.OPEN) {
                    // the rule first: where visiting is off, who is playing is never looked up or said
                    p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                            com.moddingfromamod.world.PlayerVisits.offLine()));
                    return ToolResult.error("REFUSED — on this world players do not visit each other (its player_reach "
                            + "rule). He was told why and was not moved.");
                }
                ServerPlayer host = null;
                for (ServerPlayer o : server.getPlayerList().getPlayers()) {
                    if (o != p && o.getScoreboardName().equalsIgnoreCase(name.strip())
                            && com.moddingfromamod.marshal.PlayerKind.isChild(o.getUUID())
                            && !com.moddingfromamod.world.Findable.hidden(o)) {   // #412: as if not here
                        host = o;
                    }
                }
                if (host == null) {
                    return ToolResult.ok("Nobody called " + name + " is playing here now. He was not moved; tell him so.");
                }
                if (!com.moddingfromamod.world.PlayerVisits.decide(p, host)) {
                    return ToolResult.error("REFUSED — he may not go to " + host.getScoreboardName() + " now (this world's "
                            + "player_reach rule, or he just visited). He was told why and was not moved.");
                }
                BlockPos from = p.blockPosition();
                String fromWorld = p.level().dimension().location().toString();
                ServerLevel level = host.level();
                BlockPos at = safeSpotAbove(level, host.blockPosition().relative(host.getDirection().getOpposite()));
                trip[0] = TravelRing.go(p, TravelRing.Target.at(
                        level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5, p.getYRot(), p.getXRot()).following(host).thisWish());
                LOGGER.info("took {} to {} at {} (from {} in {})", p.getScoreboardName(), host.getScoreboardName(),
                        at.toShortString(), from.toShortString(), fromWorld);
                return ToolResult.ok("Took him to " + host.getScoreboardName() + ", who was told. He is standing at "
                        + at.toShortString() + ". He came from " + from.toShortString() + " in " + fromWorld + ".");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * #446: take him to a creature near him, his or anyone's, found by {@link #creatureFor}; he lands in front of it,
     * facing it, on a pad at its height where it flies ({@code WishGo.creatureLanding}). Another player's creature is a
     * visit: the world's {@code player_reach} rule allows it or not. The base reach is {@link #take}'s. The Builder's
     * "Creatures near me" and "My things" picks and the Apprentice's typed words lower to this, so every way lands alike.
     */
    private ToolResult toCreature(String which, TravelRing.Trip[] trip) {
        try {
            return AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                if (server == null) {
                    return ToolResult.error("The world is not running.");
                }
                ServerPlayer p = com.moddingfromamod.agent.ActingChild.person(server);
                if (p == null) {
                    return ToolResult.noPlayerOnline(com.moddingfromamod.agent.ActingChild.whyNobody(server, name(),
                            "Nobody is in the world to take anywhere."));
                }
                net.minecraft.world.entity.Entity m = creatureFor(server, p, which);
                if (m == null) {
                    return ToolResult.ok("There is no " + which.replaceFirst("^" + com.moddingfromamod.wishbuilder.BuilderGoTo.NEARBY, "")
                            + " anywhere near him now (within " + (int) com.moddingfromamod.wishbuilder.GoToServer.NEARBY_REACH
                            + " blocks, loaded). He was not moved; tell him so.");
                }
                boolean his = p.getUUID().equals(com.moddingfromamod.wishbuilder.GoToServer.ownerOf(m));
                String n = creatureName(m);
                Went w = toCreature(server, p, m, trip);
                if (w.refused() != null) {
                    return ToolResult.error(w.refused());
                }
                return ToolResult.ok("Took him to " + (his ? "his " : "the ") + n + ". He is standing at " + w.at()
                        + ", in front of it, facing it. He came from " + w.from()
                        + "; if he asks to go back, that is the spot. Nothing was made or kept.");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * #446: take {@code p} to creature {@code m}, the one way both the tool and {@code wishvisit} do it: another player's
     * creature is a visit ({@code player_reach}; off, he is told and stays), then {@link #take}'s base reach, the creature
     * landing and the ring. With {@code trip} it is the wish's own trip; without, as {@link #take} says. Server thread.
     */
    static Went toCreature(net.minecraft.server.MinecraftServer server, ServerPlayer p, net.minecraft.world.entity.Entity m,
                           TravelRing.Trip[] trip) {
        java.util.UUID owner = com.moddingfromamod.wishbuilder.GoToServer.ownerOf(m);
        if (owner != null && !p.getUUID().equals(owner)
                && com.moddingfromamod.world.PlayerVisits.mode() != com.moddingfromamod.agent.PlayerReach.Mode.OPEN) {
            // another player's creature is a visit: where visiting is off, he is told so, as a visit is
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal(
                    com.moddingfromamod.world.PlayerVisits.offLine()));
            return Went.refused("REFUSED — that creature is another player's, and on this world players do "
                    + "not visit each other (its player_reach rule). He was told why and was not moved.");
        }
        BlockPos at = m.blockPosition();
        return take(server, p, new Artifact("creature", m.getStringUUID(), creatureName(m), at.getX(), at.getY(),
                at.getZ(), m.level().dimension().location().toString()), trip, m);
    }

    /** A creature's name as he knows it: a wished one's species or the name it wears, else its kind's. */
    static String creatureName(net.minecraft.world.entity.Entity m) {
        return m instanceof net.minecraft.world.entity.Mob mob ? com.moddingfromamod.wishbuilder.GoToServer.name(mob)
                : com.moddingfromamod.wishbuilder.GoToServer.kindName(m);
    }

    /**
     * #446: <b>which creature {@code which} means</b>, the one resolver every way of going to a creature uses: a uuid
     * (one of his on "My things", wherever it is loaded); {@code nearby:<kind>} or a bare entity id (the nearest of that
     * kind near him, the Builder's "Creatures near me"); otherwise his words, found as an {@code at} finds a creature
     * ({@code PlaceFinder.creatureNamed}: a wished creature before a real mob, his own first, then the nearest). Null when
     * none is near. Server thread.
     */
    static net.minecraft.world.entity.Entity creatureFor(net.minecraft.server.MinecraftServer server, ServerPlayer p,
                                                        String which) {
        String w = which == null ? "" : which.strip();
        if (w.isEmpty()) {
            return null;
        }
        try {
            java.util.UUID.fromString(w);
            return com.moddingfromamod.wishbuilder.GoToServer.creature(server, w);
        } catch (IllegalArgumentException notAUuid) {
            // a kind or his words
        }
        String kind = com.moddingfromamod.wishbuilder.BuilderGoTo.nearby(w);
        if (kind == null && w.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            kind = w;   // an entity id, as the agent may write it
        }
        if (kind != null) {
            return com.moddingfromamod.wishbuilder.GoToServer.nearestOfKind(p, kind);
        }
        return com.moddingfromamod.place.PlaceFinder.creatureNamed(p, w,
                com.moddingfromamod.wishbuilder.GoToServer.NEARBY_REACH);
    }

    /** Where he arrives in {@code level} (see {@link #toDimension}). Server thread. */
    static BlockPos arrival(ServerLevel level, ServerPlayer p) {
        if (level.dimension() == net.minecraft.world.level.Level.END) {
            BlockPos spawn = ServerLevel.END_SPAWN_POINT;
            net.minecraft.world.level.levelgen.feature.EndPlatformFeature.createEndPlatform(level, spawn.below(), true);
            return spawn;
        }
        if (level.dimension() == net.minecraft.world.level.Level.NETHER) {
            double scale = net.minecraft.world.level.dimension.DimensionType.getTeleportationScale(
                    p.level().dimensionType(), level.dimensionType());
            BlockPos centre = level.getWorldBorder().clampToBounds(p.getX() * scale, 64, p.getZ() * scale);
            BlockPos safe = netherGround(level, centre);
            if (safe != null) {
                return safe;
            }
            // nowhere safe near: a 3x3 obsidian ledge with air above it, as a portal's arrival makes
            return ledge(level, new BlockPos(centre.getX(), 70, centre.getZ()));
        }
        if (!level.dimension().location().getNamespace().equals("minecraft")) {   // #401: a mod's dimension
            double scale = net.minecraft.world.level.dimension.DimensionType.getTeleportationScale(
                    p.level().dimensionType(), level.dimensionType());
            BlockPos centre = level.getWorldBorder().clampToBounds(p.getX() * scale, 64, p.getZ() * scale);
            BlockPos ground = WishLocate.groundAt(level, centre.getX(), centre.getZ());
            if (ground != null && ground.getY() > level.getMinY() + 1) {
                return standingAt(level, ground);
            }
            return ledge(level, new BlockPos(centre.getX(), Math.max(level.getMinY() + 8, 70), centre.getZ()));
        }
        return safeSpotAbove(level, com.moddingfromamod.item.GoHome.surface(level, level.getSharedSpawnPos()));
    }

    /**
     * Where he stands at what {@link WishLocate#groundAt} found. Under a roof that is already the free spot on the ground
     * (climbing past a plant there left him in the air above it); elsewhere it is a heightmap's, which can be in leaves.
     */
    private static BlockPos standingAt(ServerLevel level, BlockPos ground) {
        return level.dimensionType().hasCeiling() ? ground : safeSpotAbove(level, ground);
    }

    /** A 3x3 obsidian ledge with air above it, as a portal's arrival makes; where he stands on it. */
    static BlockPos ledge(ServerLevel level, BlockPos ledge) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                level.setBlockAndUpdate(ledge.offset(dx, -1, dz), net.minecraft.world.level.block.Blocks.OBSIDIAN.defaultBlockState());
                for (int dy = 0; dy < 3; dy++) {
                    level.setBlockAndUpdate(ledge.offset(dx, dy, dz), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState());
                }
            }
        }
        return ledge;
    }

    /**
     * The nearest Nether spot within 16 blocks with solid, not burning ground and two blocks of air, or null. One column
     * scan for take_me_to and locate (#403): {@link WishLocate#standY}, the highest such spot from y 110 down to 32 in
     * each column, with this tool's own rule on top (never magma, never a fluid underfoot); the ledge is the caller's.
     */
    static BlockPos netherGround(ServerLevel level, BlockPos centre) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int r = 0; r <= 16; r += 2) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int x = centre.getX() + dx;
                    int z = centre.getZ() + dz;
                    int y = WishLocate.standY(110, 31, yy -> {
                        at.set(x, yy, z);
                        var below = level.getBlockState(at);
                        return below.isFaceSturdy(level, at, net.minecraft.core.Direction.UP)
                                && !below.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                                && level.getFluidState(at).isEmpty();
                    }, yy -> {
                        at.set(x, yy, z);
                        return level.getBlockState(at).isAir();
                    });
                    if (y != Integer.MIN_VALUE) {
                        return new BlockPos(x, y, z);
                    }
                }
            }
        }
        return null;
    }

    /**
     * Where he lands at a found place: on the ground above it. A cave is found in three dimensions and he lands in its
     * air; anywhere else he lands on the surface, never underground where a 3D search or a structure's corner was.
     *
     * <p>A far find is usually in a chunk nobody has loaded, and an unloaded chunk's heightmap reads as the bottom of
     * the world (a woodland mansion once landed him at y −63, in the bedrock). So the chunk is loaded first and the
     * surface measured on it, as {@code WishLocate.groundAt} does. That costs nothing new: the safe-spot climb below
     * reads its blocks, which loaded it anyway. Both the ring's trip and the ring-off teleport get this height, and the
     * ring still judges the landing and looks near it when it is not safe.
     */
    static BlockPos landing(ServerLevel level, BlockPos found, com.moddingfromamod.item.LocateTargets.Target t) {
        if (t.word().contains("cave") && com.moddingfromamod.item.LocateTargets.of(t.word()) != null) {
            return safeSpotAbove(level, found);   // the compass's own cave words; a mod's caves are below
        }
        level.getChunk(found.getX() >> 4, found.getZ() >> 4);   // measure on the loaded chunk, never an empty heightmap
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                found.getX(), found.getZ());
        BlockPos surface = new BlockPos(found.getX(), y, found.getZ());
        if (t.kind() == com.moddingfromamod.item.LocateTargets.Kind.BIOME && found.getY() < y - UNDERGROUND
                && !isBiome(level, surface, t)) {
            // An underground biome (a mod's cave world, like Alex's Caves' Candy Cavity): its surface is some other
            // biome, so landing there would miss it. He goes into its own open air instead.
            BlockPos cave = caveSpot(level, found);
            if (cave != null) {
                return cave;
            }
        }
        return safeSpotAbove(level, surface);
    }

    /** How far under the surface a found biome must be before it counts as underground. */
    static final int UNDERGROUND = 8;

    private static boolean isBiome(ServerLevel level, BlockPos at, com.moddingfromamod.item.LocateTargets.Target t) {
        var h = level.getBiome(at);
        for (String id : t.ids()) {
            if (id.startsWith("#") ? h.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BIOME,
                    net.minecraft.resources.ResourceLocation.parse(id.substring(1))))
                    : h.is(net.minecraft.resources.ResourceLocation.parse(id))) {
                return true;
            }
        }
        return false;
    }

    /** How far, across and up or down, {@link #caveSpot} looks for open air. */
    static final int CAVE_REACH = 16;

    /**
     * The nearest spot near {@code found} he can stand in underground: two blocks of air over a solid floor. The biome
     * search samples every few blocks, so its answer is often inside rock; the cave it belongs to is close by. Null
     * when there is no such air within reach.
     */
    static BlockPos caveSpot(ServerLevel level, BlockPos found) {
        BlockPos best = null;
        long bestD = Long.MAX_VALUE;
        int minY = level.getMinY() + 1;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (int dx = -CAVE_REACH; dx <= CAVE_REACH; dx++) {
            for (int dz = -CAVE_REACH; dz <= CAVE_REACH; dz++) {
                for (int dy = -CAVE_REACH; dy <= CAVE_REACH; dy++) {
                    long d = (long) dx * dx + (long) dy * dy * 4 + (long) dz * dz;   // level ground first
                    if (d >= bestD) {
                        continue;
                    }
                    int y = found.getY() + dy;
                    if (y < minY) {
                        continue;
                    }
                    at.set(found.getX() + dx, y, found.getZ() + dz);
                    if (standable(level, at)) {
                        best = at.immutable();
                        bestD = d;
                    }
                }
            }
        }
        return best;
    }

    private static boolean standable(ServerLevel level, BlockPos at) {
        return level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir()
                && level.getBlockState(at.below()).isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP);
    }

    /**
     * Why a building {@code what} names is not somewhere to go — taken down, in another
     * world, or built before positions were saved — or null when no such building is saved.
     */
    static String lostBuilding(String what) {
        List<Artifact> lost = new ArrayList<>();
        for (String id : BuildRegistry.ids()) {
            var plan = BuildRegistry.get(id);
            if (plan != null && !BuildRegistry.standing(id)) {
                lost.add(new Artifact("building", id, plan.name(), 0, 0, 0, ""));
            }
        }
        if (lost.isEmpty()) {
            return null;
        }
        ArtifactLocator.Match m = ArtifactLocator.resolve(what, lost);
        return m.found() ? BuildRegistry.whyNotHere(m.best().id()) : null;
    }

    /** The replay command for this tool: {@code wishvisit <id>}, see {@link #register}. */
    public static final String VISIT = "wishvisit";

    /**
     * Take {@code p} to {@code a}: the reach rule, the landing (a building's front, as {@code WishGo.thingLanding}
     * finds it; otherwise a safe spot above its anchor), the teleport.
     * Shared by the tool and {@code wishvisit}, so a taught button obeys exactly what the agent did.
     *
     * @return where he went, or why not (he was not moved)
     */
    static Went take(net.minecraft.server.MinecraftServer server, ServerPlayer p, Artifact a) {
        return take(server, p, a, null, null);
    }

    /**
     * As above. The teleport goes through the Go somewhere ring ({@code TravelRing}), aimed again at {@code follow} (a
     * creature that walks) until he lands. With {@code trip} (a holder the tool reads, and waits on) it is the wish's
     * own trip; without one ({@code wishvisit}, on the server thread) the trip is under way when this returns, and
     * folds the pillar of the served wish running it, if any.
     */
    static Went take(net.minecraft.server.MinecraftServer server, ServerPlayer p, Artifact a,
                     TravelRing.Trip[] trip, net.minecraft.world.entity.Entity follow) {
        // THE REACH RULE'S DESTINATION HALF. On an islands world every child's things
        // are in one list, so "take me to the castle" could land him on a neighbour's island.
        // BaseReach cannot see the destination before this tool resolves it, so the check
        // is here, where it is known — and it refuses rather than picks another. Asked of
        // Bases, so a world whose bases are plots rather than islands is judged alike.
        var bases = com.moddingfromamod.world.WorldModuleHost.liveBases();
        var rulesNow = com.moddingfromamod.world.WorldRulesService.loadedOrNull();
        if (bases != null && (rulesNow == null || rulesNow.baseReach())) {
            var mine = bases.baseOf(p.getUUID());
            boolean home = mine != null
                    // the recorded dimension is String.valueOf(a key), "null" when unknown
                    && (a.dimension() == null || a.dimension().isEmpty()
                        || "null".equals(a.dimension()) || a.dimension().contains("overworld"))
                    && mine.area().contains(a.x() + 0.5, a.z() + 0.5);
            if (!home) {
                String noun = bases.noun();
                return Went.refused("REFUSED — NOT HIS " + noun.toUpperCase(java.util.Locale.ROOT)
                        + ": take_me_to did not run and he "
                        + "was not moved. " + a.describe() + " is not on his own " + noun + ", and on "
                        + "this world a wish only takes him around his own. Tell him so, or take "
                        + "him to something he made on his " + noun + ".");
            }
        }
        ServerLevel level = com.moddingfromamod.agent.ArtifactLevel
                .resolve(server, dimensionKeyOf(a));
        // WHERE HE WAS, read before he is moved. This is what makes "take me back" a real
        // answer rather than a second guess, and it is why this tool is REVERSIBLE in
        // UndoContract: the inverse exists and is in the agent's hands.
        BlockPos from = p.blockPosition();
        // A building: its front, facing it, the one landing every way of going to a thing he made uses
        // (WishGo.thingLanding; his typed "take me to my stone hut" lands there). The anchor is a corner of the
        // foundation, and the first free blocks above it were the roof. Anything else, or a building the finder
        // cannot place: the first free blocks above its anchor.
        java.util.Optional<com.moddingfromamod.wish.WishGo.Arrival> front = follow == null && "building".equals(a.kind())
                ? com.moddingfromamod.wish.WishGo.thingLanding(p, a.id()) : java.util.Optional.empty();
        BlockPos at;
        TravelRing.Target target;
        if (follow != null) {
            // #446: a creature, any size: in front of it, facing it, on a pad at its height where it flies; landed again
            // as he arrives if it has moved off since (its own landing, never "the block behind it", which in a big one
            // is inside it)
            var c = com.moddingfromamod.wish.WishGo.creatureLanding(p, follow);
            at = BlockPos.containing(c.x(), c.y(), c.z());
            double ox = follow.getX(), oy = follow.getY(), oz = follow.getZ();
            target = TravelRing.Target.at(c.level(), c.x(), c.y(), c.z(), c.yaw(), c.pitch()).following(follow, e -> {
                if (e.distanceToSqr(ox, oy, oz) < 4) {
                    return null;   // where it was: the landing made for it stands
                }
                var again = com.moddingfromamod.wish.WishGo.creatureLanding(p, e);
                return new double[] {again.x(), again.y(), again.z(), again.yaw(), again.pitch()};
            });
        } else if (front.isPresent()) {
            var f = front.get();
            at = BlockPos.containing(f.x(), f.y(), f.z());
            target = TravelRing.Target.at(f.level(), f.x(), f.y(), f.z(), f.yaw(), f.pitch());
        } else {
            at = safeSpotAbove(level, new BlockPos(a.x(), a.y(), a.z()));
            target = TravelRing.Target.at(level == null ? p.level() : level, at.getX() + 0.5, at.getY(),
                    at.getZ() + 0.5, p.getYRot(), p.getXRot());
        }
        // The tool's trip is its wish's (the pillar folds into the ring). A wishvisit run by a ready-made Go somewhere
        // (a watch button, a saved or served wish: ServedFanfare runs its plan while its pillar still stands) is that
        // served wish's, and folds its pillar the same way; typed by hand it has no wish.
        TravelRing.Trip t = TravelRing.go(p, trip != null ? target.thisWish()
                : target.ofWish(com.moddingfromamod.wish.WishProgress.servedWish()));
        if (trip != null) {
            trip[0] = t;
        }
        LOGGER.info("took {} to {} at {} (from {})", p.getScoreboardName(), a.id(),
                at.toShortString(), from.toShortString());
        return new Went(null, at.toShortString(), from.toShortString());
    }

    /** What {@link #take} did: {@code refused} is null when he went. */
    record Went(String refused, String at, String from) {
        static Went refused(String why) {
            return new Went(why, null, null);
        }
    }

    /**
     * {@code /wishvisit <id>} — the button form of {@code take_me_to}. A REPLAY command
     * (permission 2, the executor's level; hidden from a child's tab list): it looks the build
     * up by id EVERY time and takes him to where it is now, never to remembered
     * coordinates, so a button keeps working after the thing is moved or rebuilt.
     */
    public static void register(com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> d) {
        d.register(net.minecraft.commands.Commands.literal(VISIT)
                .requires(src -> src.hasPermission(2))
                // greedyString, not word(): a forked building is `<id>~<short uuid>` and
                // brigadier's word() refuses `~`.
                .then(net.minecraft.commands.Commands.argument("id",
                                com.mojang.brigadier.arguments.StringArgumentType.greedyString())
                        .executes(ctx -> {
                            ServerPlayer p = ctx.getSource().getPlayerOrException();
                            String id = com.mojang.brigadier.arguments.StringArgumentType.getString(ctx, "id").trim();
                            Artifact a = byId(everythingWithAPosition(), id);
                            // #446: not a saved place: a creature, as take_me_to's creature finds it (nearby:<kind>, a
                            // kind or name, his creature's uuid), by the same resolver, reach rules, landing and ring
                            net.minecraft.world.entity.Entity m = a != null ? null
                                    : creatureFor(ctx.getSource().getServer(), p, id);
                            if (a == null && m == null) {
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal(
                                        "I can't find '" + id + "' any more."));
                                return 0;
                            }
                            if (m != null) {
                                a = new Artifact("creature", m.getStringUUID(), creatureName(m), m.getBlockX(),
                                        m.getBlockY(), m.getBlockZ(), m.level().dimension().location().toString());
                            }
                            String said = m == null || p.getUUID().equals(
                                    com.moddingfromamod.wishbuilder.GoToServer.ownerOf(m)) ? "your " + a.name() : "the " + a.name();
                            if ((m != null ? toCreature(ctx.getSource().getServer(), p, m, null)
                                    : take(ctx.getSource().getServer(), p, a)).refused() != null) {
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal(
                                        "That one isn't somewhere I can take you."));
                                return 0;
                            }
                            // said when he is there: the ring takes him under a second later (at once, switched off)
                            var src = ctx.getSource();
                            TravelRing.Trip trip = TravelRing.lastTrip(p.getUUID());
                            if (trip != null) {
                                trip.then(t -> {
                                    if (t.outcome() == TravelRing.Outcome.WENT) {
                                        src.sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                                "✨ Here's " + said + "!"), false);
                                    }
                                });
                            }
                            return 1;
                        })));
    }

    /** Exact id, case-insensitive; null when nothing has it. Pure. */
    static Artifact byId(List<Artifact> known, String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        for (Artifact a : known) {
            if (a.id().equalsIgnoreCase(id.strip())) {
                return a;
            }
        }
        return null;
    }

    /**
     * Everything he has made that recorded WHERE it is.
     *
     * <p>Creatures are deliberately absent: {@code SpeciesRegistry} stores what a species IS, not
     * where any individual of it is standing, and a creature walks. "Where's my dragon" needs an
     * entity lookup rather than a registry read, and answering it with a stale spawn point would
     * be the same kind of confident-but-wrong answer this tool exists to stop.
     */
    static List<Artifact> everythingWithAPosition() {
        List<Artifact> out = new ArrayList<>();
        for (String id : BuildRegistry.ids()) {
            Long packed = BuildRegistry.anchorOf(id);
            var plan = BuildRegistry.get(id);
            // STANDING, not merely remembered: one taken down is air at a remembered corner.
            if (packed != null && plan != null && BuildRegistry.standing(id)) {
                BlockPos at = BlockPos.of(packed);
                out.add(new Artifact("building", id, plan.name(), at.getX(), at.getY(), at.getZ(),
                        String.valueOf(BuildRegistry.dimensionOf(id))));
            }
        }
        return out;
    }

    private static net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>
            dimensionKeyOf(Artifact a) {
        try {
            return net.minecraft.resources.ResourceKey.create(
                    net.minecraft.core.registries.Registries.DIMENSION,
                    net.minecraft.resources.ResourceLocation.parse(a.dimension()));
        } catch (Exception e) {
            return null;                    // ArtifactLevel.resolve falls back to the overworld
        }
    }

    /**
     * A spot he can stand in, just above the recorded anchor.
     *
     * <p>An artifact's anchor is its own origin — for a building it is a corner of the foundation, so teleporting exactly onto it can drop him inside solid
     * blocks. Climbing to the first free pair of blocks costs nothing and is the difference between
     * arriving and suffocating.
     */
    private static BlockPos safeSpotAbove(ServerLevel level, BlockPos anchor) {
        if (level == null) {
            return anchor.above();
        }
        BlockPos at = anchor;
        for (int i = 0; i < 24; i++) {
            if (level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir()) {
                return at;
            }
            at = at.above();
        }
        return anchor.above();
    }
}
