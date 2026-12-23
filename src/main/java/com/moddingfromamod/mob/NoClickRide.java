package com.moddingfromamod.mob;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.vanilla.DisplayRig;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityMountEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;

/**
 * <b>A right-click never climbs onto a creature that is not for riding</b> (2026-12-20). A creature's
 * carrier may be a horse or a llama ({@link com.moddingfromamod.vanilla.CarrierPool}), whose own
 * {@code mobInteract} seats an empty-handed player on it. A rideable creature is climbed on by
 * {@link PetBehaviours#onInteract}, which cancels the click first; any other click that reaches the
 * carrier (on the carrier, or on one of its hit proxies, which hand the click on) is marked here, LAST,
 * so the mount it starts is refused in {@link #onClimbOn}. Live: a player firing a hotbar wish in the arena
 * with a llama-carried champion under his crosshair sat on it, and every swing after that was at his own
 * mount, which {@code HitProxies} drops, so the wave could not be won. Only a click is refused: a
 * command's {@code /ride} still seats him.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class NoClickRide {

    private NoClickRide() {
    }

    /** A right-click that reached a creature's carrier: which carrier, and in which game tick. */
    private record Clicked(UUID carrier, long tick) {
    }

    /**
     * Each player's last right-click that reached a creature's carrier's own vanilla meaning. Kept by
     * the UUID, not the entity, and only ever one per player; it counts only in the tick it was made, so a click
     * that seated nobody (food, a lead) needs no clearing.
     */
    private static final Map<UUID, Clicked> CLICKED_CARRIER = new ConcurrentHashMap<>();

    /**
     * May a player sit on {@code mount} because he clicked it? Anything that is not a sculpted creature's
     * carrier keeps its vanilla meaning; a creature's carrier only if the creature was made rideable, or
     * the carrier is a tamed, saddled horse he can already ride the vanilla way.
     */
    public static boolean mayClimbOnByClick(Entity mount) {
        return mount == null || !mount.entityTags().contains(DisplayRig.RIG_TAG)
                || Boolean.TRUE.equals(PetBehaviours.of(mount).rideable()) || RideSeat.vanillaMount(mount);
    }

    /** Last, after every other listener: a click nothing else answered, on a creature not for riding. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onClickCarrier(PlayerInteractEvent.EntityInteract event) {
        if (event.getLevel().isClientSide() || mayClimbOnByClick(event.getTarget())) {
            return;
        }
        CLICKED_CARRIER.put(event.getEntity().getUUID(),
                new Clicked(event.getTarget().getUUID(), event.getLevel().getGameTime()));
    }

    @SubscribeEvent
    public static void onClimbOn(EntityMountEvent event) {
        if (!event.isMounting() || event.getLevel().isClientSide()
                || !(event.getEntityMounting() instanceof Player player)) {
            return;
        }
        Clicked clicked = CLICKED_CARRIER.remove(player.getUUID());
        Entity mount = event.getEntityBeingMounted();
        if (clicked != null && mount != null && clicked.carrier().equals(mount.getUUID())
                && clicked.tick() == event.getLevel().getGameTime()) {
            event.setCanceled(true);
        }
    }
}
