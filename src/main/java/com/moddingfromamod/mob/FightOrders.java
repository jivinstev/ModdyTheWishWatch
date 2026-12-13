package com.moddingfromamod.mob;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.vanilla.RigInstincts;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.NeutralMob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.ai.memory.MemoryModuleType;
import net.minecraft.world.entity.ai.memory.MemoryStatus;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;

/**
 * <b>The "fights" ability's general hook</b> (#445): the {@code fights} template's zero-damage order, caught before it
 * lands, turned into a real target. {@link FightOrder} decides; this carries it out, the same way for every mob.
 *
 * <p>Aiming tries every general way a mob chooses whom to attack, because mods and vanilla use different ones: the
 * mob's target ({@code setTarget}, goal-based mobs), its {@code lastHurtByMob} ({@code HurtByTargetGoal} and the many
 * mods that answer "who hurt me"), its brain's {@code ATTACK_TARGET} and {@code ANGRY_AT} memories (brain-based mobs:
 * piglins, hoglins, wardens), and a neutral mob's anger (wolves, golems, bees). A mob that ignores all of them does not
 * fight, and the matrix reports it; nothing here is written for one mob.
 *
 * <p>The hit is dropped, so the fighter is not flashed red, knocked back or made to cry out every two seconds. A mob
 * that answers a hit in its own {@code hurtServer} after vanilla's (the warden's anger) still hears it: dropping the
 * hit only ends vanilla's part.
 *
 * <p><b>The only cue</b> (no overlay, no target box) is the creature really going for the foe, plus,
 * when a new order lands, one angry-villager puff over its head and its own ambient sound.
 */
@EventBusSubscriber(modid = ModdingFromAModMod.MODID)
public final class FightOrders {

    /** Each fighter's last cue tick. Bounded: cleared past {@link #MAX_REMEMBERED}. */
    private static final Map<UUID, Long> LAST_CUE = new ConcurrentHashMap<>();
    private static final int MAX_REMEMBERED = 1024;

    /** How long a brain-based mob stays angry at the foe after one order (ticks); the next order renews it. */
    static final long ANGER_TICKS = 600L;

