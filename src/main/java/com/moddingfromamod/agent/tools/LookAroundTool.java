package com.moddingfromamod.agent.tools;

import com.google.gson.JsonObject;
import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.agent.McpTool;
import com.moddingfromamod.agent.Schemas;
import com.moddingfromamod.agent.ToolResult;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

/**
 * Situational awareness. Without this the agent is writing commands blind — it wouldn't know whether
 * the child is underwater, in a cave, or standing on a mountain, and "build me a tower" would land
 * inside a hill.
 */
public final class LookAroundTool implements McpTool {

    @Override
    public String name() {
        return "look_around";
    }

    @Override
    public String description() {
        return "See where the child is, what is around them, and the CURRENT size and health of every nearby mob — read this before changing anything, because modify_mob takes absolute numbers. Also lists saved buildings. Plus position, dimension, biome, "
                + "time of day, weather, what they are standing on, and how much open space is "
                + "above them. Use this before building or spawning anything.";
    }

    @Override
    public JsonObject inputSchema() {
        return Schemas.object();
    }

    @Override
    public ToolResult call(JsonObject args) {
        try {
            return ToolResult.ok(AgentBridge.onServer(() -> {
                var server = AgentBridge.serverOrNull();
                ServerPlayer player = com.moddingfromamod.agent.ActingChild.person(server);
                if (player == null) {
                    return com.moddingfromamod.agent.ActingChild.whyNobody(server, name(), "Nobody is in the world right now.");
                }
                ServerLevel level = player.level();
                BlockPos pos = player.blockPosition();
                BlockPos below = pos.below();
                int headroom = 0;
                for (int i = 1; i <= 24; i++) {
                    if (!level.getBlockState(pos.above(i)).isAir()) {
                        break;
                    }
                    headroom++;
                }
                long dayTime = level.getDayTime() % 24000L;
                String base = "player: " + player.getGameProfile().getName()
                        + "\nposition: " + pos.getX() + " " + pos.getY() + " " + pos.getZ()
                        + "\ndimension: " + level.dimension().location()
                        + "\nbiome: " + level.getBiome(pos).unwrapKey()
                            .map(k -> k.location().toString()).orElse("unknown")
                        + "\nstanding on: " + level.getBlockState(below).getBlock()
                            .getDescriptionId()
                        + "\nopen space above: " + headroom + " blocks"
                        + "\ntime: " + dayTime + (dayTime > 13000 ? " (night)" : " (day)")
                        + "\nweather: " + (level.isThundering() ? "thunder"
                            : level.isRaining() ? "rain" : "clear")
                        + "\ngamemode: " + player.gameMode.getGameModeForPlayer().getName();
                return base + "\n\n"
                        + com.moddingfromamod.agent.Surroundings.describe(
                                player.level(), player.position(), seenWhenWished());
            }));
        } catch (AgentBridge.Unavailable e) {
            return ToolResult.error(e.getMessage());
        }
    }

    /** §3: what the wish this worker grants saw when he wished, or null (no wish, or none read). */
    private static com.moddingfromamod.wishbuilder.BuilderSuggest.Seen seenWhenWished() {
        var run = com.moddingfromamod.agent.AgentContext.currentRun();
        return run == null ? null : run.sawWhenWished();
    }
}
