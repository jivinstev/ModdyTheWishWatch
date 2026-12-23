package com.moddingfromamod.mixin;

import com.moddingfromamod.world.WorldModuleHost;

import net.minecraft.network.Connection;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>A world module places a joining player before his client is told where he is</b>
 * ({@link com.moddingfromamod.world.WorldModule#beforeFirstPosition}). {@code placeNewPlayer} reads his saved data
 * (or puts a new player at the spawn), then waits for the chunk he stands in and sends the login packet with that
 * position. Moved later (in {@code PlayerLoggedInEvent}) his client loads the spawn, then the new place: two
 * "Loading terrain" waits. On 1.21.10 the configuration phase's {@code PrepareSpawnTask} reads his saved data, loads
 * the chunks and puts him there, then calls {@code placeNewPlayer}, which sends the login packet; so this runs at its
 * HEAD, after his data is read and before his connection exists or anything is sent.
 */
@Mixin(PlayerList.class)
public abstract class PlayerFirstPositionMixin {

    @Inject(method = "placeNewPlayer",
            at = @At("HEAD"))
    private void moddingfromamod$beforeFirstPosition(Connection connection, ServerPlayer player,
                                                     CommonListenerCookie cookie, CallbackInfo ci) {
        WorldModuleHost.beforeFirstPosition(player);
    }
}
