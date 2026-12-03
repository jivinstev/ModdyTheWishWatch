package com.moddingfromamod.compat;

import com.moddingfromamod.mixin.CommandSourceStackNamedInvoker;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.jspecify.annotations.Nullable;

/**
 * A command source with a fixed name. 26.3 made private the constructor that takes a name AND an
 * entity (its public ones name a source with an entity after that entity), so a source with an
 * entity is built through {@code mixin/CommandSourceStackNamedInvoker}: a wish run as the child
 * still speaks as "wish", as on 26.2. {@code execute as} inside a command renames it, as before.
 */
public final class CommandStacks {
    private CommandStacks() {
    }

    public static CommandSourceStack of(CommandSource source, Vec3 pos, Vec2 rot, @Nullable ServerLevel level,
                                        PermissionSet permissions, Component name, @Nullable MinecraftServer server,
                                        @Nullable Entity entity) {
        return entity == null
                ? new CommandSourceStack(source, pos, rot, level, permissions, name, server)
                : CommandSourceStackNamedInvoker.moddingfromamod$create(source, pos, rot, level, permissions,
                        CommandSourceStack.NamesProvider.constant(name), server, entity);
    }
}
