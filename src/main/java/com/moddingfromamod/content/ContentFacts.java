package com.moddingfromamod.content;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * <b>What the content index knows about a creature and a mod beyond its name</b> (#399, #400): each living creature's
 * spawn egg, whether it is a boss, hostile and tameable, and each mod's display name. Read from the game's own registries
 * when the index is built ({@code ContentIndexes.facts}), kept in {@code corpus/apprentice/content-index.json} beside the
 * entries, so the Builder, the Apprentice and its Python twin ({@code tools/content_search.py}) read the same facts.
 * Pure.
 *
 * @param mobs each living creature's facts, by id
 * @param mods each namespace's mod display name ("Mowzie's Mobs")
 */
public record ContentFacts(Map<String, Mob> mobs, Map<String, String> mods) {

    public static final ContentFacts NONE = new ContentFacts(Map.of(), Map.of());

    /**
     * @param egg     its spawn egg item, or null when it has none
     * @param boss    the {@code c:bosses} tag, or a default max health of the core's boss line or more
     * @param hostile its category is monster
     * @param tame    a player can own it (tamed, or a horse he rides)
     */
    public record Mob(String egg, boolean boss, boolean hostile, boolean tame) {
    }

    public ContentFacts {
        mobs = Map.copyOf(mobs);
        mods = Map.copyOf(mods);
    }

    public Mob mob(String id) {
        return id == null ? null : mobs.get(id);
    }

    /** The mod's display name for this namespace, or null. */
    public String modName(String ns) {
        return ns == null ? null : mods.get(ns);
    }

    /** A creature quality a child names (#400): "boss", "hostile", "friendly", "pet". */
    public enum Quality {
        BOSS, HOSTILE, FRIENDLY, PET;

        /** Does this creature have the quality? (Friendly: not hostile; a friendly boss is still a boss.) */
        public boolean of(Mob m) {
            return m != null && switch (this) {
                case BOSS -> m.boss();
                case HOSTILE -> m.hostile();
                case FRIENDLY -> !m.hostile();
                case PET -> m.tame();
            };
        }
    }

    /** Each word a child uses for a quality, and the quality it names. tools/content_search.py {@code QUALITY_WORDS}. */
    public static final Map<String, Quality> QUALITY_WORDS = Map.ofEntries(
            Map.entry("boss", Quality.BOSS), Map.entry("bosses", Quality.BOSS),
            Map.entry("hostile", Quality.HOSTILE), Map.entry("monster", Quality.HOSTILE),
            Map.entry("monsters", Quality.HOSTILE), Map.entry("scary", Quality.HOSTILE), Map.entry("mean", Quality.HOSTILE),
            Map.entry("evil", Quality.HOSTILE), Map.entry("enemy", Quality.HOSTILE), Map.entry("enemies", Quality.HOSTILE),
            Map.entry("friendly", Quality.FRIENDLY), Map.entry("nice", Quality.FRIENDLY), Map.entry("peaceful", Quality.FRIENDLY),
            Map.entry("passive", Quality.FRIENDLY), Map.entry("gentle", Quality.FRIENDLY),
            Map.entry("pet", Quality.PET), Map.entry("pets", Quality.PET), Map.entry("tame", Quality.PET),
            Map.entry("tameable", Quality.PET), Map.entry("tamable", Quality.PET));

    /** Words that may stand beside a quality word and say nothing more ("a boss from it", "a friendly one"). */
    public static final Set<String> FILLER = Set.of("a", "an", "the", "some", "one", "ones", "from", "of", "in", "mob",
            "mobs", "creature", "creatures", "thing", "things", "that", "is", "which", "i", "can",
            "keep", "really", "very", "big", "mod", "s");

    /**
     * The qualities these words name, or null when they are not quality words alone: at least one quality word and
     * nothing else but filler.
     */
    public static Set<Quality> qualities(List<String> words) {
        java.util.EnumSet<Quality> out = java.util.EnumSet.noneOf(Quality.class);
        for (String w : words) {
            String l = w.toLowerCase(Locale.ROOT);
            Quality q = QUALITY_WORDS.get(l);
            if (q != null) {
                out.add(q);
            } else if (!FILLER.contains(l)) {
                return null;
            }
        }
        return out.isEmpty() ? null : out;
    }
}
