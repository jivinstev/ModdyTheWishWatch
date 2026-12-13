package com.moddingfromamod.content;

import com.moddingfromamod.wishbuilder.Apprentice;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.SpawnEggItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The live {@link ContentIndex}: every item, block and entity the running game has registered, vanilla and every
 * mod, with its English name. Built once (registries are frozen once a server runs) and shared by the Magician's
 * {@code find_content} and the Builder and Apprentice, so the two paths can never find different things. {@code ContentIndexGameTest} holds {@code corpus/apprentice/content-index.json} equal to it.
 *
 * <p>Left out of the index (an earlier issue's list): things that are not for a child to be handed or to summon from a menu —
 * command, structure, jigsaw and test blocks, barriers, light blocks, the debug stick, the knowledge book, spawn eggs
 * and air; and the player as an entity. Everything else is in, including every modded creature (any
 * creature in the game, vanilla and mods).
 */
public final class ContentIndexes {

    /** Ids no child is handed or shown, whatever a search says. */
    static final Set<String> REFUSED = Set.of(
            "minecraft:command_block", "minecraft:chain_command_block", "minecraft:repeating_command_block",
            "minecraft:command_block_minecart", "minecraft:structure_block", "minecraft:structure_void",
            "minecraft:jigsaw", "minecraft:barrier", "minecraft:light", "minecraft:debug_stick",
            "minecraft:knowledge_book", "minecraft:test_block", "minecraft:test_instance_block",
            "minecraft:air", "minecraft:cave_air", "minecraft:void_air", "minecraft:moving_piston",
            "minecraft:player");

    private static volatile ContentIndex live;

    private ContentIndexes() {
    }

    /** The index of what this game has installed. Server side; built on first use. */
    public static ContentIndex live() {
        ContentIndex c = live;
        if (c == null) {
            synchronized (ContentIndexes.class) {
                if (live == null) {
                    live = new ContentIndex(entries(), Apprentice.english());
                }
                c = live;
            }
        }
        return c;
    }

    /** Every entry, in registry order: items, then blocks, then entities. */
    public static List<ContentIndex.Entry> entries() {
        List<ContentIndex.Entry> out = new ArrayList<>();
        for (Item item : BuiltInRegistries.ITEM) {
            String id = BuiltInRegistries.ITEM.getKey(item).toString();
            if (item == Items.AIR || REFUSED.contains(id) || item instanceof SpawnEggItem) {
                continue;
            }
            out.add(new ContentIndex.Entry(id, ContentIndex.Kind.ITEM, ContentIndex.readableName(new ItemStack(item).getHoverName().getString(), id)));
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            String id = BuiltInRegistries.BLOCK.getKey(block).toString();
            if (block == Blocks.AIR || REFUSED.contains(id)) {
                continue;
            }
            out.add(new ContentIndex.Entry(id, ContentIndex.Kind.BLOCK, ContentIndex.readableName(block.getName().getString(), id)));
        }
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            String id = key.toString();
            if (REFUSED.contains(id)) {
                continue;
            }
            @SuppressWarnings("unchecked")
            boolean living = DefaultAttributes.hasSupplier((EntityType<? extends net.minecraft.world.entity.LivingEntity>) type);
            out.add(new ContentIndex.Entry(id, living ? ContentIndex.Kind.MOB : ContentIndex.Kind.ENTITY,
                    ContentIndex.readableName(type.getDescription().getString(), id)));
        }
        return out;
    }

    private static volatile ContentFacts facts;

    /** The thread the facts were last built on (a GameTest holds it to the server thread, #425). */
    static volatile Thread builtOn;

    /** How long an off-thread caller waits for the server thread to build the facts before it goes on without them. */
    static final long OFF_THREAD_WAIT_MS = 30_000;

    /**
     * #399, #400: each living creature's facts (its spawn egg, boss, hostile, tameable) and each namespace's mod display
     * name, read from the registries; built once a server runs (tameable needs a level to make one in and look at).
     * Null before then.
     *
     * <p>#425: built ONLY on the server thread, and with no lock. Building makes one of every creature, and from 1.21.10
     * making a zombie villager reads its biome, which waits for a chunk only the server thread loads; a build off the
     * thread under a lock the server thread also wanted hung the server. So off the thread (the Apprentice's warm-up, the
     * Builder's page facts) the build is handed to the server and waited for, holding nothing, for at most
     * {@link #OFF_THREAD_WAIT_MS}; if the server cannot answer in that time (it is stopping, or busy waiting for this
     * very thread) the caller goes on with none, as before a server runs. The server thread builds it at start
     * ({@code ApprenticeService}), so a wait is rare.
     */
    public static ContentFacts facts() {
        ContentFacts c = facts;
        if (c != null) {
            return c;
        }
        net.minecraft.server.MinecraftServer server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        if (server == null) {
            return null;
        }
        if (server.isSameThread()) {
            return buildHere(server);
        }
        try {
            return server.submit(() -> buildHere(server)).get(OFF_THREAD_WAIT_MS, java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return null;
        } catch (java.util.concurrent.ExecutionException | java.util.concurrent.TimeoutException
                 | java.util.concurrent.RejectedExecutionException e) {
            return null;
        }
    }

    /** On the server thread only: the one thread that builds, so it needs no lock. */
    private static ContentFacts buildHere(net.minecraft.server.MinecraftServer server) {
        ContentFacts c = facts;
        if (c == null && server.overworld() != null) {
            c = build(server.overworld());
            builtOn = Thread.currentThread();
            facts = c;
        }
        return c;
    }

    /** Forget the facts, so a GameTest can watch the next build. */
    static void forgetFactsForTest() {
        facts = null;
        builtOn = null;
    }

    @SuppressWarnings("unchecked")
    static ContentFacts build(net.minecraft.server.level.ServerLevel level) {
        java.util.Map<String, ContentFacts.Mob> mobs = new java.util.TreeMap<>();
        java.util.Map<String, String> mods = new java.util.TreeMap<>();
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            Identifier key = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            String id = key.toString();
            if (REFUSED.contains(id)
                    || !DefaultAttributes.hasSupplier((EntityType<? extends net.minecraft.world.entity.LivingEntity>) type)) {
                continue;
            }
            mods.computeIfAbsent(key.getNamespace(), ContentIndexes::modName);
            mobs.put(id, new ContentFacts.Mob(egg(type, key), com.moddingfromamod.mob.GameBosses.isBoss(id),
                    type.getCategory() == net.minecraft.world.entity.MobCategory.MONSTER, tame(type, level)));
        }
        return new ContentFacts(mobs, mods);
    }

    /** Its spawn egg: the one the game pairs with it, else {@code <id>_spawn_egg} or {@code <id>_egg} when registered. */
    private static String egg(EntityType<?> type, Identifier key) {
        java.util.Optional<net.minecraft.core.Holder<net.minecraft.world.item.Item>> egg = SpawnEggItem.byId(type);
        if (egg.isPresent()) {
            return BuiltInRegistries.ITEM.getKey(egg.get().value()).toString();
        }
        for (String suffix : List.of("_spawn_egg", "_egg")) {
            Identifier e = Identifier.fromNamespaceAndPath(key.getNamespace(), key.getPath() + suffix);
            if (BuiltInRegistries.ITEM.containsKey(e)) {
                return e.toString();
            }
        }
        return null;
    }

    /** Can a player own one? One is made (never added to the world) and asked; a mod whose creature will not be made says no. */
    private static boolean tame(EntityType<?> type, net.minecraft.server.level.ServerLevel level) {
        try {
            net.minecraft.world.entity.Entity e = type.create(level, net.minecraft.world.entity.EntitySpawnReason.LOAD);
            if (e == null) {
                return false;
            }
            boolean owned = e instanceof net.minecraft.world.entity.OwnableEntity;
            e.discard();
            return owned;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String modName(String ns) {
        if (ns.equals("minecraft")) {
            return "Minecraft";
        }
        return net.neoforged.fml.ModList.get().getModContainerById(ns).map(c -> c.getModInfo().getDisplayName()).orElse(ns);
    }
}
