package com.moddingfromamod.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * <b>Detailed creatures: a display a mesh creature has hidden is never sent to any player.</b> (docs/MESH_CREATURES.md)
 *
 * <p>A mesh creature still rides its full box rig: the server poses every box, and the mesh reads its pose off them.
 * The boxes are emptied so they draw nothing, but every client was still sent each one, its spawn and a pose update
 * every few ticks (462 of them under the tortoise mesh). A display tagged {@code j3unsent} is now not broadcast to
 * anyone: the server keeps posing it, no client hears of it. {@code -Dmoddingfromamod.j3unsent=off} sends it again, for
 * the A/B.
 */
@Mixin(Entity.class)
public abstract class UnsentDisplayMixin {

    private static final boolean ON = !"off".equals(System.getProperty("moddingfromamod.j3unsent", "on"));

    @Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
    private void moddingfromamod$unsent(ServerPlayer player, CallbackInfoReturnable<Boolean> cir) {
        Entity self = (Entity) (Object) this;
        if (ON && self instanceof Display && self.getTags().contains("j3unsent")) {
            cir.setReturnValue(false);
            return;
        }
        // a mesh creature's two forms, each sent only to its audience (species/mesh/draw/MeshAudience): J3's part displays to the
        // players whose join pack holds the mesh, J4's item frames to everyone else
        if (!self.getTags().isEmpty() && !com.moddingfromamod.species.mesh.draw.MeshAudience.allowed(player, self.getTags())) {
            cir.setReturnValue(false);
        }
    }
}
