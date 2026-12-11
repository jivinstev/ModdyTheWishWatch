package com.moddingfromamod.mob;

import com.moddingfromamod.agent.AgentBridge;
import com.moddingfromamod.vanilla.RigInstincts;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.RangedAttackMob;

/**
 * <b>Can this creature fight at all?</b> The "fights" ability's honest limit (#445): a cow has no attack, so told to
 * fight it would stand there while the child was told it fights. Asked of the creature itself, by what the game says,
 * never by a list of names.
 */
public final class Fighters {

    private Fighters() {
    }

    /**
     * Can {@code mob} attack anything? A creature this mod drives answers by its own instinct
     * ({@link RigInstincts#fights}); any other mob by whether the game gave it an attack: an attack damage attribute,
     * or a ranged attack (a snow golem, a llama).
     */
    public static boolean canAttack(Mob mob) {
        Boolean driven = RigInstincts.fights(mob);
        if (driven != null) {
            return driven;
        }
        return mob instanceof RangedAttackMob || mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE);
    }

    /**
     * Why the creature wearing {@code tag} cannot be told to fight, for the agent to tell the child the truth; null
     * when it can, or when nothing wears the tag yet (it is made after the ability) or there is no world to ask.
     */
    public static String cannotFight(String tag) {
        MinecraftServer srv = AgentBridge.serverOrNull();
        if (srv == null || tag == null) {
            return null;
        }
        java.util.function.Supplier<String> look = () -> {
            for (ServerLevel level : srv.getAllLevels()) {
                for (Entity e : level.getEntities().getAll()) {
                    if (e instanceof Mob m && m.getTags().contains(tag) && !CreatureMatch.isRigInternal(m.getTags())) {
                        return canAttack(m) ? null : said(m);
                    }
                }
            }
            return null;
        };
        try {
            return srv.isSameThread() ? look.get() : AgentBridge.onServer(look::get);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * #452: can a KIND of mob attack anything, asked before one exists (the Builder's menus hide Guard and "Fights…" for
     * one that cannot)? The same two answers as {@link #canAttack}: an attack damage attribute (the game's default
     * attributes), or a ranged attack (#457: a snow golem, a llama, which have no attack damage). A ranged attack is a
     * kind of class, not an attribute, and the game's {@code EntityType} does not say its class, so one is made for the
     * question and never added to a world (cached per kind). A kind the game knows no attributes for, or an id it does
     * not know, is given the benefit of the doubt; {@link #cannotFight(Mob)} on the creature itself is the tool's answer.
     */
    public static boolean canKind(String id) {
        try {
            var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(
                    net.minecraft.resources.ResourceLocation.parse(id)).orElse(null);
            if (type == null) {
                return true;
            }
            @SuppressWarnings("unchecked")
            var living = (net.minecraft.world.entity.EntityType<? extends net.minecraft.world.entity.LivingEntity>) type;
            if (!net.minecraft.world.entity.ai.attributes.DefaultAttributes.hasSupplier(living)) {
                return true;
            }
            return net.minecraft.world.entity.ai.attributes.DefaultAttributes.getSupplier(living)
                    .hasAttribute(Attributes.ATTACK_DAMAGE) || ranged(type);
        } catch (RuntimeException e) {
            return true;
        }
    }

    private static final java.util.Map<net.minecraft.world.entity.EntityType<?>, Boolean> RANGED =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** #457: is a mob of this kind a ranged attacker? Asked of one made for the question, never added to a world. */
    static boolean ranged(net.minecraft.world.entity.EntityType<?> type) {
        Boolean known = RANGED.get(type);
        if (known != null) {
            return known;
        }
        MinecraftServer srv = AgentBridge.serverOrNull();
        if (srv == null) {
            return false;   // no world to make one in: the attribute's answer stands, and the tool asks the creature
        }
        java.util.function.Supplier<Boolean> look = () -> type.create(srv.overworld(),
                net.minecraft.world.entity.EntitySpawnReason.LOAD) instanceof RangedAttackMob;
        boolean answer = srv.isSameThread() ? look.get() : AgentBridge.onServer(look);
        RANGED.put(type, answer);
        return answer;
    }

    /** Why {@code mob} cannot be told to fight, for the agent to tell the child the truth; null when it can. */
    public static String cannotFight(Mob mob) {
        return mob == null || canAttack(mob) ? null : said(mob);
    }

    private static String said(Mob m) {
        String name = m.getDisplayName().getString();
        return "'" + name + "' has no way to attack (it is a gentle creature), so it cannot fight anything and "
                + "nothing would happen. Tell him so honestly: a " + name + " cannot fight. If he wants a fight, give "
                + "the order to a creature that can (a wolf, an iron golem, a monster), or make one.";
    }
}
