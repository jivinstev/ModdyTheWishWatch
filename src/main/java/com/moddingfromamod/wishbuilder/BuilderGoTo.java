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
 * <p>An installed mod's places (#401): its structures, {@code structure:<id>}, wherever its world generation can place
 * them (the lowering is {@code take_me_to} with {@code structure}, searched in the dimension it stands in), and its
 * dimensions, {@code dimension:<id>}. They are not catalogue picks: the server hands in what is installed
 * ({@link #installed}), on a page of their own ({@link #MODS_ID}), offered where a world offers the game's own places.
 *
 * <p>His creatures (#401): {@code own:creature:<uuid>} on "My things", where one of his is standing now; the lowering is
 * {@code take_me_to} with {@code creature}.
 *
 * <p>Another player (core #401 follow-up): {@code player:<name>} on the "Players" page, the players online now; the
 * lowering is {@code take_me_to} with {@code player}, which the world's {@code player_reach} rule allows or refuses,
 * as it does a {@code tp} to him.
 *
 * <p>Any creature near him (#446): {@code nearby:<kind>} on the "Creatures near me" page, the kinds loaded near him now
 * (another mod's by its own name); the lowering is {@code take_me_to} with {@code creature: "nearby:<kind>"}, which takes
 * him to the nearest of that kind, in front of it, on a pad at its height where it flies. Another player's creature
 * answers to the world's {@code player_reach}, as a visit does.
 *
 * <p>Left out, before that: another player (that is the compass's, behind the world's {@code player_reach}), and the places a search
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

    /** Another player: {@code player:<name>}. Not a catalogue pick: the "Players" page lists who is online. */
    public static final String PLAYER = "player:";
    /** The "Players" tile on the Where to? page: a page control, never a make. */
    public static final String PLAYERS_ID = "place:players";
    /** Stands for "another player" while the menus are walked with no player ({@code BuilderPageFacts}). */
    public static final String ANY_PLAYER = PLAYER + "*";

    /** The player a pick names ({@code player:Sam} -> {@code Sam}), or null. */
    public static String player(String id) {
        return id != null && id.startsWith(PLAYER) && id.length() > PLAYER.length() ? id.substring(PLAYER.length()) : null;
    }

    /** One of his creatures on "My things": {@code own:creature:<its uuid>} (#401). */
    public static final String CREATURE = "creature:";

    /** The creature a pick names ({@code own:creature:<uuid>} -> the uuid), or null. */
    public static String creature(String id) {
        String o = own(id);
        return o != null && o.startsWith(CREATURE) && o.length() > CREATURE.length() ? o.substring(CREATURE.length()) : null;
    }

    /** #446: the nearest creature of a kind near him: {@code nearby:<kind>} ({@code nearby:minecraft:ghast}). */
    public static final String NEARBY = "nearby:";
    /** The "Creatures near me" tile on the Where to? page: a page control, never a make. */
    public static final String CREATURES_ID = "place:creatures";
    /** Stands for "a creature near him" while the menus are walked with no player ({@code BuilderPageFacts}). */
    public static final String ANY_NEARBY = NEARBY + "*";

    /** The kind a pick names ({@code nearby:minecraft:ghast} -> {@code minecraft:ghast}), or null. */
    public static String nearby(String id) {
        return id != null && id.startsWith(NEARBY) && id.length() > NEARBY.length() ? id.substring(NEARBY.length()) : null;
    }

    /** An installed mod's structure: {@code structure:<id>} (#401). */
    public static final String STRUCTURE = "structure:";
    /** The "Places from mods" tile on the Where to? page: a page control, never a make. */
    public static final String MODS_ID = "place:mods";

    /**
     * An installed mod's place: a structure ({@code structure:<id>}) or a dimension ({@code dimension:<id>}), its
     * words ("Sky temple"), and the dimension it is in ({@code minecraft:overworld}; a dimension's own id).
     */
    public record Place(String id, String label, String dimension) {
    }

    private static volatile java.util.function.Supplier<List<Place>> installed = List::of;

    /** The server hands in its installed mods' places; a unit test hands in its own, or none. */
    public static void installed(java.util.function.Supplier<List<Place>> places) {
        installed = places == null ? List::of : places;
    }

    /** Every installed mod's place, structures then dimensions, in the order the server handed them in. */
    public static List<Place> installed() {
        List<Place> p = installed.get();
        return p == null ? List.of() : p;
    }

    /** The installed place a pick names, or null. */
    public static Place modPlace(String id) {
        if (id == null || !(id.startsWith(STRUCTURE) || id.startsWith(DIM)) || DIMS.containsKey(id)) {
            return null;
        }
        for (Place p : installed()) {
            if (p.id().equals(id)) {
                return p;
            }
        }
        return null;
    }

    /** "Ancient sky temple" for {@code somemod:ancient_sky_temple}: the words of an id's path. Pure. */
    public static String readable(String id) {
        String path = id.substring(id.lastIndexOf(':') + 1);
        path = path.substring(path.lastIndexOf('/') + 1).replace('_', ' ').strip();
        return path.isEmpty() ? id : Character.toUpperCase(path.charAt(0)) + path.substring(1);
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
        if (id != null && DIMS.containsKey(id)) {
            return id.substring(DIM.length());
        }
        Place p = modPlace(id);
        return p != null && id.startsWith(DIM) ? p.dimension() : null;
    }

    /** The structure a pick names ({@code structure:somemod:sky_temple} -> its id), or null when it is not installed. */
    public static String structure(String id) {
        return id != null && id.startsWith(STRUCTURE) && modPlace(id) != null ? id.substring(STRUCTURE.length()) : null;
    }

    /** True when a make to {@code id} leaves the Overworld: a dimension, or a mod's structure that stands elsewhere. */
    public static boolean otherDimension(String id) {
        if (dimension(id) != null) {
            return true;
        }
        Place p = structure(id) == null ? null : modPlace(id);
        return p != null && !"minecraft:overworld".equals(p.dimension());
    }

    /** True when {@code id} is somewhere a Go-to make can take him. */
    public static boolean offered(String id) {
        return word(id) != null || dimension(id) != null || own(id) != null || structure(id) != null || player(id) != null
                || nearby(id) != null;
    }

    /** The key of a pick's words in {@link BuilderVocab#PLACES}: the compass's word, or the dimension's path. */
    public static String key(String id) {
        return DIMS.containsKey(id) ? DIMS.get(id)[0] : word(id);
    }

    /** The tile's words: "A jungle", "Trial chambers", "The Nether". */
    public static String label(String id) {
        if (own(id) != null) {
            String n = ownName(id);
            return n == null ? "My things" : "My " + n;
        }
        if (player(id) != null) {
            return ANY_PLAYER.equals(id) ? "Another player" : player(id);
        }
        if (nearby(id) != null) {
            return ANY_NEARBY.equals(id) ? "A creature near me" : readable(nearby(id));
        }
        if (DIMS.containsKey(id)) {
            String said = DIMS.get(id)[1];
            return Character.toUpperCase(said.charAt(0)) + said.substring(1);
        }
        if (modPlace(id) != null) {
            return modPlace(id).label();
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
        if (MODS_ID.equals(id)) {
            return "minecraft:filled_map";
        }
        if (PLAYERS_ID.equals(id) || player(id) != null) {
            return "minecraft:player_head";
        }
        if (creature(id) != null) {
            return "minecraft:lead";
        }
        if (CREATURES_ID.equals(id) || nearby(id) != null) {
            return "minecraft:spyglass";
        }
        if (own(id) != null) {
            return "minecraft:oak_door";
        }
        if (DIMS.containsKey(id)) {
            return DIMS.get(id)[2];
        }
        if (modPlace(id) != null) {
            return id.startsWith(DIM) ? "minecraft:end_portal_frame" : "minecraft:filled_map";
        }
        String w = word(id);
        return w == null ? "minecraft:compass" : ICONS.getOrDefault(w, "minecraft:compass");
    }

    /** The take_me_to arguments for a pick: {@code {"place": "<word>"}} or {@code {"dimension": "<id>"}}. */
    public static Map<String, String> args(String id) {
        Map<String, String> out = new LinkedHashMap<>();
        if (creature(id) != null) {
            out.put("creature", creature(id));
            return out;
        }
        if (player(id) != null) {
            out.put("player", player(id));
            return out;
        }
        if (nearby(id) != null) {
            out.put("creature", id);   // #446: take_me_to's creature, as nearby:<kind>
            return out;
        }
        if (own(id) != null) {
            out.put("what", own(id));
            return out;
        }
        if (structure(id) != null) {
            out.put("structure", structure(id));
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
        if (DIMS.containsKey(id)) {
            return DIMS.get(id)[1];
        }
        if (player(id) != null) {
            return ANY_PLAYER.equals(id) ? "another player" : player(id);
        }
        if (nearby(id) != null) {
            return ANY_NEARBY.equals(id) ? "a creature near you" : "the " + readable(nearby(id)).toLowerCase(Locale.ROOT);
        }
        if (modPlace(id) != null) {
            return modPlace(id).label().toLowerCase(Locale.ROOT);
        }
        String w = word(id);
        return w == null ? "somewhere" : LocateTargets.of(w).said().toLowerCase(Locale.ROOT);
    }
}
