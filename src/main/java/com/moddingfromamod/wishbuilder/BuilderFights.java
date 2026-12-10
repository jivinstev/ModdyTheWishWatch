package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * <b>"Fights ___" in the Builder</b> (#445): the special move {@code ability:fights}, and the page after the special
 * moves that asks whom it fights. The page is the rule page's "Which animal or monster?" list with "Monsters" first,
 * plus 🔍 Find, so any installed creature (a mod's boss included) can be picked. The pick is kept in the spec's
 * {@code fights} opt and lowered to the {@code fights} effect's {@code FIGHTS}.
 *
 * <p>Pure: {@code BuilderFightsTest}.
 */
public final class BuilderFights {

    private BuilderFights() {
    }

    /** The special move's tile id. */
    public static final String ABILITY = "ability:fights";
    /** The spec's opt, and the Apprentice tree's slot. */
    public static final String SLOT = "foe";
    /** The spec opt it is kept in. */
    public static final String OPT = "fights";
    /** Every hostile mob. */
    public static final String MONSTERS = "foe:monsters";
    public static final String MONSTERS_LABEL = "Monsters";
    public static final String MONSTERS_ICON = "minecraft:zombie_head";
    public static final String TITLE = "Who does it fight?";

    /** The verbs a foe follows in his words ("fights zombies", "attack the wither storm"). */
    public static final List<String> VERBS = List.of("fights", "fight", "attacks", "attack", "battles", "hunts",
            "goes after", "kills");

    /** The words "Monsters" is read by, after a fight verb. */
    public static final List<String> MONSTER_WORDS = List.of("monsters", "monster", "bad guys", "baddies", "mobs",
            "enemies", "bad mobs", "hostile mobs");

    /** Is this a foe a page may hold: Monsters, or a mob ({@code mob:<id>}). */
    public static boolean isFoe(String id) {
        return MONSTERS.equals(id) || id != null && id.startsWith("mob:") && id.indexOf(':', 4) > 4;
    }

    /** The effect's {@code FIGHTS} for a kept foe; an unnamed one is monsters (the page's first). */
    public static String param(String foe) {
        if (foe == null || foe.isBlank() || MONSTERS.equals(foe) || !foe.startsWith("mob:")) {
            return "monsters";
        }
        return foe.substring("mob:".length());
    }

    /**
     * A foe's words: the fight verbs before its own names ("fights zombies", "attacks the zombie"), never the bare noun:
     * "a cow that fights zombies" is a cow, and only what it fights is the foe.
     */
    public static List<String> words(List<String> names) {
        List<String> out = new ArrayList<>();
        for (String v : VERBS) {
            for (String n : names) {
                String w = n.toLowerCase(Locale.ROOT).strip();
                out.add(v + " " + w);
                out.add(v + " the " + w);
            }
        }
        return out;
    }
}
