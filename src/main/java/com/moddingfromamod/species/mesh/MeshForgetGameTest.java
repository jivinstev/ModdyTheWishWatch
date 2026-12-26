package com.moddingfromamod.species.mesh;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.reference.CharacterLinks;
import com.moddingfromamod.reference.ReferenceResearcher;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.species.mesh.draw.J4MapFrames;
import com.moddingfromamod.species.mesh.draw.MeshFollow;
import com.moddingfromamod.testing.MockPlayerNetwork;
import com.moddingfromamod.testing.TestIds;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import com.moddingfromamod.vanilla.CarrierPool;
import com.moddingfromamod.vanilla.DisplayRig;
import com.moddingfromamod.vanilla.VanillaRigAnimator;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * <b>Gate B: forgetting a character never takes the mesh off a creature already standing</b> (docs/MESH_CREATURES.md,
 * "Reuse and forget"). A detailed creature of a named character stands in the world wearing its mesh; a player runs
 * the real {@code /moddy forget <name>}; everything kept about the character (its picture and the reuse link) is gone,
 * and the creature still wears its mesh, J4 form included, ticks later.
 *
 * <p>Its own batch: it points the reference cache (a static) at a folder of its own, and puts it back on every ending.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public class MeshForgetGameTest {

    private static final String SKELETON = "{\"parts\":["
            + "{\"name\":\"body\",\"part\":\"body\",\"colour\":\"#C04080\",\"pivot\":[0,8,0],\"from\":[-5,4,-6],\"to\":[5,12,6]},"
            + "{\"name\":\"head\",\"part\":\"head\",\"parent\":\"body\",\"colour\":\"#C04080\",\"pivot\":[0,12,-5],"
            + "\"from\":[-3,10,-10],\"to\":[3,16,-4]}]}";

    @GameTest(template = "empty_test", batch = "meshforget", timeoutTicks = 300)
    public static void aForgottenCharactersCreatureKeepsDrawing(GameTestHelper helper) throws Exception {
        String tag = TestIds.id("gtfg");
        String species = "gt_forget_" + tag;
        String mesh = "gtfg_" + tag;
        String character = "Forgetto " + tag;
        Path before = ReferenceResearcher.cacheRoot();
        Path cache = Files.createTempDirectory("meshforget");
        ReferenceResearcher.cacheDir(cache);
        ServerPlayer player = MockPlayerNetwork.inLevel(helper, "MeshForget");
        DisplayRig[] rig = new DisplayRig[1];
        MockPlayerNetwork.afterTest(helper, () -> {
            ReferenceResearcher.cacheDir(before);
            MeshFollow.forgetStored(species);
            if (rig[0] != null) {
                rig[0].base().discard();
            }
            MockPlayerNetwork.remove(player);
        });

        // the mesh, learned for the creature's species as the store learns it at start
        Path tmp = Files.createTempDirectory("meshforget-j4");
        JsonObject j4 = new JsonObject();
        JsonArray parts = new JsonArray();
        parts.add("body");
        parts.add("head");
        j4.add("parts", parts);
        JsonArray maps = new JsonArray();
        maps.add(Base64.getEncoder().encodeToString(new byte[128 * 128]));
        j4.add("maps", maps);
        JsonArray ids = new JsonArray();
        for (int i = 0; i < 64; i++) {
            ids.add(4 + i);
        }
        j4.add("ids", ids);
        j4.addProperty("ymid", 0.5);
        Files.writeString(tmp.resolve("j4.json"), j4.toString());
        J4MapFrames.load(mesh, tmp.resolve("j4.json"));
        JsonObject info = new JsonObject();
        info.add("parts", parts);
        JsonObject skeleton = JsonParser.parseString(SKELETON).getAsJsonObject();
        MeshFollow.learn(mesh, species, skeleton, info);
        // what a wish kept about the character: its picture and the link that lets the next wish reuse the mesh
        Path picture = tmp.resolve("picture.png");
        Files.write(picture, new byte[] {1, 2, 3});
        CharacterLinks.keepPicture(character, picture);
        Path store = tmp.resolve(MeshStore.DIR);
        CharacterLinks.recordMesh(character, store, mesh, species);

        List<CreatureSculpt.Part> bones = CreatureSculpt.parseParts(skeleton.getAsJsonArray("parts"));
        Vec3 at = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        rig[0] = DisplayRig.spawn(helper.getLevel(), at, 0f, bones, bones, 1.0, species,
                CarrierPool.movementOf(List.of(), bones, species));
        rig[0].base().setNoAi(true);
        VanillaRigAnimator.drive(rig[0], DisplayRig.rigSpace(bones, bones), Map.of());
        var carrier = rig[0].base().getUUID();
        String key = CharacterLinks.key(character);

        helper.startSequence()
                .thenWaitUntil(() -> helper.assertTrue(mesh.equals(MeshFollow.attachedMesh(carrier)),
                        Component.literal("the creature wears its mesh before the forget, got "
                                + MeshFollow.attachedMesh(carrier))))
                .thenExecute(() -> {
                    int r;
                    try {
                        r = helper.getLevel().getServer().getCommands().getDispatcher().execute(
                                "moddy forget " + character, player.createCommandSourceStack());
                    } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                        throw new AssertionError("/moddy forget did not parse: " + e.getMessage(), e);
                    }
                    helper.assertTrue(r == 1, Component.literal("/moddy forget answered " + r));
                })
                .thenExecuteAfter(40, () -> {
                    helper.assertTrue(CharacterLinks.read(key).isEmpty(),
                            Component.literal("the character's link is gone"));
                    helper.assertTrue(CharacterLinks.pictureFor(character).isEmpty()
                                    && !Files.exists(CharacterLinks.picturePath(character)),
                            Component.literal("its kept picture is deleted"));
                    helper.assertTrue(CharacterLinks.meshFor(character, store).isEmpty(),
                            Component.literal("the next wish for it would make a new mesh"));
                    helper.assertTrue(mesh.equals(MeshFollow.attachedMesh(carrier)),
                            Component.literal("the creature already standing still wears its mesh after the forget, "
                                    + "got " + MeshFollow.attachedMesh(carrier)));
                    helper.assertTrue(mesh.equals(MeshFollow.storedMeshOf(species)),
                            Component.literal("its species still attaches the mesh (a new creature of it, a reload)"));
                    helper.assertTrue(J4MapFrames.attached(carrier),
                            Component.literal("its J4 form is still made, for players without the J3 pack"));
                })
                .thenSucceed();
    }
}
