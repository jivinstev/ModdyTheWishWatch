package com.moddingfromamod.mob;

import java.util.Collection;

/**
 * <b>What the "fights" ability's order does to one creature</b> ({@code effects/fights.cbs}, issue #445). Pure, so
 * every rule is a Gate A test ({@code FightOrderTest}); {@link FightOrders} reads the facts off the game and carries
 * the answer out.
 *
 * <p><b>The order is a zero-damage hit.</b> A datapack cannot set a creature's target. What it can do is
 * {@code damage <fighter> 0 minecraft:generic_kill by <foe>}, the call the {@code fights} template makes every two seconds.
 * Left to vanilla, that hit would set the fighter's {@code lastHurtByMob}, which {@code HurtByTargetGoal} turns into a
 * real hunt (the {@code aggro} item's trick). It would also flash the fighter red and play its hurt cry every two
 * seconds, which reads as "the foe is hurting it". So the hit is caught before it lands ({@link Answer#AIM}): the
 * fighter is aimed at the foe the general ways a mob can be (its target, its {@code lastHurtByMob}, its brain's attack
 * and anger memories, a neutral mob's anger) and the hit itself is dropped. Nothing here names a mob.
 *
 * <p>A real hit is never caught: only a zero-damage {@code generic_kill} hit, from a creature, on a creature that wears
 * {@link #FIGHTER_TAG} (the template puts it on).
 */
public final class FightOrder {

    private FightOrder() {
    }

    /** On every creature the {@code fights} ability gives orders to (the template adds it). */
    public static final String FIGHTER_TAG = "mfam_fighter";

    /** The damage type the template's order is spelled with. */
    public static final String ORDER_DAMAGE = "minecraft:generic_kill";

    /**
     * On a mob hidden for its arrival ({@code SummonWatch.HIDDEN_TAG}), mirrored here so this class stays pure.
     * {@code FightOrderTest} holds the two equal.
     */
    public static final String ARRIVING_TAG = "moddy_wish_assembling";

    /** The fewest ticks between two angry cues on one fighter (30 s): a cue is for an order landing, not a re-aim. */
    public static final int CUE_GAP_TICKS = 600;

    /** What to do with one hit. */
    public enum Answer {
        /** Not an order: let it be. */
        NOT_AN_ORDER,
        /** An order on a creature still arriving (hidden, no AI): drop it; the next one, after the arrival, lands. */
        WAIT,
        /** An order that names a player: drop it. A fighter is never set on a player. */
        NEVER_A_PLAYER,
        /** Aim the fighter at the foe and drop the hit. */
        AIM
    }

    /**
     * @param amount       the hit's damage
     * @param damageType   its type id
     * @param fromLiving   is whoever it is "by" a living thing
     * @param fromPlayer   is that a player
     * @param fighterTags  the hit creature's tags
     * @param fighterNoAi  is the hit creature without AI now (an arriving rig creature is held this way)
     */
    public static Answer decide(float amount, String damageType, boolean fromLiving, boolean fromPlayer,
                                Collection<String> fighterTags, boolean fighterNoAi) {
        if (amount != 0f || !ORDER_DAMAGE.equals(damageType) || !fromLiving || fighterTags == null
                || !fighterTags.contains(FIGHTER_TAG)) {
            return Answer.NOT_AN_ORDER;
        }
        if (fromPlayer) {
            return Answer.NEVER_A_PLAYER;
        }
        if (arriving(fighterTags, fighterNoAi)) {
            return Answer.WAIT;
        }
        return Answer.AIM;
    }

    /**
     * <b>Is this creature still arriving?</b> A wished creature is hidden and inert while its arrival plays (a real mob
     * hidden by {@code SummonWatch}, a rig creature held by {@code RigAssembly}, both with no AI); an attack starts
     * only after the arrival ends. The one place that asks, so it can move onto a shared "after the arrival" queue.
     * A creature with no AI at all cannot fight either, so it waits too.
     */
    public static boolean arriving(Collection<String> tags, boolean noAi) {
        return noAi || tags != null && tags.contains(ARRIVING_TAG);
    }

    /**
     * Does this order get the angry cue (one angry puff and the creature's own sound)? When it is a new foe, and not
     * within {@link #CUE_GAP_TICKS} of the last cue on this fighter.
     *
     * @param wasAimedAtFoe was the fighter already going for this foe
     * @param lastCueTick   the tick of its last cue, or a negative number for none
     */
    public static boolean cue(boolean wasAimedAtFoe, long lastCueTick, long now) {
        return !wasAimedAtFoe && (lastCueTick < 0 || now - lastCueTick >= CUE_GAP_TICKS);
    }
}
