package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import org.junit.jupiter.api.Test;

/**
 * The Java skeleton is the Python one (the job moves to Java one step at a time, each held to the Python
 * step's own output). The fixture is a real job's fox (an unnamed creature: no named character's mesh is committed):
 * {@code fox_sculpt.json} in, {@code fox_skeleton.json} as the prototype's {@code skeleton.py} wrote it.
 */
class MeshSkeletonTest {

    private static JsonObject read(String name) throws IOException {
        try (InputStream in = MeshSkeletonTest.class.getResourceAsStream("/mesh/" + name)) {
            return JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    @Test
    void theFoxSkeletonIsWhatPythonMade() throws IOException {
        JsonObject java = MeshSkeleton.skeleton(read("fox_sculpt.json"));
        JsonObject python = read("fox_skeleton.json");
        assertEquals(7, python.getAsJsonArray("parts").size(), "341 boxes -> 7 bones");
        assertSame(python, java, "");
    }

    @Test
    void aParentLoopIsRefusedNotAHang() {
        JsonObject s = JsonParser.parseString("{\"parts\":["
                + "{\"name\":\"a\",\"part\":\"x\",\"parent\":\"b\",\"from\":[0,0,0],\"to\":[1,1,1]},"
                + "{\"name\":\"b\",\"part\":\"y\",\"parent\":\"a\",\"from\":[0,0,0],\"to\":[1,1,1]}]}").getAsJsonObject();
        assertThrows(IllegalArgumentException.class, () -> MeshSkeleton.skeleton(s));
    }

    /** Same keys, same order of parts, numbers equal as numbers (Python writes 3, Gson 3.0). */
    private static void assertSame(JsonElement want, JsonElement got, String at) {
        if (want.isJsonObject()) {
            JsonObject w = want.getAsJsonObject();
            JsonObject g = got.getAsJsonObject();
            assertEquals(w.keySet(), g.keySet(), at);
            for (String k : w.keySet()) {
                assertSame(w.get(k), g.get(k), at + "." + k);
            }
        } else if (want.isJsonArray()) {
            assertEquals(want.getAsJsonArray().size(), got.getAsJsonArray().size(), at);
            for (int i = 0; i < want.getAsJsonArray().size(); i++) {
                assertSame(want.getAsJsonArray().get(i), got.getAsJsonArray().get(i), at + "[" + i + "]");
            }
        } else if (want.isJsonPrimitive() && want.getAsJsonPrimitive().isNumber()) {
            assertEquals(want.getAsDouble(), got.getAsDouble(), 0.0, at);
        } else {
            assertEquals(want, got, at);
        }
    }
}
