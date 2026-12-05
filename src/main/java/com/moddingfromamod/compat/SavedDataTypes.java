package com.moddingfromamod.compat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.function.BiFunction;
import java.util.function.Supplier;

import com.mojang.logging.LogUtils;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.level.storage.LevelResource;
import org.slf4j.Logger;

/**
 * <b>A world-saved store</b>. 1.21.5 replaced {@code SavedData.Factory(new, load, fixer)} plus a
 * file name with one {@code SavedDataType(id, new, codec, fixer)}; a store is written by a Codec rather
 * than an overridden {@code save}. This builds that Codec from the store's existing
 * {@code load(tag, lookup)} / {@code save(tag, lookup)}, so the file on disk keeps the same bytes.
 *
 * <p><b>The file moved at 26.1</b> (known issue KI-42): when a store has no 26.1 file yet, the 1.21.x file of the same
 * dimension ({@link LegacySavedDataPath}) is read with the store's own {@code load}, marked dirty so it is written at the
 * new path on the next save, and logged; the old file is left where it was. Mojang's world upgrade moves only vanilla's
 * files, so without this a world made before 26.1 would start its rules, events, event designs and build-ground journal
 * empty.
 */
public final class SavedDataTypes {

    private static final Logger LOGGER = LogUtils.getLogger();

    private SavedDataTypes() {
    }

    public static <T extends SavedData> SavedDataType<T> of(String id, Supplier<T> fresh,
            BiFunction<CompoundTag, HolderLookup.Provider, T> load,
            BiFunction<T, HolderLookup.Provider, CompoundTag> save) {
        return new SavedDataType<T>(identifier(id), level -> freshOrLegacy(level, id, fresh, load), ctx -> {
            HolderLookup.Provider lookup = java.util.Objects.requireNonNull(ctx).registryAccess();
            return CompoundTag.CODEC.xmap(tag -> load.apply(tag, lookup), t -> save.apply(t, lookup));
        }, null);
    }

    /** A store with no 26.1 file: the one a 1.21.x world saved under the old name, or a fresh one. */
    private static <T extends SavedData> T freshOrLegacy(ServerLevel level, String id, Supplier<T> fresh,
            BiFunction<CompoundTag, HolderLookup.Provider, T> load) {
        if (level == null || level.getServer() == null) {
            return fresh.get();
        }
        Identifier dim = level.dimension().identifier();
        Path legacy = level.getServer().getWorldPath(LevelResource.ROOT)
                .resolve(LegacySavedDataPath.file(dim.getNamespace(), dim.getPath(), id));
        if (!Files.isRegularFile(legacy)) {
            return fresh.get();
        }
        try {
            CompoundTag root = NbtIo.readCompressed(legacy, NbtAccounter.unlimitedHeap());
            T data = load.apply(root.getCompoundOrEmpty("data"), level.registryAccess());
            data.setDirty();
            LOGGER.info("[saved-data] read {} from a world made before 26.1; it is saved as {} from now on", legacy,
                    identifier(id));
            return data;
        } catch (IOException | RuntimeException e) {
            LOGGER.error("[saved-data] could not read {} from a world made before 26.1; it starts empty", legacy, e);
            return fresh.get();
        }
    }

    /**
     * 26.1 keys saved data by an {@code Identifier} and keeps it at {@code data/<namespace>/<path>.dat}: the
     * {@code moddingfromamod_x} file names of 1.21 become {@code moddingfromamod:x}.
     */
    static net.minecraft.resources.Identifier identifier(String id) {
        String prefix = com.moddingfromamod.ModdingFromAModMod.MODID + "_";
        return id.startsWith(prefix)
                ? net.minecraft.resources.Identifier.fromNamespaceAndPath(com.moddingfromamod.ModdingFromAModMod.MODID,
                        id.substring(prefix.length()))
                : net.minecraft.resources.Identifier.fromNamespaceAndPath(com.moddingfromamod.ModdingFromAModMod.MODID, id);
    }
}
