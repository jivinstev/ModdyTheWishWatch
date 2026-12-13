package com.moddingfromamod.net;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import com.moddingfromamod.ModdingFromAModMod;
import com.moddingfromamod.testing.GateShards;
import com.moddingfromamod.testing.JoinCompat;
import com.moddingfromamod.testing.gt.GameTest;
import com.moddingfromamod.testing.gt.GameTestHolder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.ConnectionProtocol;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializer;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.properties.Property;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.network.registration.NetworkRegistry;
import net.neoforged.neoforge.network.registration.PayloadRegistration;
import net.neoforged.neoforge.registries.DataPackRegistriesHooks;
import net.neoforged.neoforge.registries.RegistryManager;

/**
 * <b>Does this build still let a friend on a different Moddy release join, and the reverse?</b> Reads, from the
 * running game, everything NeoForge compares between a joining client and the server for Moddy's namespace, and
 * compares it with the committed list, {@link JoinCompat#COMMITTED}. Both directions fail: an entry added stops a
 * friend on an older Moddy joining a host on this one; an entry removed stops the reverse. What each line kind
 * guards, what a stock client needs and who may change the list: {@link JoinCompat}.
 *
 * <p>Read from the game rather than from the source: a registry entry made by a new {@code DeferredRegister}, a
 * {@code RegisterEvent} listener or a library carried in the jar lands here whoever wrote it, and so does a channel a
 * plug-in hook registers through {@link ModNetwork}'s registrar.
 *
 * <p>Two reads use reflection, said here so a NeoForge move reads as a named failure, never as a pass: the channel
 * table ({@code NetworkRegistry.PAYLOAD_REGISTRATIONS}, protected) and an entity's synced-data table
 * ({@code SynchedEntityData.itemsById}, private). Neither has a supported reader.
 */
@GameTestHolder(GateShards.CI)
public final class JoinCompatGameTest {

    private static final String NS = JoinCompat.NAMESPACE;

    private JoinCompatGameTest() {
    }

    @GameTest(template = "empty_test")
    public static void whatAJoiningClientIsComparedOnIsTheCommittedList(GameTestHelper helper) {
        List<String> observed;
        try {
            observed = JoinCompat.lines(String.join("\n", census(helper)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw com.moddingfromamod.testing.gt.GameTestCompat.assertion("JoinCompatGameTest could not read what a "
                    + "joining client is compared on (a NeoForge or Minecraft change moved a table it reads?): " + e);
        }
        List<String> committed = JoinCompat.lines(JoinCompat.COMMITTED);
        // The census must SEE things, or an empty read passes against an empty list: these are the controls.
        helper.assertTrue(observed.contains("registry minecraft:item " + NS + ":wish_watch"),
                Component.literal("the census does not see the wish watch item, so it reads nothing: " + observed));
        helper.assertTrue(observed.stream().anyMatch(l -> l.startsWith("channel ")),
                Component.literal("the census sees no channel of ours, so it reads nothing: " + observed));
        List<JoinCompat.Finding> findings = JoinCompat.compare(committed, observed);
        if (!findings.isEmpty()) {
            throw com.moddingfromamod.testing.gt.GameTestCompat.assertion(JoinCompat.report(findings)
                    + "\n\nWhat this build registers, in full:\n" + JoinCompat.census(observed));
        }
        helper.succeed();
    }

    /** Every line of what this game's Moddy answers for at join. */
    static List<String> census(GameTestHelper helper) throws ReflectiveOperationException {
        List<String> out = new ArrayList<>();
        registries(out);
        blockStates(out);
        entityData(helper, out);
        channels(out);
        flagsAndMaps(out);
        return out;
    }

    /** Our entries in every registry NeoForge syncs to the client by number, and any synced registry of our own. */
    private static void registries(List<String> out) {
        for (Registry<?> reg : BuiltInRegistries.REGISTRY) {
            if (!reg.doesSync()) {
                continue;
            }
            Identifier regId = reg.key().identifier();
            if (NS.equals(regId.getNamespace())) {
                out.add("registry " + regId + " *");
            }
            for (Identifier id : reg.keySet()) {
                if (NS.equals(id.getNamespace())) {
                    out.add("registry " + regId + " " + id);
                }
            }
        }
    }

    /** Each of our blocks' properties and their values, in the order that numbers its states. */
    private static void blockStates(List<String> out) {
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            if (!NS.equals(id.getNamespace())) {
                continue;
            }
            List<Property<?>> props = new ArrayList<>(block.getStateDefinition().getProperties());
            props.sort(java.util.Comparator.comparing(Property::getName));
            if (props.isEmpty()) {
                out.add("blockstate " + id + " (none)");
            }
            for (Property<?> p : props) {
                out.add("blockstate " + id + " " + p.getName() + "=" + values(p));
            }
        }
    }

    private static <T extends Comparable<T>> String values(Property<T> p) {
        List<String> names = new ArrayList<>();
        for (T v : p.getPossibleValues()) {
            names.add(p.getName(v));
        }
        return String.join("|", names);
    }

    /**
     * Our own synced data on each of our entity types: the accessors our classes declare, numbered from the first one
     * after vanilla's, with their serializer's name. Vanilla's own numbering is the Minecraft version's, not ours.
     */
    private static void entityData(GameTestHelper helper, List<String> out) throws ReflectiveOperationException {
        Field itemsById = SynchedEntityData.class.getDeclaredField("itemsById");
        itemsById.setAccessible(true);
        for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
            Identifier id = BuiltInRegistries.ENTITY_TYPE.getKey(type);
            if (!NS.equals(id.getNamespace())) {
                continue;
            }
            Entity e = type.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            if (e == null) {
                out.add("entitydata " + id + " ? could-not-create");
                continue;
            }
            int total = ((Object[]) itemsById.get(e.getEntityData())).length;
            List<int[]> ours = new ArrayList<>();
            List<String> serializers = new ArrayList<>();
            for (Class<?> c = e.getClass(); c != null && c != Object.class; c = c.getSuperclass()) {
                if (!c.getName().startsWith("com.moddingfromamod.")) {
                    continue;
                }
                for (Field f : c.getDeclaredFields()) {
                    if (Modifier.isStatic(f.getModifiers()) && EntityDataAccessor.class.isAssignableFrom(f.getType())) {
                        f.setAccessible(true);
                        EntityDataAccessor<?> a = (EntityDataAccessor<?>) f.get(null);
                        ours.add(new int[] {a.id(), serializers.size()});
                        serializers.add(serializerName(a.serializer()));
                    }
                }
            }
            ours.sort(java.util.Comparator.comparingInt(a -> a[0]));
            int first = total - ours.size();
            for (int i = 0; i < ours.size(); i++) {
                int at = ours.get(i)[0];
                out.add("entitydata " + id + " +" + (at == first + i ? String.valueOf(i) : "?" + at + "/" + total)
                        + " " + serializers.get(ours.get(i)[1]));
            }
            e.discard();
        }
    }

