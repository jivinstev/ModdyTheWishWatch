package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.moddingfromamod.item.LocateTargets;

/**
 * <b>"Go somewhere": the Builder's places</b> (Track A, A7). A Go-to make takes him to the nearest place of a kind he
 * picked: a biome or a structure, the same places the finding compass searches ({@link LocateTargets}), by the same
 * safe search ({@code item/Locate.find}). A pick is {@code place:<word>} ({@code place:jungle}); the lowering is one
 * {@code take_me_to} call with {@code place}, which searches, refuses where a world keeps a wish on his own base, and
 * moves him. Nothing is built and nothing is kept: going somewhere is not a thing on his shelf.
 *
 * <p>And the game's own worlds, {@code dimension:<id>} ({@code dimension:minecraft:the_nether}): the lowering is
 * {@code take_me_to} with {@code dimension}, which lands him on safe ground there (the End on its obsidian platform, the
 * Nether at his own spot scaled down, the Overworld at the world's spawn).
 *
 * <p>Left out: another player (that is the compass's, behind the world's {@code player_reach}), and the places a search
 * of the overworld can never find (a nether fortress, a bastion: another dimension). Pure: no Minecraft type.
 */
public final class BuilderGoTo {

    private BuilderGoTo() {
    }

    public static final String PREFIX = "place:";
    /**
     * One of his own standing buildings: {@code own:<build id>}. Not a catalogue pick: the "My things" page lists his,
     * worked out when the page opens ({@code BuilderFlow.mineTo}); the lowering is {@code take_me_to} with {@code what}.
     */
    public static final String OWN = "own:";
    /** The "My things" tile on the Where to? page: a page control (it opens his list), never a make. */
    public static final String MINE_ID = "place:mine";
    /** Stands for "one of his things" while the menus are walked with no player ({@code BuilderPageFacts}). */
    public static final String ANY_OWN = OWN + "*";

    /** A building's name by its id ({@code BuildRegistry}, handed in by the server); null when unknown. */
    private static volatile java.util.function.Function<String, String> ownNames = id -> null;

    /** The server hands its building names in; a unit test leaves none. */
    public static void ownNames(java.util.function.Function<String, String> names) {
        ownNames = names == null ? id -> null : names;
    }

    /** The building a pick names ({@code own:b_12} -> {@code b_12}), or null when it is not one of his things. */
    public static String own(String id) {
        return id != null && id.startsWith(OWN) && id.length() > OWN.length() ? id.substring(OWN.length()) : null;
    }

    private static String ownName(String id) {
        String b = own(id);
        String n = b == null || id.equals(ANY_OWN) ? null : ownNames.apply(b);
        return n == null || n.isBlank() ? null : n.strip();
    }

    /** A whole dimension: {@code dimension:minecraft:the_end}. */
    public static final String DIM = "dimension:";

    /** The game's own dimensions he may be taken to: id -> {key, what he reads, icon}. */
    static final Map<String, String[]> DIMS = new LinkedHashMap<>();

    static {
        DIMS.put(DIM + "minecraft:the_nether", new String[] {"the_nether", "the Nether", "minecraft:netherrack"});
        DIMS.put(DIM + "minecraft:the_end", new String[] {"the_end", "the End", "minecraft:end_stone"});
        DIMS.put(DIM + "minecraft:overworld", new String[] {"overworld", "the Overworld", "minecraft:grass_block"});
    }

    /** Places no overworld search finds, or that are not a place to go: never offered. */
    static final Set<String> LEFT_OUT = Set.of(LocateTargets.PLAYER, "nether_fortress", "bastion");

