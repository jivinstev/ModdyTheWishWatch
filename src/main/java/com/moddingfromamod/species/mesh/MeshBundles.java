package com.moddingfromamod.species.mesh;

import java.nio.file.Files;
import java.nio.file.Path;

import com.moddingfromamod.pack.BundlePolicy;

/**
 * <b>Java's rules for the detailed creatures' join bundles</b> (docs/MESH_CREATURES.md, "Join packs"). The policy itself
 * (stable closed bundles, one recent bundle, compaction only when nobody is on, offered only what this world uses) is
 * the shared {@link BundlePolicy}; this class says what is Java's: the numbers, and which meshes need the pack.
 *
 * <p>On Java a mesh is drawn two ways. J3 is its triangles as item models, which must be in a join pack; J4 is the same
 * mesh as map pixels, sent while the player plays, which needs no pack and loads at once. So the join bundles carry
 * only the meshes this world uses ({@link BundlePolicy#offered}); any other mesh that turns up is drawn as J4 until the
 * player's next join. A mesh with no J3 pieces is J4 only ({@link BundlePolicy.Need#RUNTIME}) and never bundled.
 */
public final class MeshBundles {

    /** Meshes in a closed bundle unless the server says otherwise ({@code -Dmoddingfromamod.meshBundle=N}). */
    public static final int DEFAULT_SIZE = 16;
    /**
     * Days a mesh stays in the join packs after it was last used in this world (made, or worn by a creature in a loaded
     * part of the world): {@code -Dmoddingfromamod.meshWindowDays=N}.
     */
    public static final int DEFAULT_WINDOW_DAYS = 30;
    /** The plan's file in {@code packs/}. */
    public static final String PLAN = "plan.txt";

    private MeshBundles() {
    }

    /** The rules the server runs with. */
    public static BundlePolicy.Rules rules() {
        return new BundlePolicy.Rules(intProp("moddingfromamod.meshBundle", DEFAULT_SIZE, 1),
                intProp("moddingfromamod.meshWindowDays", DEFAULT_WINDOW_DAYS, 0));
    }

    /** A bundle's folder name in {@code packs/}: named by its content, so the same meshes are the same pack. */
    public static String dirName(BundlePolicy.Bundle b) {
        return "bundle-" + b.key();
    }

    /** Java's answer for one stored mesh: J3 pieces need the pack; a mesh without them is J4 only, loaded at runtime. */
    public static BundlePolicy.Need need(Path meshDir) {
        return Files.isDirectory(meshDir.resolve("j3").resolve("assets").resolve("j3"))
                ? BundlePolicy.Need.PACK : BundlePolicy.Need.RUNTIME;
    }

    private static int intProp(String name, int dflt, int min) {
        try {
            return Math.max(min, Integer.parseInt(System.getProperty(name, "" + dflt).strip()));
        } catch (NumberFormatException e) {
            return dflt;
        }
    }
}
