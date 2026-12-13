package com.moddingfromamod.wish;

import java.util.Locale;

import com.moddingfromamod.player.PlayerPowers;

/**
 * <b>A power on himself as an on/off wish</b>, the Minecraft-free half. A power he was given forever ("I don't take
 * fall damage", "make me giant": {@code modify_player}) is a lamp in his Wish Bag, as a rule is ({@link RuleSwitchPlan}):
 * one of it, never spent, and using it takes the power away and gives it back. Its recipe, its name and what it shares
 * with other powers are worked out here; {@link PowerSwitch} carries them out.
 */
public final class PowerSwitchPlan {

    private PowerSwitchPlan() {
    }

    /** A power lamp's recipe is this and the power's id. Nothing else spells a recipe so. */
    public static final String PREFIX = "power:";

    /** Is this recipe a power's lamp? */
    public static boolean is(String recipe) {
        return recipe != null && recipe.startsWith(PREFIX) && recipe.length() > PREFIX.length();
    }

    /** The lamp's recipe for this power. */
    public static String recipe(String power) {
        return PREFIX + power;
    }

    /** The power a lamp switches, or null when the recipe is not a power lamp's. */
    public static String powerOf(String recipe) {
        return is(recipe) ? recipe.substring(PREFIX.length()) : null;
    }

    /**
     * Does giving this power forever put a lamp in his bag? Every power but a reset: "back to your own size" takes a
     * size away, so there is nothing for it to switch.
     */
    public static boolean hasLamp(PlayerPowers.Spec spec) {
        return spec != null && !(spec.scale() != null && spec.scale() == 1.0);
    }

    /**
     * Do these two powers set the same thing, so that one on means the other is not? Two sizes (giant and tiny), or
     * two powers on one attribute (no fall damage and heavy falls). A power never conflicts with itself.
     */
    public static boolean conflicts(PlayerPowers.Spec a, PlayerPowers.Spec b) {
        if (a == null || b == null || a.id().equals(b.id())) {
            return false;
        }
        if (a.scale() != null && b.scale() != null) {
            return true;
        }
        for (PlayerPowers.Stat s : a.stats()) {
            for (PlayerPowers.Stat t : b.stats()) {
                if (s.kind() == t.kind()) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The power as he reads it: "No fall damage", and "Super jump" when he asked for it stronger. A power with no
     * strength to it (a stat, never-die) is never "super".
     */
    public static String title(PlayerPowers.Spec spec, PlayerPowers.Level level) {
        String t = RuleSwitchPlan.title(spec == null ? "" : spec.id());
        boolean graded = spec != null && (spec.scale() != null || !spec.buffs().isEmpty());
        if (!graded || level == null || level == PlayerPowers.Level.NORMAL) {
            return t;
        }
        String l = level.name().toLowerCase(Locale.ROOT);
        return l.substring(0, 1).toUpperCase(Locale.ROOT) + l.substring(1) + " " + t.toLowerCase(Locale.ROOT);
    }

    /** The lamp's name: "💡 Power: No fall damage (on)". */
    public static String name(PlayerPowers.Spec spec, PlayerPowers.Level level, boolean on) {
        return RuleSwitchPlan.lampName("Power", title(spec, level), on);
    }

    /** What Moddy says when he switches it. */
    public static String switched(String title, boolean on) {
        return on ? "💡 " + title + " is on again." : "💡 " + title + " is off. Use it again to switch it back on.";
    }

    /** Said when it goes in the bin: the power is taken away, and wishing for it gives it back. */
    public static String binned(String title) {
        return "💡 " + title + " is off, and gone from your Wish Bag. Wish for it again any time and it comes back.";
    }

    /** Said when a new power's lamp goes in his bag. */
    public static String pinned(String title) {
        return "🎒 " + title + " is on, and its lamp is in your Wish Bag: use it to switch it off and on.";
    }

    /** Said when the lamp names a power this Moddy does not have any more. */
    public static final String GONE = "💡 Moddy doesn't know that power any more, so the lamp has nothing to switch.";
    /** Said when somebody else's lamp is used. */
    public static final String NOT_YOURS = "💡 Only the player who wished for this power can switch it.";
}
