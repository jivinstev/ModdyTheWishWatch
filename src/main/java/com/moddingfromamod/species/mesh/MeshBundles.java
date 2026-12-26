package com.moddingfromamod.species.mesh;

import java.util.ArrayList;
import java.util.List;

/**
 * <b>Which join-pack bundle each detailed creature's mesh rides in</b> (docs/MESH_CREATURES.md, "Performance → Join").
 * Pure, no Minecraft.
 *
 * <p>One mesh pack per world would grow with every mesh (~150 KB a creature) and change its hash with each new one, so
 * every join would download all of it again. Instead meshes go into BUNDLES of {@code size}, in the order they were made:
 * bundle {@code k} holds meshes {@code k*size .. k*size+size-1}. A bundle that is full never changes again, so a
 * returning player's client keeps it cached; a new mesh joins the last, open bundle, and only that bundle's content
 * (and hash) changes. Java takes several server packs at once, each pushed with its own UUID.
 */
public final class MeshBundles {

    /** Meshes in a bundle unless the server says otherwise ({@code -Dmoddingfromamod.meshBundle=N}). */
    public static final int DEFAULT_SIZE = 16;

    private MeshBundles() {
    }

    /** A bundle: its index (its pack's UUID is made from it), its meshes in order, and whether it is full. */
    public record Bundle(int index, List<String> meshes, boolean full) {
        public Bundle {
            meshes = List.copyOf(meshes);
        }
    }

    /** The bundles of {@code ordered} (meshes in the order they were made), {@code size} to a bundle. */
    public static List<Bundle> of(List<String> ordered, int size) {
        int n = Math.max(1, size);
        List<Bundle> out = new ArrayList<>();
        for (int i = 0; i < ordered.size(); i += n) {
            List<String> chunk = ordered.subList(i, Math.min(ordered.size(), i + n));
            out.add(new Bundle(i / n, chunk, chunk.size() == n));
        }
        return out;
    }

    /** The bundle size the server runs with. */
    public static int configuredSize() {
        try {
            return Math.max(1, Integer.parseInt(System.getProperty("moddingfromamod.meshBundle", "" + DEFAULT_SIZE)));
        } catch (NumberFormatException e) {
            return DEFAULT_SIZE;
        }
    }
}
