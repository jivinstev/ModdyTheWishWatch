package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.moddingfromamod.datapack.ItemTriggers;
import com.moddingfromamod.wish.ForbiddenBlocks;

/**
 * <b>Any Minecraft item as a Builder item</b> (#234): the item kind's "What is it?" is no longer only the
 * {@link BuilderItemPowers#STOCK} list. Every vanilla item the game has can be the thing a power rides on, and which
 * ones, with which trigger, is decided by RULES, never by a list of items:
 * <ul>
 *   <li><b>what it does when used</b> comes from the trigger table ({@code items/trigger-compat.json}, read by
 *       {@link ItemTriggers}, the same table {@code make_item} obeys): a goat horn is blown, so a power rides when he
 *       is done blowing it ({@code on_use_done}); an egg is thrown; an apple is eaten; a helmet is worn. An item that
 *       does nothing of its own on a click is held and tapped, like a wand. An item whose own action no trigger can
 *       ride (a bucket, a fishing rod, a spawn egg, a boat) is not offered: a power would take its click away;</li>
 *   <li><b>a weapon or a tool</b> rides its use, read off its name the way the trigger table reads armour: a
 *       {@code _sword} or {@code _axe} when it hits, a {@code _pickaxe}, {@code _shovel} or {@code _hoe} when it mines;</li>
 *   <li><b>never</b> an item a wish may not hand over ({@link ForbiddenBlocks}), nor Moddy's own. Another mod's item
 *       (#378) is offered when it places no block entity, with the trigger its own components say (a weapon, a tool,
 *       armour, food), else the one its name says, else held and tapped ({@link #setRegistry(Map, Map)});</li>
 *   <li><b>rare things are allowed</b>: a wish is magic. A world that wants fewer says so with its item tier
 *       ({@link #offeredAt}).</li>
 * </ul>
 * The 17 stock items stay as the first page, with their hand-picked labels; an item that IS one of them (a bow) is
 * not offered twice.
 *
 * <p>The registry is the game's: {@link ItemBaseRegistry} hands it over at start-up (the item ids, each with its
 * rarity, after the game's own operator-only items are left out). Pure, so a test gives its own.
 */
public final class ItemBases {

    private ItemBases() {
    }

    /** A derived item's id is its registry id, which is how a spec tells it from a stock item ({@code wand}). */
    public static boolean isItemId(String id) {
        return id != null && id.indexOf(':') > 0;
    }

    /** The "What is it?" page's tile that opens every other Minecraft item, and the group pages' tile prefix. */
    public static final String ANY_ID = "anyitem:more";
    public static final String ANY_LABEL = "🧰 Any Minecraft item…";
    public static final String ANY_ICON = "minecraft:chest";
    public static final String GROUP_PREFIX = "anygroup:";

    /** Vanilla's rarity names (lower case), as {@link ItemBaseRegistry} reports them. */
    public static final String COMMON = "common";

    /** item id → rarity, in the registry's order. Empty until the game hands it over. */
    private static volatile Map<String, String> registry = Map.of();
    private static volatile Map<String, BuilderItemPowers.Stock> derived = Map.of();

    /** Hand over the game's items (id → rarity name). Replaces whatever was there. */
    public static synchronized void setRegistry(Map<String, String> itemsToRarity) {
        setRegistry(itemsToRarity, Map.of());
    }

    /**
     * #378: the same, with the other mods' items that may carry a power ({@code modItems}: id → the trigger its own data
     * says, {@code ""} when it says none). {@link ItemBaseRegistry} hands over only a mod's item that places no block
     * entity, never Moddy's own; the trigger comes from the item's components (a weapon is hit with, a tool mines, armour
     * is worn, food is eaten), else from its name the way vanilla's is read, else it is held and tapped: an item whose own
     * action is unknown is never dropped for it.
     */
    public static synchronized void setRegistry(Map<String, String> itemsToRarity, Map<String, String> modItems) {
        Map<String, String> copy = new LinkedHashMap<>();
        itemsToRarity.forEach((k, v) -> copy.put(k, v == null ? COMMON : v.toLowerCase(Locale.ROOT)));
        registry = Collections.unmodifiableMap(copy);
        mods = Map.copyOf(modItems);
        derived = derive(registry, mods);
    }

