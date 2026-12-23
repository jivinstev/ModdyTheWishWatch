package com.moddingfromamod.vanilla;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Stream;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.moddingfromamod.runtime.AttackClipMigration;
import com.moddingfromamod.runtime.BedrockAnimation;
import com.moddingfromamod.runtime.CreatureFiles;
import com.moddingfromamod.runtime.CreatureSculpt;
import com.moddingfromamod.runtime.SculptHeadAdoption;
import com.moddingfromamod.runtime.SculptKits;
import com.moddingfromamod.runtime.SculptLimbAdoption;
import com.moddingfromamod.runtime.SculptOrientation;
import org.junit.jupiter.api.Test;

/**
 * <b>The starter library and the committed creature fixtures do not come apart in motion more than they did.</b>
 *
 * <p>Each creature is read the way the game reads a saved one ({@code ModelRepository.drawnParts}: its parts and
 * kits, turned to face forward, what sits on its head hung from it, what rides a limb hung from that), its own clips
 * beside it or the standard ones, and put through every motion by {@link RigMotionOracle}. The number of joints
 * that open, per creature, may not rise above {@code rig-motion/oracle-floor.json}; lower it when a change earns
 * it. Rewrite the floor with {@code RIG_ORACLE_WRITE=<file>} in the environment, on purpose only.
 */
class RigMotionOracleTest {

    static final Path FLOOR = Path.of("src/test/resources/rig-motion/oracle-floor.json");

    /** Every public creature the oracle is held to: the library, the Builder's bodies, the fixtures. */
    static List<Path> creatures() throws IOException {
        List<Path> out = new ArrayList<>();
        for (String dir : List.of("src/main/resources/starter-library/species", "src/main/resources/builder-bodies/species",
                "corpus/tier-experiment")) {
            try (Stream<Path> s = Files.list(Path.of(dir))) {
                s.map(d -> d.resolve("sculpt.json")).filter(Files::isRegularFile).sorted().forEach(out::add);
            }
        }
        for (String dir : List.of("src/test/resources/rig-fit/real", "src/test/resources/rig-fit/synthetic")) {
            try (Stream<Path> s = Files.list(Path.of(dir))) {
                s.filter(f -> f.toString().endsWith(".json")).sorted().forEach(out::add);
            }
        }
        return out;
    }

    /** The creature as the game draws it, from a stored sculpt. */
    static List<CreatureSculpt.Part> drawn(JsonObject spec) {
        List<CreatureSculpt.Part> parts = new ArrayList<>(CreatureSculpt.parseParts(spec.getAsJsonArray("parts")));
        if (spec.has("kits") && spec.get("kits").isJsonArray()) {
            parts.addAll(SculptKits.expand(spec.getAsJsonArray("kits"), parts));
        }
        return SculptLimbAdoption.adopt(SculptHeadAdoption.adopt(SculptOrientation.faceForward(parts)));
    }

    /** Its clips: the animations.json beside it, else the standard set every sculpted creature is written with. */
    static Map<String, BedrockAnimation> clips(Path sculpt) throws IOException {
        Path f = sculpt.resolveSibling("animations.json");
        JsonObject root = Files.isRegularFile(f) ? JsonParser.parseString(Files.readString(f)).getAsJsonObject()
                : CreatureFiles.animations();
        AttackClipMigration.migrate(root);
        return BedrockAnimation.parseAll(root);
    }

    /** Is it a rigid archetype (a vehicle), which the rig draws at rest with no clips and no locomotion? */
    static boolean rigid(Path sculpt, JsonObject spec) throws IOException {
        String behaves = null;
        Path species = sculpt.resolveSibling("species.json");
        if (Files.isRegularFile(species)) {
            JsonObject sj = JsonParser.parseString(Files.readString(species)).getAsJsonObject();
            if (sj.has("behaves")) {
                behaves = sj.get("behaves").getAsString();
            }
        }
        if (behaves == null && spec.has("behaves_like") && spec.get("behaves_like").isJsonPrimitive()) {
            behaves = spec.get("behaves_like").getAsString();
        }
        var a = com.moddingfromamod.species.Archetype.byKey(behaves);
        return a != null && a.rigid();
    }

    static String key(Path sculpt) {
        String s = sculpt.toString().replace('\\', '/');
        return s.endsWith("/sculpt.json") ? s.substring(0, s.length() - "/sculpt.json".length()) : s;
    }

    static Map<String, List<RigMotionOracle.Opening>> run() throws IOException {
        Map<String, List<RigMotionOracle.Opening>> out = new TreeMap<>();
        for (Path p : creatures()) {
            JsonObject spec = JsonParser.parseString(Files.readString(p)).getAsJsonObject();
            if (!spec.has("parts") || rigid(p, spec)) {
                continue;   // a vehicle is drawn at rest: the rig gives it no motion to come apart in
            }
            out.put(key(p), RigMotionOracle.check(drawn(spec), clips(p)));
        }
        return out;
    }

