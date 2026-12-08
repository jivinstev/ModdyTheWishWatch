package com.moddingfromamod.world;

import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.wishbuilder.MakeFacts;

/**
 * <b>What a world's RULES file takes off its menus</b> (#3043 A7): a make whose facts say it does something the rules
 * deny is not offered there at all ({@link MakeView#HIDDEN}), on a Builder page, an Apprentice tile, a replay or a hotbar
 * fire alike, because they all ask {@code MakeGate}. One table maps a make's tags onto the world effects a rules file
 * names, so a world never lists the kinds it leaves out: it states its rules, and every make that would break one is
 * gone from its menus, a make added to the core later included, as soon as its facts carry the tag.
 * <ul>
 *   <li>{@link MakeFacts#WORLD_RULE} (a Builder rule, which holds for every player) ← a rule for the whole world;</li>
 *   <li>{@link MakeFacts#TRAVELS} (a trip off his base) ← outside his own base;</li>
 *   <li>{@link MakeFacts#OTHER_DIMENSION} ← the Nether and the End;</li>
 *   <li>{@link MakeFacts#VISITS_PLAYER} ← a {@code player_reach} that is not open (the same rule a {@code tp} to him
 *       answers to).</li>
 * </ul>
 * A world module's own answer ({@code WorldMakes}) comes after this one: it can lock or fit what the rules leave, never
 * bring back what they hide. Pure.
 */
public final class RuleMakes {

    private RuleMakes() {
    }

    /** Each tag a rules file can take off the menus, and the effects that take it off (any one of them). */
    public static final Map<String, Set<WorldEffect>> HIDES = table();

    private static Map<String, Set<WorldEffect>> table() {
        Map<String, Set<WorldEffect>> m = new LinkedHashMap<>();
        m.put(MakeFacts.WORLD_RULE, EnumSet.of(WorldEffect.WORLDWIDE_DATAPACKS_STANDING_RULES));
        m.put(MakeFacts.TRAVELS, EnumSet.of(WorldEffect.OUTSIDE_OWN_BASE));
        m.put(MakeFacts.OTHER_DIMENSION, EnumSet.of(WorldEffect.OTHER_DIMENSIONS));
        return java.util.Collections.unmodifiableMap(m);
    }

    /** {@link MakeView#HIDDEN} when {@code rules} deny something {@code facts} says the make does; else allowed. */
    public static MakeView view(WorldRules rules, MakeFacts facts) {
        return hiddenBy(rules, facts).isEmpty() ? MakeView.ALLOWED : MakeView.HIDDEN;
    }

    /** The tags of {@code facts} that {@code rules} take off the menus (empty: none). */
    public static List<String> hiddenBy(WorldRules rules, MakeFacts facts) {
        if (rules == null || facts == null) {
            return List.of();
        }
        return facts.tags().stream().filter(t -> hides(rules, t)).toList();
    }

    /** Do these rules take anything off the menus at all? (A world that denies none of the table's effects: no.) */
    public static boolean hidesAny(WorldRules rules) {
        return rules != null && (HIDES.keySet().stream().anyMatch(t -> hides(rules, t)) || hides(rules, MakeFacts.VISITS_PLAYER));
    }

    private static boolean hides(WorldRules rules, String tag) {
        if (MakeFacts.VISITS_PLAYER.equals(tag)) {   // another player: the world's player_reach rule
            return rules.playerReach() != com.moddingfromamod.agent.PlayerReach.Mode.OPEN;
        }
        Set<WorldEffect> by = HIDES.get(tag);
        return by != null && by.stream().anyMatch(rules::denies);
    }
}
