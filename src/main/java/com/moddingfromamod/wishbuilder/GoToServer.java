package com.moddingfromamod.wishbuilder;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;

/**
 * <b>Go somewhere's live half</b> (#401): what {@link BuilderGoTo} cannot know without a running server. An installed
 * mod's places, from the mod facts ({@code ModFactsStore}: each mod's structures and where its world generation can place
 * them) and the server's own dimensions; and his creatures, where each one is standing now (a creature made for him is
 * claimed as his, {@code PetBehaviours.OWNER}).
 */
public final class GoToServer {

    private GoToServer() {
    }

    private static volatile List<BuilderGoTo.Place> places;

    /** The places installed mods add; empty until the mod facts are read (the server has started). */
    public static List<BuilderGoTo.Place> places() {
        List<BuilderGoTo.Place> c = places;
        if (c != null) {
            return c;
        }
        MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null || !com.moddingfromamod.modfacts.ModFactsStore.ready()) {
            return List.of();
        }
        List<BuilderGoTo.Place> structures = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (var facts : com.moddingfromamod.modfacts.ModFactsStore.all().values()) {
            for (String st : facts.jar().structures()) {
                if (st.startsWith("minecraft:") || !seen.add(st)) {
                    continue;
                }
                List<String> where = com.moddingfromamod.modfacts.ModFactsStore.whereOf(st);
                if (where != null && !where.isEmpty()) {
                    structures.add(new BuilderGoTo.Place(BuilderGoTo.STRUCTURE + st, BuilderGoTo.readable(st), where.get(0)));
                }
            }
        }
        structures.sort(Comparator.comparing(BuilderGoTo.Place::label).thenComparing(BuilderGoTo.Place::id));
        List<BuilderGoTo.Place> dims = new ArrayList<>();
        for (ServerLevel level : server.getAllLevels()) {
            String id = level.dimension().identifier().toString();
            if (!id.startsWith("minecraft:")) {
                dims.add(new BuilderGoTo.Place(BuilderGoTo.DIM + id, BuilderGoTo.readable(id), id));
            }
        }
        dims.sort(Comparator.comparing(BuilderGoTo.Place::id));
        List<BuilderGoTo.Place> all = new ArrayList<>(structures);
        all.addAll(dims);
        places = List.copyOf(all);
        return places;
    }

    /** Forget the places (a new server, or a test that changed what is installed). */
    public static void forget() {
        places = null;
    }

    /** His creatures standing in a loaded part of any dimension now: {@code {creature:<uuid>, its name}}. */
    public static List<String[]> creaturesOf(MinecraftServer server, String owner) {
        List<String[]> out = new ArrayList<>();
        if (server == null || owner == null || owner.isBlank()) {
            return out;
        }
        for (ServerLevel level : server.getAllLevels()) {
            for (Entity e : level.getAllEntities()) {
                if (e instanceof Mob m && m.isAlive()
                        && owner.equals(m.getPersistentData().getStringOr(com.moddingfromamod.mob.PetBehaviours.OWNER, ""))) {
                    out.add(new String[] {BuilderGoTo.CREATURE + m.getStringUUID(), name(m)});
                }
            }
        }
        return out;
    }

    /** One of his creatures by its uuid, wherever it is loaded; null when it is not. */
    public static Mob creature(MinecraftServer server, String uuid) {
        if (server == null || uuid == null) {
            return null;
        }
        UUID u;
        try {
            u = UUID.fromString(uuid);
        } catch (IllegalArgumentException e) {
            return null;
        }
        for (ServerLevel level : server.getAllLevels()) {
            if (level.getEntity(u) instanceof Mob m && m.isAlive()) {
                return m;
            }
        }
        return null;
    }

    /** A creature's name as he knows it: its species' name, else the name it wears. */
    public static String name(Mob m) {
        var species = com.moddingfromamod.vanilla.DisplayRig.speciesOn(m);
        if (species != null && species.name() != null && !species.name().isBlank()) {
            return species.name();
        }
        return m.getName().getString();
    }
}
