package com.moddingfromamod.datapack;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * <b>Does the trigger table know every item that does something of its own on a right-click?</b> (#240)
 *
 * <p>Since #235 an item the table ({@code items/trigger-compat.json}, {@link ItemTriggers}) does not name, and no
 * suffix rule covers, counts as doing nothing on a click, so a Builder power is offered on it as a held item and
 * takes that click. Right for a stick; wrong for an item with a use of its own, which would quietly lose it. Every
 * new Minecraft version on the ladder can add such an item, so the live registry is walked
 * ({@code ItemActionAuditGameTest}) and each item's {@link Signal}s are checked here against the table.
 *
 * <p><b>The signals are exactly what Minecraft 1.21.11 does on a right-click in the air</b> ({@code Item.use}): the
 * item's class overrides {@code use}, or its components make the base {@code use} act (a consumable is consumed, a
 * swappable equippable is put on, a blocks-attacks item raises, a kinetic weapon -- a spear -- is held out to charge). A click on a BLOCK ({@code useOn}: a hoe tilling, a
 * shovel pathing, every block item placing) is deliberately not a signal: the table keeps those {@code none} on
 * purpose (its own comment says why), so there is no exception list to keep.
 *
 * <p>Minecraft-free: the GameTest hands over plain ids and signals, and the table is a function, so a test can drop
 * a row and see the audit name the item.
 */
public final class ItemActionAudit {

    private ItemActionAudit() {
    }

    /** Why an item's right-click in the air does something of its own. */
    public enum Signal {
        /** its class overrides {@code Item.use} (a bow, a bucket, an ender pearl, a goat horn…) */
        OWN_USE("its class has its own use"),
        /** it carries {@code minecraft:consumable} (eaten or drunk) */
        CONSUMABLE("it is consumed"),
        /** it carries a swappable {@code minecraft:equippable} that a player may wear (put on with a click); an animal's
         *  armour, carpet or harness is swappable too, but does nothing on the player's own click */
        SWAPPABLE_EQUIP("it is put on with a click"),
        /** it carries {@code minecraft:blocks_attacks} (raised like a shield) */
        BLOCKS_ATTACKS("it is raised to block"),
        /** it carries {@code minecraft:kinetic_weapon} (a 1.21.11 spear, held out to charge) */
        KINETIC_WEAPON("it is held out to charge");

        public final String words;

        Signal(String words) {
            this.words = words;
        }
    }

    /**
     * Every item with a signal whose table action is {@link ItemTriggers#NONE}, as one line each ("id: why"), sorted.
     * Empty means the table knows them all.
     *
     * @param signals item id → its signals (an item with none can be left out)
     * @param actionOf the table's lookup ({@link ItemTriggers#actionOf} in the game)
     */
    public static List<String> missing(Map<String, Set<Signal>> signals, Function<String, String> actionOf) {
        Map<String, String> out = new TreeMap<>();
        signals.forEach((id, s) -> {
            if (s == null || s.isEmpty() || !ItemTriggers.NONE.equals(actionOf.apply(id))) {
                return;
            }
            List<String> why = new ArrayList<>();
            for (Signal sig : EnumSet.copyOf(s)) {
                why.add(sig.words);
            }
            out.put(id, id + ": " + String.join(", ", why));
        });
        return List.copyOf(out.values());
    }

    /** The failure message: the items, and what to add for each. */
    public static String report(List<String> missing) {
        return missing.size() + " item(s) do something of their own on a right-click, but items/trigger-compat.json "
                + "gives them no action, so a Builder power would take that click: " + String.join("; ", missing)
                + ". Add each to the table under the action it does, with its redirect (the shape a power rides "
                + "instead), or under an action whose redirect is null when nothing can ride it.";
    }
}