    private static volatile Map<String, String> mods = Map.of();

    /** Every item this registry offers, beyond the stock items, in the registry's order. */
    public static List<BuilderItemPowers.Stock> all() {
        return List.copyOf(derived.values());
    }

    /** The item {@code id} makes, or null when it is not offered (unknown, forbidden, or nothing can ride it). */
    public static BuilderItemPowers.Stock of(String id) {
        return id == null ? null : derived.get(id);
    }

    /** Its rarity, {@link #COMMON} when unknown. */
    public static String rarity(String id) {
        return registry.getOrDefault(id, COMMON);
    }

    private static final java.util.regex.Pattern BETTER_THAN_BASIC = java.util.regex.Pattern.compile(
            "minecraft:(?:diamond|netherite)_.*");

    /**
     * Is a derived item offered at a world's item tier? {@link BuilderItemPowers#TIER_ANY}: always. The basic tier
     * ("no piles of rare things"): only a {@link #COMMON} item, and no diamond or netherite piece, which the stock
     * items' basic tier already turns into stone.
     */
    public static boolean offeredAt(BuilderItemPowers.Stock s, String tier) {
        if (!BuilderItemPowers.TIER_BASIC.equals(tier)) {
            return true;
        }
        return COMMON.equals(rarity(s.id())) && !BETTER_THAN_BASIC.matcher(s.id()).matches();
    }

    /**
     * The trigger an item's use gives a power, or null when no power can ride it: a weapon's hit, a tool's mining, else
     * the trigger table's ({@code held} for an item that does nothing of its own).
     */
    public static String triggerFor(String id) {
        String bare = id.substring(id.indexOf(':') + 1);
        if (bare.endsWith("_sword") || bare.endsWith("_axe")) {
            return "on_hit";
        }
        if (bare.endsWith("_pickaxe") || bare.endsWith("_shovel") || bare.endsWith("_hoe")) {
            return "on_mine";
        }
        String action = ItemTriggers.actionOf(id);
        String shape = ItemTriggers.NONE.equals(action) ? "held" : ItemTriggers.redirectFor(action);
        if (shape == null) {
            return null;
        }
        return ItemTriggers.check(id, shape).ok() ? shape : null;
    }

    /** "minecraft:goat_horn" → "Goat Horn" (a mod's item takes its English name instead, when the index has it). */
    public static String label(String id) {
        String bare = id.substring(id.indexOf(':') + 1);
        StringBuilder b = new StringBuilder();
        for (String w : bare.split("_")) {
            if (w.isEmpty()) {
                continue;
            }
            if (b.length() > 0) {
                b.append(' ');
            }
            b.append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
        }
        return b.toString();
    }

    /** The group a trigger's items are listed under ({@link #GROUPS}). */
    public static String groupOf(String shape) {
        if (shape.startsWith("worn_")) {
            return "wear";
        }
        return switch (shape) {
            case "on_hit" -> "weapons";
            case "on_mine" -> "tools";
            case "arrow", "on_shot", "on_throw_land" -> "throw";
            case "on_consume" -> "food";
            case "on_use_done", "on_block" -> "use";
            default -> "hold";
        };
    }

    /** A group of the "Any Minecraft item" page: its id, the kid's label and the vanilla item its tile shows. */
    public record Group(String id, String label, String tile) {
    }

    /** The groups, in the page's order. */
    public static final List<Group> GROUPS = List.of(
            new Group("weapons", "Weapons (hit things)", "minecraft:netherite_sword"),
            new Group("tools", "Tools (mine with them)", "minecraft:netherite_pickaxe"),
            new Group("throw", "Things to throw or shoot", "minecraft:ender_pearl"),
            new Group("use", "Things to blow, brush or look through", "minecraft:goat_horn"),
            new Group("wear", "Things to wear", "minecraft:elytra"),
            new Group("food", "Food and drink", "minecraft:golden_apple"),
            new Group("hold", "Anything else (hold it and tap)", "minecraft:totem_of_undying"));

    public static Group group(String id) {
        return GROUPS.stream().filter(g -> g.id().equals(id)).findFirst().orElse(null);
    }

