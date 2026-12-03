package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * <b>Every Builder slot is read by the Apprentice's trained layer, or kept keyword-only on purpose</b> (#248).
 *
 * <p>The layer reads the phrases the keywords cannot ("a horn that brings my pets to me"), but only for a slot it has
 * classes for. Which slots get classes used to be decided by two unwritten rules in the training tools, and nothing
 * checked them against the tree: a slot could be left out by accident and nobody would notice. Twice it was: an
 * item's power (so "a horn that calls ALL my pets" was read as a horn with no power), and a rule's {@code when} and an
 * event's {@code motion}, which happened to be the first slot of their forms.
 *
 * <p>So each slot of the tree must either have a class for every pick (a step slot's default excepted, which is
 * never said), or be on the ONE keyword-only list, {@code corpus/apprentice/layer/keyword-only.json}, with its reason.
 * The training tools read that same list. A new kind, form or slot fails here, by name, until it is trained
 * ({@code ./tools/apprentice-refresh.sh}) or listed with a reason. The two looks on the list ({@code itemlook} and the
 * machine's {@code look}) carry a {@code revisit}: they are kept keyword-only on a measurement due to be taken again
 * (#249), and this test prints that note so it is never forgotten.
 */
class ApprenticeSlotCoverageTest {

    static final Path LIST = Path.of("corpus", "apprentice", "layer", "keyword-only.json");
    static final Path LAYER = Path.of("src", "main", "resources", "apprentice", "layer.json");

    @Test
    @DisplayName("every Builder slot is trained, or listed keyword-only with a reason (else: ./tools/apprentice-refresh.sh)")
    void everySlotIsTrainedOrDeliberatelyKeywordOnly() throws IOException {
        Map<String, JsonObject> listed = listed();
        Set<String> classes = classes();
        BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        List<String> problems = new ArrayList<>(missing(tree, listed.keySet(), classes));

        Set<String> slotIds = new TreeSet<>();
        for (BuilderTree.Kind k : tree.kinds()) {
            for (BuilderTree.Form f : k.forms()) {
                for (BuilderTree.Slot s : f.slots()) {
                    slotIds.add(s.id());
                }
            }
        }
        listed.forEach((slot, why) -> {
            if (!slotIds.contains(slot)) {
                problems.add(LIST + " lists '" + slot + "', which no form of the tree has: take it off the list");
            }
            JsonElement w = why.get("why");
            if (w == null || w.getAsString().isBlank()) {
                problems.add(LIST + " lists '" + slot + "' with no reason: say why the layer does not read it");
            }
        });
        if (!problems.isEmpty()) {
            fail(String.join("\n", problems));
        }
        listed.forEach((slot, why) -> {
            if (why.has("revisit")) {
                System.out.println("keyword-only, to revisit: " + slot + ": " + why.get("revisit").getAsString());
            }
        });
    }

    /** "slot: picks with no class" for every slot that is neither listed nor fully trained. */
    static List<String> missing(BuilderTree tree, Set<String> listed, Set<String> classes) {
        Map<String, Set<String>> bySlot = new TreeMap<>();
        Map<String, Set<String>> where = new TreeMap<>();
        for (BuilderTree.Kind k : tree.kinds()) {
            for (BuilderTree.Form f : k.forms()) {
                for (BuilderTree.Slot s : f.slots()) {
                    if (listed.contains(s.id())) {
                        continue;
                    }
                    for (BuilderTree.Entry e : s.entries()) {
                        if (s.steps() && e.id().equals(s.dflt())) {
                            continue;      // a step slot's default is never said
                        }
                        if (!classes.contains(s.id() + "=" + e.id())) {
                            bySlot.computeIfAbsent(s.id(), x -> new TreeSet<>()).add(e.id());
                            where.computeIfAbsent(s.id(), x -> new TreeSet<>()).add(k.id() + "/" + f.id());
                        }
                    }
                }
            }
        }
        List<String> out = new ArrayList<>();
        bySlot.forEach((slot, picks) -> out.add("slot '" + slot + "' (" + String.join(", ", where.get(slot)) + "): "
                + picks.size() + " pick(s) the trained layer has no class for, e.g. " + picks.stream().limit(4).toList()
                + ". Train it (./tools/apprentice-refresh.sh) or, if the keywords alone should read it, add it to "
                + LIST + " with the reason."));
        return out;
    }

    static Map<String, JsonObject> listed() throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(LIST, StandardCharsets.UTF_8)).getAsJsonObject();
        Map<String, JsonObject> out = new TreeMap<>();
        root.getAsJsonObject("slots").entrySet().forEach(e -> out.put(e.getKey(), e.getValue().getAsJsonObject()));
        return out;
    }

    static Set<String> classes() throws IOException {
        JsonObject layer = JsonParser.parseString(Files.readString(LAYER, StandardCharsets.UTF_8)).getAsJsonObject();
        Set<String> out = new HashSet<>();
        layer.getAsJsonArray("classes").forEach(c -> out.add(c.getAsString()));
        return out;
    }

    @Test
    @DisplayName("a slot the layer has no class for, and that is not listed, is named")
    void anUntrainedSlotIsNamed() throws IOException {
        BuilderTree tree = BuilderTree.of(BuilderAllowlist.REVIEWED, LibraryPresets.SHIPPED);
        Set<String> classes = classes();
        Set<String> listed = new HashSet<>(listed().keySet());
        assertTrue(missing(tree, listed, classes).isEmpty(), "the shipped layer and list leave nothing out");
        // take the item's power out of the layer, as it was before it was trained: it must be named
        Set<String> without = new HashSet<>(classes);
        without.removeIf(c -> c.startsWith("power="));
        List<String> got = missing(tree, listed, without);
        assertFalse(got.isEmpty(), "an untrained slot is named");
        assertTrue(got.get(0).startsWith("slot 'power'"), got.toString());
        // and a slot taken off the list is named too, when the layer has no class for it
        listed.remove("itemlook");
        assertTrue(missing(tree, listed, classes).stream().anyMatch(s -> s.startsWith("slot 'itemlook'")),
                "itemlook, unlisted and untrained, is named");
    }
}
