package com.moddingfromamod.wish;

import java.util.Locale;

/**
 * <b>A world rule as an on/off wish</b> (#203 step 4), the Minecraft-free half: a rule he made is a lamp in his Wish
 * Bag, one of it and never spent, and using it switches the rule off and on. Its recipe, its name and its picture,
 * lit or dark, are worked out here; {@link RuleSwitch} carries them out.
 */
public final class RuleSwitchPlan {

    private RuleSwitchPlan() {
    }

    /** A rule lamp's recipe is this and the rule's name. Nothing else spells a recipe so. */
    public static final String PREFIX = "rule:";
    /** The two pictures, from the icon library: our own lamp, lit and dark. */
    public static final String ICON_ON = "rule_on";
    public static final String ICON_OFF = "rule_off";

    /** Is this recipe a rule's lamp? */
    public static boolean is(String recipe) {
        return recipe != null && recipe.startsWith(PREFIX) && recipe.length() > PREFIX.length();
    }

    /**
     * Is this recipe any on/off lamp: a rule's, or a power's ({@link PowerSwitchPlan})? A lamp is one, never spent,
     * never thrown or replayed, and stays its maker's: every place that keeps a wish from doing those asks this.
     */
    public static boolean isLamp(String recipe) {
        return is(recipe) || PowerSwitchPlan.is(recipe);
    }

    /** The lamp's recipe for this rule. */
    public static String recipe(String rule) {
        return PREFIX + rule;
    }

    /** The rule a lamp switches, or null when the recipe is not a lamp's. */
    public static String ruleOf(String recipe) {
        return is(recipe) ? recipe.substring(PREFIX.length()) : null;
    }

    /** The picture for a lamp in this state. */
    public static String icon(boolean on) {
        return on ? ICON_ON : ICON_OFF;
    }

    /** "cookie_cloud" → "Cookie cloud": the rule's name as he reads it. */
    public static String title(String rule) {
        String t = rule == null ? "" : rule.replaceAll("[_\\-]+", " ").strip();
        if (t.isEmpty()) {
            return "Your rule";
        }
        return t.substring(0, 1).toUpperCase(Locale.ROOT) + t.substring(1);
    }

    /**
     * The lamp's name: "💡 Rule: Cookie cloud (on)", so a bag of lamps says which is a rule and which rule it is.
     * {@code label} is the words he reads (a Builder make's), or the rule's name.
     */
    public static String name(String label, boolean on) {
        return lampName("Rule", title(label), on);
    }

    /** "💡 Rule: Cookie cloud (on)": what every lamp is called, a rule's or a power's. */
    static String lampName(String what, String title, boolean on) {
        return "💡 " + what + ": " + title + (on ? " (on)" : " (off)");
    }

    /** What Moddy says when he switches it. */
    public static String switched(String rule, boolean on) {
        return on ? "💡 " + title(rule) + " is on again." : "💡 " + title(rule) + " is off. Use it again to switch it back on.";
    }

    /** Said when the rule was taken out of the world since the lamp was made. */
    public static final String GONE = "💡 That rule is not in this world any more, so the lamp has nothing to switch.";
    /** Said when somebody else's lamp is used. */
    public static final String NOT_YOURS = "💡 Only the player who wished for this rule can switch it.";

    /** Said when it goes in the bin: the rule is switched off, not deleted. */
    public static String binned(String rule) {
        return "💡 " + title(rule) + " is off, and gone from your Wish Bag. Wish for it again any time and it comes back.";
    }

    /** Said when a new rule's lamp goes in his bag. */
    public static String pinned(String rule) {
        return "🎒 " + title(rule) + " is on, and its lamp is in your Wish Bag: use it to switch the rule off and on.";
    }
}
