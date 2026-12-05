package com.moddingfromamod.compat;

/**
 * <b>Where 1.21.x kept the mod's saved data</b>, so a world opened on 26.1 finds it (known issue KI-42).
 *
 * <p>26.1 moved every dimension's saved data to {@code dimensions/<namespace>/<path>/data/} and names a file by its
 * {@code Identifier} ({@code moddingfromamod/rules.dat}). 1.21.x kept the overworld's in {@code data/}, the nether's in
 * {@code DIM-1/data/}, the end's in {@code DIM1/data/} and any other dimension's in
 * {@code dimensions/<namespace>/<path>/data/}, as {@code moddingfromamod_rules.dat}. Mojang's world upgrade moves only
 * vanilla's own files, so the mod reads its old file itself. Pure: no Minecraft.
 */
public final class LegacySavedDataPath {

    private LegacySavedDataPath() {
    }

    /** The 1.21.x data folder of a dimension, relative to the world's root, with {@code /} separators. */
    public static String folder(String dimensionNamespace, String dimensionPath) {
        if ("minecraft".equals(dimensionNamespace)) {
            switch (dimensionPath) {
                case "overworld":
                    return "data";
                case "the_nether":
                    return "DIM-1/data";
                case "the_end":
                    return "DIM1/data";
                default:
                    break;
            }
        }
        return "dimensions/" + dimensionNamespace + "/" + dimensionPath + "/data";
    }

    /** The 1.21.x file of a store, relative to the world's root: its folder plus {@code <name>.dat}. */
    public static String file(String dimensionNamespace, String dimensionPath, String name) {
        return folder(dimensionNamespace, dimensionPath) + "/" + name + ".dat";
    }
}