    /** The icon each place's tile draws (a vanilla item); a place not listed draws a compass. */
    static final Map<String, String> ICONS = Map.ofEntries(
            Map.entry("village", "minecraft:bell"), Map.entry("ancient_city", "minecraft:sculk_catalyst"),
            Map.entry("stronghold", "minecraft:ender_eye"), Map.entry("mineshaft", "minecraft:rail"),
            Map.entry("temple", "minecraft:chiseled_sandstone"), Map.entry("desert_temple", "minecraft:chiseled_sandstone"),
            Map.entry("jungle_temple", "minecraft:mossy_cobblestone"), Map.entry("woodland_mansion", "minecraft:dark_oak_planks"),
            Map.entry("ocean_monument", "minecraft:prismarine"), Map.entry("shipwreck", "minecraft:oak_boat"),
            Map.entry("ruined_portal", "minecraft:crying_obsidian"), Map.entry("pillager_outpost", "minecraft:crossbow"),
            Map.entry("igloo", "minecraft:snow_block"), Map.entry("trial_chambers", "minecraft:copper_block"),
            Map.entry("buried_treasure", "minecraft:heart_of_the_sea"), Map.entry("plains", "minecraft:short_grass"),
            Map.entry("jungle", "minecraft:jungle_sapling"), Map.entry("desert", "minecraft:sand"),
            Map.entry("ocean", "minecraft:water_bucket"), Map.entry("mountain", "minecraft:stone"),
            Map.entry("forest", "minecraft:oak_sapling"), Map.entry("taiga", "minecraft:spruce_sapling"),
            Map.entry("savanna", "minecraft:acacia_sapling"), Map.entry("badlands", "minecraft:terracotta"),
            Map.entry("swamp", "minecraft:lily_pad"), Map.entry("snow", "minecraft:snowball"),
            Map.entry("mushroom_island", "minecraft:red_mushroom"), Map.entry("cherry_grove", "minecraft:cherry_sapling"),
            Map.entry("cave", "minecraft:pointed_dripstone"), Map.entry("lush_cave", "minecraft:glow_berries"));

    /** Every place offered, as {@code place:<word>}, in the compass's order. */
    public static List<String> ids() {
        List<String> out = new ArrayList<>();
        for (String w : LocateTargets.words()) {
            if (!LEFT_OUT.contains(w)) {
                out.add(PREFIX + w);
            }
        }
        out.addAll(DIMS.keySet());
        return out;
    }

    /** The catalogue ids a world's Builder list holds for these (all of them on the reviewed list). */
    public static List<String> catalogueIds() {
        return ids();
    }

    /** The compass's word in a pick ({@code place:jungle} → {@code jungle}), or null when it is not a place offered. */
    public static String word(String id) {
        if (id == null || !id.startsWith(PREFIX)) {
            return null;
        }
        String w = id.substring(PREFIX.length());
        return LocateTargets.of(w) != null && !LEFT_OUT.contains(w) ? w : null;
    }

    /** The dimension a pick names ({@code dimension:minecraft:the_end} -> {@code minecraft:the_end}), or null. */
    public static String dimension(String id) {
        return id != null && DIMS.containsKey(id) ? id.substring(DIM.length()) : null;
    }

    /** True when {@code id} is somewhere a Go-to make can take him. */
    public static boolean offered(String id) {
        return word(id) != null || dimension(id) != null || own(id) != null;
    }

    /** The key of a pick's words in {@link BuilderVocab#PLACES}: the compass's word, or the dimension's path. */
    public static String key(String id) {
        return dimension(id) != null ? DIMS.get(id)[0] : word(id);
    }

    /** The tile's words: "A jungle", "Trial chambers", "The Nether". */
    public static String label(String id) {
        if (own(id) != null) {
            String n = ownName(id);
            return n == null ? "My things" : "My " + n;
        }
        if (dimension(id) != null) {
            String said = DIMS.get(id)[1];
            return Character.toUpperCase(said.charAt(0)) + said.substring(1);
        }
        String w = word(id);
        if (w == null) {
            return "Somewhere";
        }
        String said = LocateTargets.of(w).said();
        return Character.toUpperCase(said.charAt(0)) + said.substring(1);
    }

    /** The tile's icon. */
    public static String icon(String id) {
        if (MINE_ID.equals(id)) {
            return "minecraft:red_bed";
        }
        if (own(id) != null) {
            return "minecraft:oak_door";
        }
        if (dimension(id) != null) {
            return DIMS.get(id)[2];
        }
        String w = word(id);
        return w == null ? "minecraft:compass" : ICONS.getOrDefault(w, "minecraft:compass");
    }

    /** The take_me_to arguments for a pick: {@code {"place": "<word>"}} or {@code {"dimension": "<id>"}}. */
    public static Map<String, String> args(String id) {
        Map<String, String> out = new LinkedHashMap<>();
        if (own(id) != null) {
            out.put("what", own(id));
            return out;
        }
        if (dimension(id) != null) {
            out.put("dimension", dimension(id));
            return out;
        }
        out.put("place", word(id));
        return out;
    }

    /** "the jungle" for the words he reads ("Going to a jungle…"). */
    public static String said(String id) {
        if (own(id) != null) {
            String n = ownName(id);
            return n == null ? "your things" : "your " + n;
        }
        if (dimension(id) != null) {
            return DIMS.get(id)[1];
        }
        String w = word(id);
        return w == null ? "somewhere" : LocateTargets.of(w).said().toLowerCase(Locale.ROOT);
    }
}
