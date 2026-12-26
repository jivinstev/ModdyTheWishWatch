package com.moddingfromamod.species.mesh.draw;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Gate A: which form of a detailed creature each player is shown (docs/MESH_CREATURES.md, plan A1/A5). The packs a
 * player was pushed AT JOIN decide J3 against J4; a Bedrock player is shown neither; a save's stale parts are dropped.
 */
class MeshFormsTest {

    private static final Set<String> NONE = Set.of();

    @Test
    void theJoinPacksRecordExactlyTheirMeshes() {
        // the shader pack carries none, each bundle its own: the player holds their union, and nothing else
        Set<String> held = MeshForms.heldAtJoin("", "Alex", List.of(NONE, Set.of("badger", "dk"), Set.of("fox")),
                null, Set.of("catalogue_only"));
        assertEquals(Set.of("badger", "dk", "fox"), held);
    }

    @Test
    void theStorePacksWinOverTheSingleMeshPack() {
        assertEquals(Set.of("fox"), MeshForms.heldAtJoin("", "Alex", List.of(Set.of("fox")), Set.of("old"), NONE));
        assertEquals(Set.of("old"), MeshForms.heldAtJoin("", "Alex", List.of(), Set.of("old"), NONE),
                "with no store packs, the single mesh pack's meshes");
        assertEquals(NONE, MeshForms.heldAtJoin("", "Alex", List.of(), null, Set.of("cat")),
                "no pack at all: nothing held");
    }

    @Test
    void theFilmSwitchShowsJ3OnlyToTheNamedPlayers() {
        String forced = "PlayerJ3,Other";
        assertEquals(Set.of("cat", "fox"), MeshForms.heldAtJoin(forced, "PlayerJ3", List.of(Set.of("fox")), null,
                Set.of("cat")), "a named player: the catalogue and the packs");
        assertEquals(NONE, MeshForms.heldAtJoin(forced, "PlayerJ4", List.of(Set.of("fox")), null, Set.of("cat")),
                "anyone else holds nothing, though the packs are pushed to him too");
        assertEquals(NONE, MeshForms.heldAtJoin(forced, "PlayerJ4", List.of(), Set.of("old"), Set.of("cat")));
    }

    @Test
    void whatTheJoinRecordedDecidesJ3OrJ4() {
        Set<String> held = Set.of("badger");
        assertTrue(MeshForms.j3(false, null, true, false, true, held, "badger"), "in his packs: J3");
        assertFalse(MeshForms.j3(false, null, true, false, true, held, "fox"), "made after he joined: not J3");
        assertTrue(MeshForms.j4(false, MeshForms.j3(false, null, true, false, true, held, "fox")), "…so J4");
        assertFalse(MeshForms.j4(false, MeshForms.j3(false, null, true, false, true, held, "badger")),
                "and never both forms at once");
    }

    @Test
    void aBedrockPlayerIsShownNeitherForm() {
        boolean j3 = MeshForms.j3(true, Set.of("badger"), true, false, true, Set.of("badger"), "badger");
        assertFalse(j3, "no shader pack on Bedrock, even with the mesh held");
        assertFalse(MeshForms.j4(true, j3), "and no J4 frames (drawn as brown frames on the ground)");
    }

    @Test
    void aTestsStandInPacksOverrideTheJoinRecord() {
        assertTrue(MeshForms.j3(false, Set.of("fox"), true, false, true, NONE, "fox"));
        assertFalse(MeshForms.j3(false, NONE, true, false, false, Set.of("fox"), "fox"));
    }

    @Test
    void withNoMeshPackPushedTheDevRuleApplies() {
        // a dev client or a film installs its own pack: J4 when it is on and the mesh has maps, else J3 (2026-12-22, a
        // film's mesh was sent to no one before this rule)
        assertFalse(MeshForms.j3(false, null, false, false, true, NONE, "fox"));
        assertTrue(MeshForms.j3(false, null, false, false, false, NONE, "fox"));
        assertFalse(MeshForms.j3(false, null, false, true, false, NONE, "fox"),
                "the film switch set: only what the join recorded");
    }

    @Test
    void aPartsFormIsItsFirstMeshTag() {
        assertEquals(new MeshForms.Tagged(true, "badger"), MeshForms.tagged(List.of("j3", "j3m:badger")));
        assertEquals(new MeshForms.Tagged(false, "fox"), MeshForms.tagged(List.of("j4", "j4m:fox")));
        assertNull(MeshForms.tagged(List.of("j3", "j4", "wishmob_x")), "no mesh tag: any entity, sent to all");
        LinkedHashSet<String> both = new LinkedHashSet<>(List.of("j4m:a", "j3m:b"));
        assertEquals(new MeshForms.Tagged(false, "a"), MeshForms.tagged(both), "the first one decides");
    }

    @Test
    void aSavesMeshPartsAreStaleButNothingElse() {
        assertTrue(MeshForms.staleFromSave(Set.of("j3", "j3m:badger")), "a J3 part display");
        assertTrue(MeshForms.staleFromSave(Set.of("j4", "j4m:badger")), "a J4 item frame");
        assertTrue(MeshForms.staleFromSave(Set.of("rig_hand")), "a held item");
        assertFalse(MeshForms.staleFromSave(Set.of("j3unsent", "wishmob_badger")),
                "the creature's own boxes and carrier come back from the save");
        assertFalse(MeshForms.staleFromSave(Set.of()));
    }
}
