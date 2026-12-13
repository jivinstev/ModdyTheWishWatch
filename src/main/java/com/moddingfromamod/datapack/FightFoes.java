package com.moddingfromamod.datapack;

import java.util.Locale;
import java.util.function.Function;

/**
 * <b>Whom the "fights" ability goes for</b> (#445): its {@code FIGHTS} word turned into the selector filter the
 * template's {@code ${FOES}} is, and the words the child is told. Pure ({@code FightFoesTest}); the game's answers (is
 * this a creature id, is this one of his wished creatures) are handed in.
 *
 * <p>Never a player: {@code players}, {@code me} and the like are refused with the reason, and every filter this
 * returns leaves players out, so "everyone" means every creature but him.
 */
public final class FightFoes {

    private FightFoes() {
    }

    /** The answer: the filter and the child's words, or why not. */
    public record Foes(String clause, String words, String refusal) {

        static Foes no(String why) {
            return new Foes(null, null, why);
        }

        public boolean ok() {
            return refusal == null;
        }
    }

    /** What {@code FIGHTS} may be, for a refusal. */
    public static final String WORDS = "a kind of creature (zombie, skeleton, a mod's creature like "
            + "witherstormmod:wither_storm), one of his own wished creatures by its id, or monsters";

    /**
     * @param fights     the word, as the agent or the Builder passed it
     * @param mobId      a creature kind's id for a word ({@code zombies} is {@code minecraft:zombie}, {@code frostmaw}
     *                   a mod's), or null when the game has no such creature
     * @param species    one of his wished creatures' display name for its id, or null when it is not one
     * @param speciesTag the tag that wished creature wears, for its id
     */
    public static Foes of(String fights, Function<String, String> mobId, Function<String, String> species,
                          Function<String, String> speciesTag) {
        String w = fights == null ? "" : fights.strip().toLowerCase(Locale.ROOT);
        if (w.isEmpty()) {
            return Foes.no("fights needs FIGHTS: who it goes for — " + WORDS + ". Read it off his words; there "
                    + "is no default.");
        }
        String proxies = ",tag=!" + EffectVictims.PROXY_TAG;
        if (EffectVictims.PLAYERS.contains(w)) {
            return Foes.no("a creature is never set on a player, him or a friend, so FIGHTS cannot be '" + fights
                    + "'. If he wants it to chase HIM for a game, say so kindly and offer a creature to fight "
                    + "instead.");
        }
        if (EffectVictims.MONSTERS.contains(w)) {
            return new Foes(",type=" + EffectVictims.MONSTERS_TAG + proxies, "monsters", null);
        }
        if (EffectVictims.ANIMALS.contains(w)) {
            return new Foes(",type=" + EffectVictims.ANIMALS_TAG + proxies, "animals", null);
        }
        if (EffectVictims.MOBS.contains(w) || EffectVictims.EVERYONE.contains(w)) {
            return new Foes(EffectVictims.clause("mobs"), "any creature", null);
        }
        String name = species.apply(w);
        if (name != null) {
            return new Foes(",tag=" + speciesTag.apply(w) + proxies, name, null);
        }
        String id = mobId.apply(w);
        if (id == null) {
            return Foes.no("I do not know a creature called '" + fights + "' in this game. Use the name the game "
                    + "uses (rabbit, not bunny), a mod's id like witherstormmod:wither_storm, or say monsters.");
        }
        if (id.equals("minecraft:player")) {
            return Foes.no("a creature is never set on a player, him or a friend.");
        }
        return new Foes(",type=" + id + proxies, wordsFor(id), null);
    }

    /** {@code minecraft:zombie} as a child says it: "zombies". */
    public static String wordsFor(String id) {
        String path = id.substring(id.indexOf(':') + 1).replace('_', ' ');
        if (path.endsWith("s") || path.endsWith("sh") || path.endsWith("sheep")) {
            return path;
        }
        if (path.endsWith("y") && path.length() > 1 && "aeiou".indexOf(path.charAt(path.length() - 2)) < 0) {
            return path.substring(0, path.length() - 1) + "ies";
        }
        if (path.endsWith("man")) {
            return path.substring(0, path.length() - 3) + "men";
        }
        if (path.endsWith("wolf")) {
            return path.substring(0, path.length() - 1) + "ves";
        }
        return path + "s";
    }
}
