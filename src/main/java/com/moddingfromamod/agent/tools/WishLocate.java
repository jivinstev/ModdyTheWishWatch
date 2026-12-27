package com.moddingfromamod.agent.tools;

import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.ToolResult;
import com.moddingfromamod.item.Locate;
import com.moddingfromamod.item.LocateTargets;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.level.levelgen.Heightmap;

/**
 * <b>{@code locate structure|biome <id>} in {@code run_command}, answered rather than run</b>.
 *
 * <p>A child wished "teleport me to a far away plains"; the agent's first move was
 * {@code locate biome minecraft:plains}, refused, and it then threw him across the map four times
 * guessing (live, 2026-10-16). Three wishes in three weeks went the same way. So {@code locate} is
 * allowed — but never DISPATCHED: vanilla's search runs on the server thread, and a structure search
 * once froze it for 59 s. The finding compass already searches safely ({@link Locate#find}:
 * structures {@code STRUCTURE_CHUNKS} placement cells out, biomes {@code BIOME_BLOCKS} blocks and
 * off the server thread), so this asks it, and answers with what the next call needs — where it is,
 * how far, and the ground there, so a single {@code tp} lands him on it.
 *
 * <p>Nothing about plains or teleports is special here: any structure or biome id or tag, and the
 * answer is coordinates the agent uses however the wish wants.
 */
final class WishLocate {

    private WishLocate() {
    }

