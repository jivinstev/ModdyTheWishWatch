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
                + "the Nether\"), pass `dimension`.";
    }

    @Override
    public JsonObject inputSchema() {
        JsonObject s = Schemas.object();
        Schemas.prop(s, "what", "string", "What he called it — a name or an id, in his own words "
                + "(\"my castle\", \"the big tower\"). Leave it out only if he has made just one thing.");
        Schemas.prop(s, "place", "string", "Instead of `what`: a kind of place the finding compass knows, one of "
                + String.join(", ", placeWords()) + ". The nearest one is found and he is taken there.");
        Schemas.prop(s, "dimension", "string", "Instead of `what`: a dimension, one of " + String.join(", ", dimensions())
                + ". He lands on safe ground there.");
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
        return out;
    }

    @Override
    public ToolResult call(JsonObject args) {
        if (args.has("dimension") && !args.get("dimension").isJsonNull() && !args.get("dimension").getAsString().isBlank()) {
            return toDimension(args.get("dimension").getAsString().strip());   // A7: another dimension
        }
        if (args.has("place") && !args.get("place").isJsonNull() && !args.get("place").getAsString().isBlank()) {
            return toPlace(args.get("place").getAsString().strip());   // A7: a kind of place, not a thing he made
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
                Went went = take(server, p, a);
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
    private ToolResult toPlace(String place) {
        String word = com.moddingfromamod.wishbuilder.BuilderGoTo.word(
                com.moddingfromamod.wishbuilder.BuilderGoTo.PREFIX + place.toLowerCase(java.util.Locale.ROOT)
                        .replace(' ', '_').replace("minecraft:", ""));
        com.moddingfromamod.item.LocateTargets.Target t = word == null ? null : com.moddingfromamod.item.LocateTargets.of(word);
        if (t == null) {
            return ToolResult.error("'" + place + "' is not a place I can take him: one of "
                    + String.join(", ", placeWords()) + ".");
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
                com.moddingfromamod.compat.Teleports.player(p, level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                        p.getYRot(), p.getXRot());
                LOGGER.info("took {} to {} at {} (from {})", p.getScoreboardName(), t.word(), at.toShortString(),
                        from.toShortString());
                return ToolResult.ok("Took him to " + t.said() + ". He is standing at " + at.toShortString()
                        + ". He came from " + from.toShortString() + "; if he asks to go back, that is the spot.");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * A7: take him to another dimension. The End: its obsidian platform, made as the game makes it for anyone arriving.
     * The Nether: his own spot scaled down (as a portal would), on the nearest safe ground, or a small obsidian ledge in
     * the air where none is near. The Overworld: the world's spawn, on the ground. The world's base reach refuses it.
     */
    private ToolResult toDimension(String dimension) {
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
                com.moddingfromamod.compat.Teleports.player(p, level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                        p.getYRot(), p.getXRot());
                LOGGER.info("took {} to {} at {} (from {} in {})", p.getScoreboardName(), level.dimension().location(),
                        at.toShortString(), from.toShortString(), fromWorld);
                return ToolResult.ok("Took him to " + said + ". He is standing at " + at.toShortString() + ". He came from "
                        + from.toShortString() + " in " + fromWorld + "; to go back, take him to that dimension.");
            }, 15_000L);
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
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
            BlockPos ledge = new BlockPos(centre.getX(), 70, centre.getZ());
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
        BlockPos spawn = level.getSharedSpawnPos();
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                spawn.getX(), spawn.getZ());
        return safeSpotAbove(level, new BlockPos(spawn.getX(), y, spawn.getZ()));
    }

    /** The nearest Nether spot within 16 blocks with solid, not burning ground and two blocks of air, or null. */
    static BlockPos netherGround(ServerLevel level, BlockPos centre) {
        for (int r = 0; r <= 16; r += 2) {
            for (int dx = -r; dx <= r; dx += 2) {
                for (int dz = -r; dz <= r; dz += 2) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    for (int y = 32; y <= 110; y++) {
                        BlockPos at = new BlockPos(centre.getX() + dx, y, centre.getZ() + dz);
                        var below = level.getBlockState(at.below());
                        if (below.isFaceSturdy(level, at.below(), net.minecraft.core.Direction.UP)
                                && !below.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK)
                                && level.getBlockState(at).isAir() && level.getBlockState(at.above()).isAir()
                                && level.getFluidState(at.below()).isEmpty()) {
                            return at;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Where he lands at a found place: on the ground above it. A cave is found in three dimensions and he lands in its
     * air; anywhere else he lands on the surface, never underground where a 3D search or a structure's corner was.
     */
    static BlockPos landing(ServerLevel level, BlockPos found, com.moddingfromamod.item.LocateTargets.Target t) {
        if (t.word().contains("cave")) {
            return safeSpotAbove(level, found);
        }
        int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                found.getX(), found.getZ());
        return safeSpotAbove(level, new BlockPos(found.getX(), y, found.getZ()));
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
     * Take {@code p} to {@code a}: the reach rule, a safe spot above its anchor, the teleport.
     * Shared by the tool and {@code wishvisit}, so a taught button obeys exactly what the agent did.
     *
     * @return where he went, or why not (he was not moved)
     */
    static Went take(net.minecraft.server.MinecraftServer server, ServerPlayer p, Artifact a) {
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
        BlockPos at = safeSpotAbove(level, new BlockPos(a.x(), a.y(), a.z()));
        // WHERE HE WAS, read before he is moved. This is what makes "take me back" a real
        // answer rather than a second guess, and it is why this tool is REVERSIBLE in
        // UndoContract: the inverse exists and is in the agent's hands.
        BlockPos from = p.blockPosition();
        com.moddingfromamod.compat.Teleports.player(p, level, at.getX() + 0.5, at.getY(), at.getZ() + 0.5,
                p.getYRot(), p.getXRot());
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
                            if (a == null) {
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal(
                                        "I can't find '" + id + "' any more."));
                                return 0;
                            }
                            if (take(ctx.getSource().getServer(), p, a).refused() != null) {
                                ctx.getSource().sendFailure(net.minecraft.network.chat.Component.literal(
                                        "That one isn't somewhere I can take you."));
                                return 0;
                            }
                            ctx.getSource().sendSuccess(() -> net.minecraft.network.chat.Component.literal(
                                    "✨ Here's your " + a.name() + "!"), false);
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
