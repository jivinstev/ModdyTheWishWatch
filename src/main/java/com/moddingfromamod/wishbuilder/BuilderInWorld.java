package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import com.google.gson.JsonObject;

/**
 * <b>Change a creature that is already in the world</b> (#452): a game mob near him, picked on the Builder's
 * "A creature near me" page or named in his words ("make that golem fight the zombies"), told to guard him, follow him,
 * stay, be friendly, or fight something. The spec is a creature make whose {@code from} is {@code nearby:<kind>} with the
 * creature's own id in {@link #UUID}; its lowering is ONE {@code modify_mob} on exactly that creature
 * ({@code @uuid:<id>}), the same tool and fields a new game mob's "How it acts" and "Fights…" lower to. Nothing is
 * kept: like a trip, a change of somebody's creature is not a thing on his shelf.
 *
 * <p>Pure: {@code BuilderInWorldTest}.
 */
public final class BuilderInWorld {

    private BuilderInWorld() {
    }

    /** The creature's own id (a uuid), filled in where he is: the Builder at Make, the Apprentice when it reads him. */
    public static final String UUID = "uuid";

    /** The "A creature near me" tile on a creature's "Pick a body" page: a page control, never a make. */
    public static final String TILE_ID = "place:change_creature";
    public static final String TILE_LABEL = "A creature near me";
    public static final String TILE_LINE = "Change one that is already here";
    /** The page that picks the creature, and the page that picks what it does. */
    public static final String WHO_TITLE = "Which creature?";
    public static final String HOW_TITLE = "What should it do?";
    /** A tile on the "What should it do?" page is an act ({@code act:guard}) or the "Fights…" move. */
    public static final String ACT_PREFIX = "act:";

    /** Is {@code spec} a change of a creature already in the world? */
    public static boolean is(BuilderSpec spec) {
        return spec != null && (spec.kind() == BuilderSpec.Kind.CREATURE) && BuilderGoTo.nearby(spec.from()) != null;
    }

    /** The {@code modify_mob} target: the creature by its id, else (a walk with no world) the nearest of its kind. */
    static String target(BuilderSpec spec) {
        String id = spec.opt(UUID);
        if (!id.isEmpty()) {
            return com.moddingfromamod.agent.tools.ModifyMobTool.UUID_HANDLE + id;
        }
        String kind = BuilderGoTo.nearby(spec.from());
        return kind == null || kind.equals("*") ? "@nearest" : kind;
    }

    /** The one {@code modify_mob} call; throws when it says nothing to do. */
    static JsonObject args(BuilderSpec spec) {
        JsonObject m = new JsonObject();
        m.addProperty("scope", "one");
        m.addProperty("target", target(spec));
        if (!BuilderLowering.actsArgs(m, spec)) {
            throw new IllegalArgumentException("pick what the creature should do: guard you, fight, be friendly, "
                    + "follow you or stay");
        }
        return m;
    }

    /** "the wolf", "the iron golem", "Goliath": what he hears it called. */
    static String called(BuilderSpec spec) {
        if (!spec.name().isEmpty()) {
            return spec.name();
        }
        String kind = BuilderGoTo.nearby(spec.from());
        if (kind == null || kind.equals("*")) {
            return "the creature";
        }
        return "the " + BuilderGoTo.readable(kind).toLowerCase(Locale.ROOT);
    }

    /** What it was told to do, as he says it: "guard you", "fight zombies", "follow you". */
    static String does(BuilderSpec spec) {
        List<String> out = new ArrayList<>();
        switch (spec.opt(BuilderActs.SLOT)) {
            case BuilderActs.GUARD -> out.add("guard you");
            case "friendly" -> out.add("be friendly");
            case "pet" -> out.add("follow you");
            case "stays" -> out.add("stay put");
            default -> {
            }
        }
        if (spec.powers().contains(BuilderFights.ABILITY)) {
            String foe = spec.opt(BuilderFights.OPT);
            out.add("fight " + (foe.isEmpty() || foe.equals(BuilderFights.MONSTERS) ? "monsters"
                    : com.moddingfromamod.datapack.FightFoes.wordsFor(BuilderFights.param(foe))));
        }
        return out.isEmpty() ? "change" : String.join(" and ", out);
    }

    /** "Telling the wolf to guard you..." */
    static String making(BuilderSpec spec) {
        return "Telling " + called(spec) + " to " + does(spec) + "...";
    }

    /** "The wolf will guard you now!" */
    static String ready(BuilderSpec spec) {
        String who = called(spec);
        return Character.toUpperCase(who.charAt(0)) + who.substring(1) + " will " + does(spec) + " now!";
    }

    /** "The wolf couldn't be changed this time." */
    static String failed(BuilderSpec spec) {
        String who = called(spec);
        return Character.toUpperCase(who.charAt(0)) + who.substring(1) + " couldn't be changed this time.";
    }

    /** The plan's one step: "tell the wolf to guard him". */
    static String step(BuilderSpec spec) {
        return "tell " + called(spec) + " to " + does(spec).replace("you", "him");
    }
}
