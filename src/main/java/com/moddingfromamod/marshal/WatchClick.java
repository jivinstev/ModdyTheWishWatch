package com.moddingfromamod.marshal;

/**
 * <b>Which thing a press on a watch tile does</b> (the old chest, {@code watch.textFirst=off}). Minecraft-free, so
 * the rule is a unit test rather than a click.
 *
 * <p>Until #203 step 4 (2026-12-04) pressing one of his things opened its own page of actions; every action on it
 * now has a home of its own (using its wish in his Wish Bag makes another, a wished change changes it, "take me to
 * my …" goes to it, the bag's bin and {@code /moddy hide} hide it), so the page is gone and
 * <b>pressing one of his things makes it again</b>, as using its wish does.
 *
 * <ul>
 *   <li><b>One of his things</b> (a creation): make it again, either button.</li>
 *   <li>Everything else, a ✨ button included: what its cell says, either button.</li>
 * </ul>
 */
public final class WatchClick {

    /** What a click resolves to. */
    public enum Press {
        /** Do the cell's own action ({@link WatchPanel.Cell#action()}), as every press did before. */
        AS_CELL,
        /** Make one of his things again, as using its wish does. */
        AGAIN
    }

    private WatchClick() {
    }

    /**
     * @param secondary true for a right-click ({@code PICKUP} with {@code button == 1})
     */
    public static Press decide(WatchPanel.Family family, WatchPanel.Action action, boolean secondary,
                               boolean canRemake) {
        if (family == WatchPanel.Family.CREATION && action == WatchPanel.Action.CARD) {
            return Press.AGAIN;
        }
        return Press.AS_CELL;
    }

    /** {@link #decide} for a cell. */
    public static Press decide(WatchPanel.Cell cell, boolean secondary) {
        return decide(cell.family(), cell.action(), secondary, cell.canRemake());
    }

    /**
     * What a watch press names in the action log (step 1): an id, never words. A recipe press logs its recipe
     * id; a thing, a happening, a page turn or a go logs its own id or number. A preset's text and a help wish's
     * pre-filled words are not logged: the recipe id names the first, and the second is ours.
     */
    public static String logged(WatchPanel.Cell cell) {
        if (!cell.recipeId().isBlank()) {
            return cell.recipeId();
        }
        return switch (cell.action()) {
            case WISH, HELP_WISH, COMPOSE -> "";
            default -> cell.arg();
        };
    }

    /** Is this click a right-click? A stock client's PICKUP carries the button: 0 left, 1 right. */
    public static boolean secondary(boolean pickup, int button) {
        return pickup && button == 1;
    }

    /** A creation's last tooltip line: what a press does, in words true on every edition. */
    public static String creationHint(boolean canRemake) {
        return canRemake ? "Press to make another one" : "Press to find your wishes in your Wish Bag";
    }

    /** A ✨ button's last tooltip line. */
    public static String presetHint(boolean all) {
        return all ? "Press to wish for ALL of it again!" : "Press to wish for this!";
    }
}