    /** Answer one {@code locate structure|biome <id>} command (already passed by {@code CommandGuard}). */
    static ToolResult answer(String command) {
        String[] p = command.trim().split("\\s+");
        boolean structure = p[1].equalsIgnoreCase("structure");
        LocateTargets.Kind kind = structure ? LocateTargets.Kind.STRUCTURE : LocateTargets.Kind.BIOME;
        String id = p[2].toLowerCase(Locale.ROOT);
        String bare = id.startsWith("#") ? id.substring(1) : id;
        if (ResourceLocation.tryParse(bare) == null) {
            return ToolResult.error("'" + p[2] + "' is not a " + p[1] + " id — write it like minecraft:plains, "
                    + "or a tag like #minecraft:is_forest.");
        }
        // A WORLD WHERE A WISH STAYS ON HIS OWN BASE: every place a search finds is off it,
        // and the tp that would follow is refused by BaseReach — so say that now, not after a search.
        var rules = com.moddingfromamod.world.WorldRulesService.current();
        if (rules.baseReach()) {
            var rule = rules.ruleFor(com.moddingfromamod.world.WorldEffect.OUTSIDE_OWN_BASE);
            return ToolResult.ok("Not searched: on this world " + (rule == null ? "a wish stays on his own base"
                    : rule.rule()) + ", so there is nowhere a " + p[1] + " search could take him. "
                    + "Make what he asked for on his own base instead (a little plains, a village of his own), "
                    + "or tell him it works in " + rules.workshop() + ".");
        }
        LocateTargets.Target t = new LocateTargets.Target(id, kind, List.of(id), id);
        try {
            // Who it is measured from, and the id checked against this world's registries — one hop.
            Where w = AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                ServerPlayer him = com.moddingfromamod.agent.ActingChild.of(server);
                ServerLevel level = him != null ? him.level() : server.overworld();
                BlockPos from = him != null ? him.blockPosition() : level.getSharedSpawnPos();
                // a structure his dimension cannot generate (an End city from the Overworld): search the one that
                // can, from his place scaled as a portal scales it (#3044)
                String dim = structure ? searchDimension(level.dimension().location().toString(),
                        com.moddingfromamod.modfacts.ModFactsStore.whereOf(id)) : null;
                if (dim != null && !dim.equals(level.dimension().location().toString())) {
                    for (ServerLevel other : server.getAllLevels()) {
                        if (other.dimension().location().toString().equals(dim)) {
                            double k = level.dimensionType().coordinateScale() / other.dimensionType().coordinateScale();
                            from = BlockPos.containing(from.getX() * k, from.getY(), from.getZ() * k);
                            level = other;
                            break;
                        }
                    }
                }
                return new Where(level, from, exists(level, structure, id), him != null && level != him.level());
            });
            if (!w.known()) {
                return ToolResult.error("There is no " + p[1] + " called '" + p[2] + "' in this world. Use its "
                        + "full id, like minecraft:" + (structure ? "village_plains" : "plains")
                        + ", or a tag, like #minecraft:" + (structure ? "village" : "is_forest") + ".");
            }
            long t0 = System.nanoTime();
            // A structure search generates structure starts, which is only safe on the server thread
            // (and is bounded); a biome search only samples climate noise, so it runs right here.
            Optional<BlockPos> found = structure
                    ? AgentBridge.onServer(() -> Locate.find(w.level(), w.from(), t), 120_000)
                    : Locate.find(w.level(), w.from(), t);
            long ms = (System.nanoTime() - t0) / 1_000_000;
            if (found.isEmpty()) {
                return ToolResult.ok("No " + id + " within reach of him (searched "
                        + (w.elsewhere() ? w.level().dimension().location() + ", " : "")
                        + (structure ? Locate.STRUCTURE_CHUNKS + " structure cells out" : Locate.BIOME_BLOCKS + " blocks out") + ", " + ms + " ms). "
                        + "Tell him so plainly, or pick a different place — do not guess coordinates.");
            }
            BlockPos at = found.get();
            // The ground there: the one chunk is generated if it has to be, on the server thread.
            BlockPos stand = AgentBridge.onServer(() -> groundAt(w.level(), at.getX(), at.getZ()), 120_000);
            if (stand == null) {
                return ToolResult.ok("The nearest " + id + " is at x=" + at.getX() + " z=" + at.getZ() + " ("
                        + w.level().dimension().location() + "), but there is no open ground to stand on there (solid "
                        + "rock or lava all the way down). Do not guess a height: put him nearby with "
                        + "`spreadplayers`, or tell him where it is.");
            }
            int ground = stand.getY();
            int blocks = (int) Math.round(Math.sqrt(w.from().distSqr(new BlockPos(at.getX(), w.from().getY(), at.getZ()))));
            String dim = w.level().dimension().location().toString();
            String tp = "tp @s " + stand.getX() + " " + (ground + 1) + " " + stand.getZ();
            return ToolResult.ok((w.elsewhere()
                    ? "It does not generate in his dimension, so this searched " + com.moddingfromamod.modfacts.ModFacts
                            .dimensionName(dim) + " from where he would arrive. The nearest " + id + " there is"
                    : "The nearest " + id + " is about " + blocks + " blocks away,")
                    + " at x=" + at.getX() + " z=" + at.getZ() + " (" + dim + "). The ground there is at y="
                    + ground + ", so `" + (w.elsewhere() ? "execute in " + dim + " run " + tp : tp)
                    + "` stands him on it." + (structure && at.getY() != 0 && at.getY() < ground - 4
                    ? " The structure itself starts lower, at y=" + at.getY() + "." : ""));
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /**
     * Where he can stand at this column or, under a roof, at the nearest of a few columns within 8 blocks: the first
     * free block above solid ground, <b>with the column it is in</b>, or {@code null} when there is none. (It once gave
     * the height alone, and a neighbour's height used at this column put him in mid-air over a lava sea.) The chunk is generated first: an unloaded column reads as the floor of the world (a far structure
     * said "the ground is at y=-64", and in the Nether "y=0", which a {@code tp} turns into bedrock). A world with a
     * roof (the Nether) is scanned down from under the roof, since its heightmap is the roof; one without takes the
     * heightmap. Server thread only.
     */
    static BlockPos groundAt(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        if (!level.dimensionType().hasCeiling()) {
            return new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        }
        int bottom = level.getMinY();
        int top = bottom + level.dimensionType().logicalHeight() - 2;
        for (int[] d : new int[][] {{0, 0}, {4, 0}, {-4, 0}, {0, 4}, {0, -4}, {8, 8}, {-8, 8}, {8, -8}, {-8, -8}}) {
            int cx = x + d[0];
            int cz = z + d[1];
            if (d[0] != 0 || d[1] != 0) {
                level.getChunk(cx >> 4, cz >> 4);
            }
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            int y = standY(top, bottom, yy -> {
                p.set(cx, yy, cz);
                var state = level.getBlockState(p);
                return state.isFaceSturdy(level, p, net.minecraft.core.Direction.UP)
                        && !state.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK);
            }, yy -> {
                p.set(cx, yy, cz);
                var state = level.getBlockState(p);
                return state.getCollisionShape(level, p).isEmpty() && state.getFluidState().isEmpty()
                        && !state.is(net.minecraft.tags.BlockTags.FIRE);
            });
            if (y != Integer.MIN_VALUE) {
                return new BlockPos(cx, y, cz);
            }
        }
        return null;
    }

    /**
     * The highest y in {@code (bottom, top]} where the block below is solid and the block and the one above it are
     * free, or {@link Integer#MIN_VALUE} when no y is. Pure.
     */
    static int standY(int top, int bottom, java.util.function.IntPredicate solid, java.util.function.IntPredicate free) {
        for (int y = top; y > bottom; y--) {
            if (free.test(y + 1) && free.test(y) && solid.test(y - 1)) {
                return y;
            }
        }
        return Integer.MIN_VALUE;
    }

    /**
     * The dimension to search for a structure: his own when it can generate there, when nothing is known, or when no
     * dimension can; otherwise the first that can (the Overworld, the Nether and the End first). Pure.
     */
    static String searchDimension(String current, java.util.List<String> where) {
        if (where == null || where.isEmpty() || where.contains(current)) {
            return current;
        }
        return where.get(0);
    }

    private record Where(ServerLevel level, BlockPos from, boolean known, boolean elsewhere) {
    }

    /** Is this id (or tag) a structure / biome this world knows? */
    private static boolean exists(ServerLevel level, boolean structure, String id) {
        boolean tag = id.startsWith("#");
        ResourceLocation rl = ResourceLocation.tryParse(tag ? id.substring(1) : id);
        if (rl == null) {
            return false;
        }
        if (structure) {
            var reg = level.holderLookup(Registries.STRUCTURE);
            return tag ? reg.get(TagKey.create(Registries.STRUCTURE, rl)).isPresent()
                    : reg.get(ResourceKey.create(Registries.STRUCTURE, rl)).isPresent();
        }
        var reg = level.holderLookup(Registries.BIOME);
        return tag ? reg.get(TagKey.create(Registries.BIOME, rl)).isPresent()
                : reg.get(ResourceKey.create(Registries.BIOME, rl)).isPresent();
    }
}
