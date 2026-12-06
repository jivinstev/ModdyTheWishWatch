package com.moddingfromamod.modfacts;

import java.util.List;
import java.util.Locale;

/**
 * May a wish run this command that an installed mod added? Deterministic, from the command's own shape: no model.
 *
 * <p>Rule: a path that needs permission level 3 or 4 (server administration) is denied. Otherwise it is denied when one
 * of its literal words (never an argument's name) contains a server-management or development term; otherwise allowed.
 * Measured against hand labels of 146 command paths from seven mods: 143 agree. This is only
 * for a root {@code CommandGuard} has no row for; a row always wins, and a world's rules can still take a command away.
 */
public final class ModCommandTiers {

    public enum Tier { ALLOW, DENY }

    /** Words that mark a command as running the server, its settings or a developer's tooling, not the game. */
    static final List<String> TERMS = List.of("config", "reload", "refresh", "chunk", "forceload", "debug", "shader",
            "registry", "memory", "edit", "clearhistory", "global", "test", "interval", "exit", "get_active",
            "get_current");

    /** The tier of a path such as {@code /witherstormmod phase set <witherstorm:entity> <phase:double(0.0)>}. */
    public static Tier tier(String path, int level) {
        return why(path, level) == null ? Tier.ALLOW : Tier.DENY;
    }

    /** Why the path is denied, in a line for the agent, or null when a wish may run it. */
    public static String why(String path, int level) {
        if (level >= 3 || level < 0) {
            return level < 0 ? "it cannot be run from the console" : "it needs server-admin permission (level " + level + ")";
        }
        for (String w : path.trim().split("\\s+")) {
            if (w.startsWith("<")) {
                continue;
            }
            String word = w.replace("/", "").toLowerCase(Locale.ROOT);
            for (String t : TERMS) {
                if (word.contains(t)) {
                    return "it manages the server or the mod's settings ('" + w.replace("/", "") + "'), not the game";
                }
            }
        }
        return null;
    }

    private ModCommandTiers() {
    }
}