    /** The derived items of one group, in the registry's order. */
    public static List<BuilderItemPowers.Stock> inGroup(String group) {
        List<BuilderItemPowers.Stock> out = new ArrayList<>();
        for (BuilderItemPowers.Stock s : derived.values()) {
            if (groupOf(s.shape()).equals(group)) {
                out.add(s);
            }
        }
        return out;
    }

    static Map<String, BuilderItemPowers.Stock> derive(Map<String, String> reg) {
        return derive(reg, Map.of());
    }

    static Map<String, BuilderItemPowers.Stock> derive(Map<String, String> reg, Map<String, String> modItems) {
        // an item that IS a stock item (its tile or the real item it is built on) is that stock item, once
        java.util.Set<String> stockItems = new java.util.HashSet<>();
        for (BuilderItemPowers.Stock s : BuilderItemPowers.STOCK) {
            stockItems.add(s.tile());
            if (!s.base().isEmpty()) {
                stockItems.add(s.base());
            }
        }
        // the stock items' icon for each trigger (the icon only names a pack picture; a real item draws itself)
        Map<String, String> iconFor = new HashMap<>();
        for (BuilderItemPowers.Stock s : BuilderItemPowers.STOCK) {
            iconFor.putIfAbsent(s.shape(), s.icon());
        }
        Map<String, String> shapes = new LinkedHashMap<>();
        for (String id : reg.keySet()) {
            boolean mod = !id.startsWith("minecraft:");
            if ((mod && (!modItems.containsKey(id) || id.startsWith(com.moddingfromamod.content.Found.OWN)))
                    || stockItems.contains(id) || ForbiddenBlocks.isForbiddenId(id)) {
                continue;
            }
            String said = mod ? modItems.get(id) : "";
            String shape = said != null && !said.isEmpty() ? said : triggerFor(id);
            if (shape != null) {
                shapes.put(id, shape);
            }
        }
        // a name's last word is a word for the item too ("horn" for the goat horn) when no other item ends in it
        Map<String, Integer> heads = new HashMap<>();
        // counted over EVERY item the game has, singular and plural alike: "block" ends dozens of names, so it is no
        // word for the one block-named item that happens to be offered; "horn" ends only the goat horn's
        for (String id : reg.keySet()) {
            heads.merge(singular(head(id)), 1, Integer::sum);
        }
        for (BuilderItemPowers.Stock s : BuilderItemPowers.STOCK) {
            for (String w : s.words()) {
                heads.merge(singular(w.toLowerCase(Locale.ROOT)), 2, Integer::sum);   // a stock item's word stays its own
            }
        }
        Map<String, BuilderItemPowers.Stock> out = new LinkedHashMap<>();
        shapes.forEach((id, shape) -> {
            // a mod's item by its English name (its id can say something else: "sculptor_staff" is a Geomancer Staff)
            String named = id.startsWith("minecraft:") ? null
                    : com.moddingfromamod.content.Found.name(com.moddingfromamod.content.ContentIndex.Kind.ITEM, id);
            String label = named != null ? com.moddingfromamod.content.ContentIndex.readableName(named, id) : label(id);
            List<String> words = new ArrayList<>();
            String said = BuilderTree.normal(label);   // a word is letters, digits and spaces: "Geomancer's Staff" -> "geomancer s staff"
            if (!said.isEmpty()) {
                words.add(said);
            }
            String head = head(id);
            if (!head.isEmpty() && head.matches("[a-z0-9]+") && !words.contains(head)
                    && heads.getOrDefault(singular(head), 0) == 1) {
                words.add(head);
            }
            out.put(id, new BuilderItemPowers.Stock(id, label, id, shape, id, iconFor.getOrDefault(shape, "wand"),
                    label, "", List.copyOf(words)));
        });
        return Collections.unmodifiableMap(out);
    }

    /** "blocks" → "block": a name's plural and singular are one word here. */
    private static String singular(String w) {
        return w.length() > 3 && w.endsWith("s") && !w.endsWith("ss") ? w.substring(0, w.length() - 1) : w;
    }

    private static String head(String id) {
        String bare = id.substring(id.indexOf(':') + 1);
        int u = bare.lastIndexOf('_');
        return u < 0 ? bare : bare.substring(u + 1);
    }
}
