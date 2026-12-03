package com.moddingfromamod.mixin;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * <b>Lets {@code compat/CommandStacks} build a source with an entity AND a fixed name</b>. 26.3
 * made the constructor taking a {@code NamesProvider} private: its public constructors name a
 * source with an entity after that entity. A wish runs as the child but speaks as "wish" (a wish's
 * {@code say} line reads {@code [wish] ...}, never as if the child had typed it), so the source
 * keeps a constant name with the child as its entity, as 26.2's public constructor allowed.
 */
@Mixin(CommandSourceStack.class)
public interface CommandSourceStackNamedInvoker {

    @Invoker("<init>")
    static CommandSourceStack moddingfromamod$create(CommandSource source, Vec3 position, Vec2 rotation,
                                                    ServerLevel level, PermissionSet permissions,
                                                    CommandSourceStack.NamesProvider namesProvider,
                                                    MinecraftServer server, Entity entity) {
        throw new AssertionError("mixin invoker not applied");
    }
}