    private static String serializerName(EntityDataSerializer<?> s) throws IllegalAccessException {
        for (Field f : EntityDataSerializers.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) && EntityDataSerializer.class.isAssignableFrom(f.getType())
                    && f.get(null) == s) {
                return f.getName().toLowerCase(Locale.ROOT);
            }
        }
        return "custom:" + s.getClass().getName();
    }

    /** Every channel not the platform's, on every protocol, with what the negotiation compares. */
    private static void channels(List<String> out) throws ReflectiveOperationException {
        Field f = NetworkRegistry.class.getDeclaredField("PAYLOAD_REGISTRATIONS");
        f.setAccessible(true);
        Map<?, ?> byProtocol = (Map<?, ?>) f.get(null);
        Identifier presence = ModdyPresence.type().id();
        for (Map.Entry<?, ?> proto : byProtocol.entrySet()) {
            String protocol = ((ConnectionProtocol) proto.getKey()).id();
            for (Object o : ((Map<?, ?>) proto.getValue()).values()) {
                PayloadRegistration<?> r = (PayloadRegistration<?>) o;
                String ns = r.id().getNamespace();
                if (ns.equals("minecraft") || ns.equals("neoforge") || ns.equals("c")) {
                    continue;
                }
                String id = r.id().equals(presence)
                        ? NS + ":present/" + JoinCompat.VERSION_PLACEHOLDER : r.id().toString();
                Optional<PacketFlow> flow = r.flow();
                out.add("channel " + protocol + " " + id + " version=" + r.version()
                        + " flow=" + flow.map(fl -> fl.name().toLowerCase(Locale.ROOT)).orElse("both")
                        + (r.optional() ? " optional" : " REQUIRED"));
            }
        }
    }

    /** Feature flags, enum extensions, data maps and synced datapack registries of ours: each refuses a stock client. */
    private static void flagsAndMaps(List<String> out) {
        FeatureFlags.REGISTRY.getAllFlags().forEach((id, flag) -> {
            if (flag.isModded() && NS.equals(id.getNamespace())) {
                out.add("featureflag " + id);
            }
        });
        ModList.get().getModContainerById(ModdingFromAModMod.MODID).ifPresent(c -> {
            for (String key : List.of("enumExtensions", "featureFlags")) {
                c.getModInfo().getConfig().<Object>getConfigElement(key)
                        .ifPresent(v -> out.add("modstoml " + key + "=" + v));
            }
        });
        RegistryManager.getDataMaps().forEach((reg, maps) -> maps.forEach((id, type) -> {
            if (NS.equals(id.getNamespace())) {
                out.add("datamap " + reg.identifier() + " " + id + " " + (type.mandatorySync() ? "mandatory" : "optional"));
            }
        }));
        // 26.3: the synced-custom-registry set is gone; a synced datapack registry is a world registry the hooks call synced.
        DataPackRegistriesHooks.getWorldRegistriesWithDimensions().map(d -> d.key())
                .filter(DataPackRegistriesHooks::isSyncedRegistry).distinct().forEach(key -> {
            if (NS.equals(key.identifier().getNamespace())) {
                out.add("datapackregistry " + key.identifier());
            }
        });
    }
}
