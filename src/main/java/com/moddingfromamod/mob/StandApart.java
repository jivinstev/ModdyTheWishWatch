package com.moddingfromamod.mob;

import java.util.function.Supplier;

import com.moddingfromamod.ModdingFromAModMod;
import net.minecraft.world.entity.Mob;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

/**
 * Mobs one call summons on one and the same point start a little apart ({@link SameSpot}), so the game pushes them clear
 * of each other. Done as each JOINS the world, before a reveal hides it (with its AI off) and writes down where it
 * stands to put it back there ({@code wish.reveal.SummonWatch}, hence the priority).
 *
 * <p>One that rides or is ridden, or that was summoned with no AI (a statue, a prop), was put where it is on purpose;
 * one with no room to lean stays.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class StandApart {

    /** The call running a summon on this thread (the server's), or null: every other join is none of ours. */
    private static final ThreadLocal<SameSpot> CALL = new ThreadLocal<>();

    private StandApart() {
    }

    /** Run {@code body}, which is {@code command}, as part of the call whose points are {@code call}. */
    public static <T> T during(SameSpot call, String command, Supplier<T> body) {
        if (!SameSpot.isSummon(command)) {
            return body.get();
        }
        CALL.set(call);
        try {
            return body.get();
        } finally {
            CALL.remove();
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onJoin(EntityJoinLevelEvent event) {
        SameSpot call = CALL.get();
        if (call == null || event.loadedFromDisk() || event.getLevel().isClientSide()
                || !(event.getEntity() instanceof Mob m) || m.isNoAi() || m.isPassenger() || m.isVehicle()) {
            return;
        }
        double[] d = call.next(m.getX(), m.getY(), m.getZ());
        if ((d[0] != 0 || d[1] != 0) && event.getLevel().noCollision(m, m.getBoundingBox().move(d[0], 0, d[1]))) {
            m.setPos(m.getX() + d[0], m.getY(), m.getZ() + d[1]);
        }
    }
}
