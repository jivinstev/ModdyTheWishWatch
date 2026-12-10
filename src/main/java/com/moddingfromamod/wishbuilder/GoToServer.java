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

    /** How far from him "Creatures near me" looks (#446): about the distance he can see. */
    public static final double NEARBY_REACH = 128;

    /**
     * #446: the kinds of creature near him now, in his level, within {@link #NEARBY_REACH}, nearest first, each once:
     * {@code {nearby:<kind>, its name}}. A kind is its type ({@code minecraft:ghast}, another mod's by its own id), or a
     * wished creature's species ({@code wishmob:spikor}); its name is the game's for it (another mod's own words).
     */
    public static List<String[]> nearbyKinds(net.minecraft.server.level.ServerPlayer p) {
        List<String[]> out = new ArrayList<>();
        if (p == null) {
            return out;
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (var e : com.moddingfromamod.place.PlaceFinder.creaturesNear(p, NEARBY_REACH)) {
            String kind = com.moddingfromamod.mob.Creatures.kindId(e);
            if (kind != null && seen.add(kind)) {
                out.add(new String[] {BuilderGoTo.NEARBY + kind, kindName(e)});
            }
        }
        return out;
    }

    /** #446: the nearest creature of {@code kind} near him ({@link #nearbyKinds}' kinds); null when none is. */
    public static net.minecraft.world.entity.LivingEntity nearestOfKind(net.minecraft.server.level.ServerPlayer p,
                                                                        String kind) {
        if (p == null || kind == null) {
            return null;
        }
        for (var e : com.moddingfromamod.place.PlaceFinder.creaturesNear(p, NEARBY_REACH)) {
            if (kind.equals(com.moddingfromamod.mob.Creatures.kindId(e))) {
                return e;
            }
        }
        return null;
    }

    /** A kind's name as the game says it ("Wither Storm"); a wished creature's species name. */
    public static String kindName(Entity e) {
        if (com.moddingfromamod.mob.Creatures.isCreature(e) && e instanceof Mob m) {
            return name(m);
        }
        String said = e.getType().getDescription().getString();
        if (said == null || said.isBlank() || said.startsWith("entity.")) {   // no words for it on this side
            said = BuilderGoTo.readable(net.minecraft.world.entity.EntityType.getKey(e.getType()).toString());
        }
        return said;
    }

    /**
     * Whose creature this is: the player a wish made it for ({@code PetBehaviours.OWNER}), else the one who tamed it;
     * null for nobody's.
     */
    public static UUID ownerOf(Entity e) {
        String mine = e.getPersistentData().getStringOr(com.moddingfromamod.mob.PetBehaviours.OWNER, "");
        if (!mine.isBlank()) {
            try {
                return UUID.fromString(mine);
            } catch (IllegalArgumentException ignored) {
                // not a uuid: nobody's
            }
        }
        return e instanceof net.minecraft.world.entity.OwnableEntity o ? com.moddingfromamod.compat.Owners.uuid(o) : null;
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
