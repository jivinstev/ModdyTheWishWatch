package com.moddingfromamod.mob;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.neoforged.neoforge.common.Tags;

/**
 * <b>Is this entity type a boss, by what the game says</b> (#379): what {@link SpawnBudget#useGameBoss} is handed at
 * mod construction, so a mod's boss counts as one (one a wish, three a world) wherever a creature is counted. Two
 * signals, both the registry's own, never a list of names: the {@code c:bosses} entity tag a mod puts its bosses in,
 * and, for a mod that does not, a default max health of at least {@link SpawnBudget#BOSS_HEALTH}.
 */
public final class GameBosses {

    private GameBosses() {
    }

    @SuppressWarnings("unchecked")
    public static boolean isBoss(String id) {
        Identifier rl = id == null ? null : Identifier.tryParse(id);
        EntityType<?> type = rl == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(rl).orElse(null);
        if (type == null) {
            return false;
        }
        if (type.builtInRegistryHolder().is(Tags.EntityTypes.BOSSES)) {
            return true;
        }
        if (!DefaultAttributes.hasSupplier(type)) {
            return false;
        }
        AttributeSupplier a = DefaultAttributes.getSupplier((EntityType<? extends LivingEntity>) type);
        return a.hasAttribute(Attributes.MAX_HEALTH) && a.getBaseValue(Attributes.MAX_HEALTH) >= SpawnBudget.BOSS_HEALTH;
    }
}