    @Test
    void noCreatureComesApartInMotionMoreThanItsFloor() throws IOException {
        Map<String, List<RigMotionOracle.Opening>> now = run();
        String write = System.getenv("RIG_ORACLE_WRITE");
        if (write != null) {
            Map<String, Object> floor = new TreeMap<>();
            now.forEach((k, v) -> floor.put(k, v.size()));
            Files.writeString(Path.of(write), new GsonBuilder().setPrettyPrinting().create().toJson(floor) + "\n",
                    StandardCharsets.UTF_8);
        }
        JsonObject floor = JsonParser.parseString(Files.readString(FLOOR)).getAsJsonObject();
        List<String> worse = new ArrayList<>();
        int total = 0;
        int floorTotal = 0;
        for (Map.Entry<String, List<RigMotionOracle.Opening>> e : now.entrySet()) {
            JsonElement f = floor.get(e.getKey());
            int allowed = f == null ? 0 : f.getAsInt();
            total += e.getValue().size();
            floorTotal += allowed;
            if (e.getValue().size() > allowed) {
                worse.add(e.getKey() + ": " + e.getValue().size() + " joints open (floor " + allowed + "): "
                        + e.getValue());
            }
        }
        assertTrue(now.size() >= 100, "only " + now.size() + " creatures were checked");
        assertTrue(worse.isEmpty(), "a creature comes apart in motion more than it did:\n  " + String.join("\n  ", worse));
        assertTrue(total <= floorTotal, total + " joints open in all, floor " + floorTotal);
    }

    /**
     * Feet that hang under a leg, wider than it, and hang from nothing: the walk swings the legs and leaves the feet
     * on the ground. The oracle sees it (a sock under a leg is a joint however it is parented), and adoption fixes it.
     */
    @Test
    void feetALegLeavesBehindAreSeenAndHungFromIt() {
        List<CreatureSculpt.Part> parts = CreatureSculpt.parseParts(
                JsonParser.parseString(com.moddingfromamod.runtime.SculptHangersTest.FEET).getAsJsonArray());
        Map<String, BedrockAnimation> clips = BedrockAnimation.parseAll(CreatureFiles.animations());
        List<RigMotionOracle.Opening> asSculpted = RigMotionOracle.check(parts, clips);
        assertTrue(asSculpted.stream().anyMatch(o -> o.part().startsWith("sock") && o.from().startsWith("leg")
                && o.motion().equals("walk")), "the walk leaves the socks behind: " + asSculpted);
        List<RigMotionOracle.Opening> hung = RigMotionOracle.check(SculptLimbAdoption.adopt(parts), clips);
        assertTrue(hung.isEmpty(), "hung from the legs, nothing opens: " + hung);
    }

    /** The measured shape: a shoe far wider than the ankle sock above it. Left behind, then hung. */
    @Test
    void aWideShoeALegLeavesBehindIsSeenAndHungFromIt() {
        List<CreatureSculpt.Part> parts = CreatureSculpt.parseParts(
                JsonParser.parseString(com.moddingfromamod.runtime.SculptHangersTest.WIDE_SHOE).getAsJsonArray());
        Map<String, BedrockAnimation> clips = BedrockAnimation.parseAll(CreatureFiles.animations());
        List<RigMotionOracle.Opening> asSculpted = RigMotionOracle.check(parts, clips);
        assertTrue(asSculpted.stream().anyMatch(o -> o.part().startsWith("sock") && o.motion().equals("walk")),
                "the walk leaves the socks behind: " + asSculpted);
        // the sock hung from its leg but the shoe not: the shoe is what is left behind now
        List<CreatureSculpt.Part> sockOnly = new ArrayList<>();
        for (CreatureSculpt.Part p : parts) {
            sockOnly.add(p.name().startsWith("sock") ? new CreatureSculpt.Part(p.name(), "leg" + p.name().substring(4),
                    p.pivot(), p.from(), p.to(), p.colour(), p.rotation(), p.inflate(), p.pattern(), p.patternColour()) : p);
        }
        List<RigMotionOracle.Opening> shoeLeft = RigMotionOracle.check(sockOnly, clips);
        assertTrue(shoeLeft.stream().anyMatch(o -> o.part().startsWith("shoe") && o.from().startsWith("sock")
                && o.motion().equals("walk")), "the walk leaves the shoes behind the socks: " + shoeLeft);
        List<RigMotionOracle.Opening> hung = RigMotionOracle.check(SculptLimbAdoption.adopt(parts), clips);
        assertTrue(hung.isEmpty(), "hung from the legs, nothing opens: " + hung);
    }

    /** Two shoes side by side, each under its own leg: hung, neither is carried off by the other's leg. */
    @Test
    void twoShoesSideBySideStayWithTheirOwnLegs() {
        List<CreatureSculpt.Part> parts = CreatureSculpt.parseParts(
                JsonParser.parseString(com.moddingfromamod.runtime.SculptHangersTest.TWO_SHOES).getAsJsonArray());
        Map<String, BedrockAnimation> clips = BedrockAnimation.parseAll(CreatureFiles.animations());
        List<RigMotionOracle.Opening> hung = RigMotionOracle.check(SculptLimbAdoption.adopt(parts), clips);
        assertTrue(hung.isEmpty(), "each shoe goes with its own leg: " + hung);
    }
}
