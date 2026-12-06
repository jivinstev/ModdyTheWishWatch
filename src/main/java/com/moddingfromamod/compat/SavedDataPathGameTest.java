package com.moddingfromamod.compat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.event.EventDirector;
import com.moddingfromamod.event.design.EventDesigns;
import com.moddingfromamod.rules.WorldRules;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.SharedConstants;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.SavedDataStorage;

/**
 * <b>A fresh 26.1.2 world writes the mod's saved data where 26.1 reads it, and reads it back.</b>
 *
 * <p>26.1 keeps a dimension's saved data under {@code dimensions/minecraft/<dimension>/data/} and keys each file by
 * an {@code Identifier}: {@code data/<namespace>/<path>.dat}. {@link SavedDataTypes} turns the 1.21 names
 * ({@code moddingfromamod_rules}) into {@code moddingfromamod:rules}. A world made on 26.1.2 must keep its world rules
 * and its events across a save, so each store is marked dirty, the overworld's storage saved, and each file read
 * back from the path 26.1 uses. A world UPGRADED from 1.21.x keeps its old files in the old folder, where 26.1 does
 * not look (known issue KI-42): {@link SavedDataTypes} reads such a file when a store has no 26.1 file yet, which the
 * second test proves with a probe store written the way 1.21.x wrote it.
 */
@GameTestHolder(ModdingFromAModMod.MODID)
public final class SavedDataPathGameTest {

    private SavedDataPathGameTest() {
    }

    @GameTest(template = "empty_test", batch = "savedDataPath")
    public static void aFreshWorldKeepsTheModsSavedDataAtThe261Path(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        Map<String, SavedData> stores = new LinkedHashMap<>();
        stores.put("rules", WorldRules.store(server));
        stores.put("events", EventDirector.store(server));
        stores.put("event_designs", EventDesigns.store(server));
        stores.values().forEach(SavedData::setDirty);
        SavedDataStorage storage = server.overworld().getDataStorage();
        storage.saveAndJoin();

        Path data = server.getWorldPath(LevelResource.ROOT).resolve("dimensions/minecraft/overworld/data")
                .resolve(ModdingFromAModMod.MODID);
        int version = SharedConstants.getCurrentVersion().dataVersion().version();
        for (String path : stores.keySet()) {
            Path file = data.resolve(path + ".dat");
            helper.assertTrue(Files.isRegularFile(file),
                    Component.literal("the " + path + " store was not written to " + file));
            CompoundTag tag;
            try {
                tag = storage.readTagFromDisk(file, null, version);
            } catch (java.io.IOException e) {
                throw new AssertionError("the " + path + " store at " + file + " does not read back: " + e, e);
            }
            helper.assertTrue(tag.contains("data"),
                    Component.literal("the " + path + " store read back without its data: " + tag));
        }
        helper.assertTrue(SavedDataTypes.identifier(ModdingFromAModMod.MODID + "_build_ground").toString()
                        .equals(ModdingFromAModMod.MODID + ":build_ground"),
                Component.literal("the build-ground journal's file is not moddingfromamod:build_ground"));
        helper.succeed();
    }

    /** A probe store, saved the way the mod's stores are: one int under "n". */
    static final class Probe extends SavedData {
        int n;

        static Probe load(CompoundTag tag, net.minecraft.core.HolderLookup.Provider lookup) {
            Probe p = new Probe();
            p.n = tag.getIntOr("n", -1);
            return p;
        }

        CompoundTag save(CompoundTag tag) {
            tag.putInt("n", n);
            return tag;
        }
    }

    @GameTest(template = "empty_test", batch = "savedDataPath")
    public static void aWorldMadeBefore261KeepsTheModsSavedData(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        // clock-id: ok a reused world keeps the store a run saved at the 26.1 path, so a counter alone repeats and reads it instead of the 1.21.x file
        String name = ModdingFromAModMod.MODID + "_legacy_probe_" + Long.toHexString(System.nanoTime());
        Path legacy = server.getWorldPath(LevelResource.ROOT).resolve("data").resolve(name + ".dat");
        CompoundTag inner = new CompoundTag();
        inner.putInt("n", 42);
        CompoundTag root = new CompoundTag();
        root.put("data", inner);
        root.putInt("DataVersion", 4440);
        try {
            Files.createDirectories(legacy.getParent());
            NbtIo.writeCompressed(root, legacy);
        } catch (java.io.IOException e) {
            throw new AssertionError("could not write the 1.21.x probe file " + legacy + ": " + e, e);
        }
        Probe probe = server.overworld().getDataStorage().computeIfAbsent(
                SavedDataTypes.of(name, Probe::new, Probe::load, (p, lookup) -> p.save(new CompoundTag())));
        helper.assertTrue(probe.n == 42,
                Component.literal("the 1.21.x file " + legacy + " was not read: the store holds n=" + probe.n));
        helper.assertTrue(probe.isDirty(),
                Component.literal("the store read from the 1.21.x file is not marked to be saved at the 26.1 path"));
        helper.succeed();
    }
}