    private FightOrders() {
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onIncomingDamage(LivingIncomingDamageEvent event) {
        if (!(event.getEntity() instanceof Mob fighter) || !(fighter.level() instanceof ServerLevel level)) {
            return;
        }
        DamageSource source = event.getSource();
        LivingEntity foe = source.getEntity() instanceof LivingEntity l ? l : null;
        String type = source.typeHolder().unwrapKey().map(k -> k.identifier().toString()).orElse("");
        FightOrder.Answer answer = FightOrder.decide(event.getAmount(), type, foe != null, foe instanceof Player,
                fighter.entityTags(), fighter.isNoAi());
        if (answer == FightOrder.Answer.NOT_AN_ORDER) {
            return;
        }
        event.setCanceled(true);
        if (answer != FightOrder.Answer.AIM || foe == fighter || !foe.isAlive()) {
            return;
        }
        if (othersCreature(fighter, foe)) {
            return;   // #452: never set on another player's pet or creature; the order is dropped, nothing is aimed
        }
        if (com.moddingfromamod.wish.reveal.ArrivalCues.busy(fighter)) {
            // made in this wish: its arrival (and its own arrival cue, the hearts) plays first; the charge is queued
            // after it, once, and starts the moment it is over
            if (QUEUED.add(fighter.getUUID())) {
                com.moddingfromamod.wish.reveal.ArrivalCues.after(fighter, c -> charge(level, c, foe));
            }
            return;
        }
        aim(level, fighter, foe);
    }

    /**
     * #452: is {@code foe} a creature that belongs to a player other than the one {@code fighter} belongs to (his pet, a
     * creature a wish made for him)? A fighter that is nobody's is never set on anybody's creature.
     */
    public static boolean othersCreature(Mob fighter, LivingEntity foe) {
        if (!Whose.of(foe, null)) {
            return false;   // nobody's: a wild zombie, a village's golem
        }
        // the players the fighter is for: whoever ordered it (modify_mob's fights), its pet owner, who tamed it, whose
        // design it wears; the foe may be one of THEIR creatures ("make my golem fight my Spikor")
        List<String> mine = new ArrayList<>();
        mine.add(fighter.getPersistentData().getStringOr(ORDERED_BY, ""));
        mine.add(PetBehaviours.ownerStored(fighter));
        if (fighter instanceof net.minecraft.world.entity.OwnableEntity o && com.moddingfromamod.compat.Owners.uuid(o) != null) {
            mine.add(com.moddingfromamod.compat.Owners.uuid(o).toString());
        }
        var species = Creatures.speciesOf(fighter);
        if (species != null) {
            mine.add(species.ownerId());
        }
        for (String t : fighter.entityTags()) {
            if (t.startsWith(CreatureMatch.SPAWNER_PREFIX) && foe.entityTags().contains(t)) {
                return false;   // a wish spawned both for the same child
            }
        }
        for (String who : mine) {
            if (who != null && !who.isBlank()) {
                try {
                    if (!Whose.of(foe, UUID.fromString(who.strip()))) {
                        return false;
                    }
                } catch (IllegalArgumentException notAUuid) {
                    // nobody's
                }
            }
        }
        return true;
    }

    /** Who told this creature to fight ({@code modify_mob}'s {@code fights}): saved with it, a player's uuid. */
    public static final String ORDERED_BY = "mfam_fights_for";

    /** Fighters with a charge queued after their arrival. */
    private static final java.util.Set<UUID> QUEUED = ConcurrentHashMap.newKeySet();

    /**
     * The charge queued after an arrival. Played a tick later, so a cue the arrival itself starts (the hearts of one
     * that comes to him) has begun and holds it first; then it waits for that cue too.
     */
    private static void charge(ServerLevel level, net.minecraft.world.entity.Entity creature, LivingEntity foe) {
        level.getServer().execute(() -> {
            if (!(creature instanceof Mob fighter) || !fighter.isAlive()) {
                QUEUED.remove(creature.getUUID());
                return;
            }
            if (com.moddingfromamod.wish.reveal.ArrivalCues.busy(fighter)) {
                com.moddingfromamod.wish.reveal.ArrivalCues.after(fighter, c -> charge(level, c, foe));
                return;
            }
            QUEUED.remove(fighter.getUUID());
            if (foe.isAlive() && foe.level() == fighter.level() && !fighter.isNoAi()) {
                aim(level, fighter, foe);
            }
        });
    }

    /** Aim {@code fighter} at {@code foe} every general way there is; the cue when it is a new order. */
    static void aim(ServerLevel level, Mob fighter, LivingEntity foe) {
        if (ORDERED.size() > MAX_REMEMBERED) {
            ORDERED.clear();
        }
        ORDERED.add(fighter.getUUID());
        // A creature this mod drives (a wished creature on its rig, a real mob with a behaviour profile) is aimed through
        // its instincts. A rig's carrier never gets the target itself: an iron golem carrier's own punch would land on
        // top of the creature's (RigInstincts says why).
        boolean was = fighter.getTarget() == foe || foe.getUUID().equals(RigInstincts.targetOf(fighter));
        boolean driven = RigInstincts.order(fighter, foe);
        if (driven && fighter.entityTags().contains(CreatureMatch.CARRIER_TAG)) {
            cue(level, fighter, was);
            return;
        }
        fighter.setLastHurtByMob(foe);
        fighter.setTarget(foe);
        Brain<?> brain = fighter.getBrain();
        if (brain.checkMemory(MemoryModuleType.ATTACK_TARGET, MemoryStatus.REGISTERED)) {
            brain.setMemory(MemoryModuleType.ATTACK_TARGET, foe);
        }
        if (brain.checkMemory(MemoryModuleType.ANGRY_AT, MemoryStatus.REGISTERED)) {
            brain.setMemoryWithExpiry(MemoryModuleType.ANGRY_AT, foe.getUUID(), ANGER_TICKS);
        }
        if (fighter instanceof NeutralMob angry) {
            angry.setPersistentAngerTarget(net.minecraft.world.entity.EntityReference.<net.minecraft.world.entity.LivingEntity>of(foe.getUUID()));
            angry.startPersistentAngerTimer();
        }
        cue(level, fighter, was);
    }

    /** One angry puff and its own sound, when a new order lands ({@link FightOrder#cue}). */
    private static void cue(ServerLevel level, Mob fighter, boolean was) {
        long now = level.getGameTime();
        Long last = LAST_CUE.get(fighter.getUUID());
        if (FightOrder.cue(was, last == null ? -1 : last, now)) {
            if (LAST_CUE.size() > MAX_REMEMBERED) {
                LAST_CUE.clear();
            }
            LAST_CUE.put(fighter.getUUID(), now);
            level.sendParticles(ParticleTypes.ANGRY_VILLAGER, fighter.getX(), fighter.getY() + fighter.getBbHeight() + 0.4,
                    fighter.getZ(), 1, 0.0, 0.0, 0.0, 0.0);
            fighter.playAmbientSound();
        }
    }

    /** Fighters an order was aimed for (bounded like {@link #LAST_CUE}). */
    private static final java.util.Set<UUID> ORDERED = ConcurrentHashMap.newKeySet();

    /**
     * Was an order aimed for this fighter, new or renewed (Gate B)? {@link #cued} is only a NEW one: a golem already
     * going for the zombie by its own nature is ordered, but not cued again.
     */
    public static boolean ordered(UUID fighter) {
        return fighter != null && ORDERED.contains(fighter);
    }

    /** Is the order on this fighter's cue clock (Gate B)? */
    public static boolean cued(UUID fighter) {
        return fighter != null && LAST_CUE.containsKey(fighter);
    }
}
