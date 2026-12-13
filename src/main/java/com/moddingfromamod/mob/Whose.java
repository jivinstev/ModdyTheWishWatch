package com.moddingfromamod.mob;

import java.util.Collection;
import java.util.UUID;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.OwnableEntity;

/**
 * <b>Is this creature another player's?</b> (#452). A child may tell a creature already in the world to guard him,
 * follow him, stay or fight, but never another player's: not his pet, not a creature a wish made for him (a named
 * "Goliath" he made, a sculpted creature from his design), and never set one of those on as a foe. A creature that is
 * nobody's (a wild wolf, a village's golem) is anyone's to ask.
 *
 * <p>{@link #another} is the pure rule (Gate A: {@code WhoseTest}); {@link #of} reads an entity for it.
 */
public final class Whose {

    private Whose() {
    }

    /**
     * True when the creature belongs to a player who is not {@code child}.
     *
     * @param petOwner     who a wish made it a pet of ({@link PetBehaviours#OWNER}), or blank
     * @param tamedOwner   who tamed it in the game, or blank
     * @param designOwner  whose design a sculpted creature wears, or blank (a library creature, or a real mob)
     * @param tags         its tags: a {@code mfamby_} tag names the child a wish spawned it for
     * @param child        the child asking
     */
    public static boolean another(String petOwner, String tamedOwner, String designOwner, Collection<String> tags,
                                  String child) {
        String me = child == null ? "" : child;
        for (String owner : new String[] {petOwner, tamedOwner}) {
            if (owner != null && !owner.isBlank() && !owner.equals(me)) {
                return true;
            }
        }
        if (designOwner != null && !designOwner.isBlank() && !worlds(designOwner)
                && !com.moddingfromamod.marshal.ArtifactOwner.normalise(designOwner)
                        .equals(com.moddingfromamod.marshal.ArtifactOwner.normalise(me))) {
            return true;   // a sculpted creature from another player's design (a world's own champions are nobody's)
        }
        if (tags != null && !CreatureMatch.spawnedBy(tags, me)) {
            for (String t : tags) {
                if (t.startsWith(CreatureMatch.SPAWNER_PREFIX)) {
                    return true;   // a wish spawned it for somebody else
                }
            }
        }
        return false;
    }

    private static boolean worlds(String owner) {
        try {
            return com.moddingfromamod.world.WorldOwners.is(UUID.fromString(owner.strip()));
        } catch (IllegalArgumentException notAUuid) {
            return false;
        }
    }

    /** {@link #another} for a live creature. */
    public static boolean of(Entity e, UUID child) {
        if (e == null) {
            return false;
        }
        UUID tamed = e instanceof OwnableEntity o ? com.moddingfromamod.compat.Owners.uuid(o) : null;
        var species = Creatures.speciesOf(e);
        return another(PetBehaviours.ownerStored(e), tamed == null ? "" : tamed.toString(),
                species == null ? "" : species.ownerId(), e.entityTags(), child == null ? "" : child.toString());
    }

    /** What the child is told when the creature is another player's. */
    public static String said(String name) {
        return "That " + name + " belongs to another player, so Moddy won't change it or set anything on it.";
    }
}
