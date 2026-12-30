package com.moddingfromamod.species.mesh.draw;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * <b>Which form of a detailed creature a player is shown, as pure rules</b> (no Minecraft; {@link MeshAudience} applies
 * them to real players). Gate A: {@code MeshFormsTest}.
 *
 * <p>J3 (the mesh as item models) needs the mesh's model in the player's resource pack, and a pack is pushed only at
 * join; so the packs a player was pushed AT JOIN decide: a mesh they carry is J3 for that player, any other is J4 (map
 * pixels, no pack) until their next join. A Bedrock player is shown neither (he gets a skin).
 */
public final class MeshForms {
    private MeshForms() {
    }

    /**
     * The meshes a player holds as J3 from the moment he joins: those in the packs pushed to him.
     *
     * @param forcedList {@code -Dmoddingfromamod.j3players} (a film's switch): when set, only the players it names are
     *                   shown J3, and each of them every mesh in the catalogue too; blank: unset
     * @param name       the joining player's name
     * @param pushMeshes the meshes each store pack carries (the shader pack's set is empty); empty: no store packs
     * @param packMeshes the meshes the older single mesh pack carries, used only when there are no store packs; null:
     *                   no such pack
     * @param catalogue  the dev catalogue's meshes ({@code MeshFollow.catalogueIds})
     */
    public static Set<String> heldAtJoin(String forcedList, String name, List<Set<String>> pushMeshes,
                                         Set<String> packMeshes, Set<String> catalogue) {
        Set<String> held = new HashSet<>();
        boolean forced = !forcedList.isBlank();
        boolean named = forced && List.of(forcedList.split(",")).contains(name);
        if (named) {
            held.addAll(catalogue);
        }
        if (!pushMeshes.isEmpty()) {
            for (Set<String> m : pushMeshes) {
                if (!forced || named) {
                    held.addAll(m);
                }
            }
        } else if (packMeshes != null) {
            if (!forced || named) {
                held.addAll(packMeshes);
            }
        }
        return held;
    }

    /**
     * True if a player is shown mesh {@code id} as J3.
     *
     * @param bedrock        a Bedrock player (no shader pack: never J3)
     * @param testHeld       a test's stand-in for his join packs, or null
     * @param packsPublished true when the server pushes mesh packs at join (store bundles or the single mesh pack)
     * @param forced         {@code -Dmoddingfromamod.j3players} is set
     * @param j4Available    J4 is switched on and this mesh has J4 maps
     * @param held           the meshes his join packs carried ({@link #heldAtJoin})
     */
    public static boolean j3(boolean bedrock, Set<String> testHeld, boolean packsPublished, boolean forced,
                             boolean j4Available, Set<String> held, String id) {
        if (bedrock) {
            return false;   // no shader pack there (see j4)
        }
        if (testHeld != null) {
            return testHeld.contains(id);
        }
        if (!packsPublished && !forced) {
            // no mesh pack is pushed here (a dev client or a film, whose pack is installed by the test): the dev
            // own rule, J4 when it is switched on, else J3 (found 2026-12-22: a film's mesh was sent to no one)
            return !j4Available;
        }
        return held.contains(id);
    }

    /** True if a player is shown mesh {@code id} as J4: a Java player who is not shown it as J3. */
    public static boolean j4(boolean bedrock, boolean j3) {
        return !bedrock && !j3;
    }

    /** A part's form ({@code j3} true: a J3 display; false: a J4 frame) and its mesh. */
    public record Tagged(boolean j3, String mesh) {
    }

    /** The first {@code j3m:<mesh>} or {@code j4m:<mesh>} tag in {@code tags}' order, or null for any other entity. */
    public static Tagged tagged(Iterable<String> tags) {
        for (String t : tags) {
            if (t.startsWith("j3m:")) {
                return new Tagged(true, t.substring(4));
            }
            if (t.startsWith("j4m:")) {
                return new Tagged(false, t.substring(4));
            }
        }
        return null;
    }

    /**
     * True if an entity with {@code tags}, loaded from a save, is a stale part to drop: a J3 display, a J4 frame or a
     * held item, all rebuilt from the creature whenever its mesh is attached.
     */
    public static boolean staleFromSave(Set<String> tags) {
        return tags.contains("j3") || tags.contains("j4") || tags.contains("rig_hand");
    }
}
