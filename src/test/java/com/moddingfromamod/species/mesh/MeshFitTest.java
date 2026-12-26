package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.zip.ZipFile;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * {@link MeshClean} and {@link MeshFit} against the prototype's {@code clean24.clean} and {@code sculptfit2.py}, held
 * EXACTLY: both steps are deterministic in Python (fixed seeds, no threads), and the Java makes the same decisions in
 * the same floating-point order, so every file is compared byte for byte.
 *
 * <p>Fixtures ({@code hqmesh/fit/}, made by {@code fit/make-fixtures.py}): three real Muse creatures simplified to ~3000
 * faces with a 128 px texture: a fox with a half-size copy of itself far off (an extra character the clean must drop;
 * the simplified mesh also falls into ~200 pieces, most kept), a wolf, and a tortoise (17 sticks in its fit, the T3
 * path through scikit-image's skeleton). {@code fit/python.zip} holds what the Python wrote for each:
 * {@code LABEL_clean.json}, a digest of the {@code mesh_main.glb} trimesh loads ({@code LABEL_main_mesh.json}),
 * {@code LABEL_main.sculpt.json} and {@code LABEL_main.json}.
 *
 * <p>Measured on the six whole creatures of the spike (fox, wolf, big dragon, tortoise, baby dragon, snail; 70k-140k
 * faces, JPEG textures; not committed): {@code clean.json} identical on all six, {@code mesh_main} identical as a mesh;
 * {@code main.sculpt.json} identical on five, and on the fox 7 of 341 parts differ: decals tied exactly on area x
 * contrast at the 70% cut, where the order among equals is numpy's argsort's (see {@code MeshNdTest}). The fit on the
 * Java's own {@code mesh_main.glb} (its texture decoded by Java, not PIL) gave the same files as on the Python's.
 */
class MeshFitTest {

    static String py(String name) throws IOException {
        try (ZipFile z = new ZipFile(MeshModelTest.res("fit/python.zip").toFile())) {
            return new String(z.getInputStream(z.getEntry(name)).readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    static String sha(byte[] b) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
    }

    static byte[] f8(double[] a) {
        ByteBuffer b = ByteBuffer.allocate(a.length * 8).order(ByteOrder.LITTLE_ENDIAN);
        for (double x : a) {
            b.putDouble(x);
        }
        return b.array();
    }

    static byte[] i4(int[] a) {
        ByteBuffer b = ByteBuffer.allocate(a.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (int x : a) {
            b.putInt(x);
        }
        return b.array();
    }

    static byte[] rgb(BufferedImage img) {
        byte[] o = new byte[img.getWidth() * img.getHeight() * 3];
        int k = 0;
        for (int y = 0; y < img.getHeight(); y++) {
            for (int x = 0; x < img.getWidth(); x++) {
                int c = img.getRGB(x, y);
                o[k++] = (byte) (c >> 16);
                o[k++] = (byte) (c >> 8);
                o[k++] = (byte) c;
            }
        }
        return o;
    }

    @ParameterizedTest
    @ValueSource(strings = {"fox", "wolf", "tortoise"})
    void cleanAndFitAsThePython(String label, @TempDir Path tmp) throws Exception {
        Path main = tmp.resolve("mesh_main.glb");
        MeshClean.Result c = MeshClean.clean(MeshModelTest.res("fit/" + label + ".glb"), main);
        assertEquals(py(label + "_clean.json"), c.json(), "clean.json");

        // mesh_main.glb as trimesh loads it: the same vertices, faces, UVs and texture pixels
        JsonObject want = JsonParser.parseString(py(label + "_main_mesh.json")).getAsJsonObject();
        MeshModel.Mesh m = MeshModel.readGlb(main);
        MeshModel.merge(m, true);
        assertEquals(want.get("vertices").getAsInt(), m.vertexCount(), "vertices");
        assertEquals(want.get("faces").getAsInt(), m.faceCount(), "faces");
        assertEquals(want.get("v_sha256").getAsString(), sha(f8(m.v)), "vertex positions");
        assertEquals(want.get("f_sha256").getAsString(), sha(i4(m.f)), "faces");
        assertEquals(want.get("uv_sha256").getAsString(), sha(f8(m.uv)), "UVs");
        assertEquals(want.get("tex_sha256").getAsString(), sha(rgb(m.tex)), "texture pixels");

        MeshFit.Result r = MeshFit.fit(main);
        assertEquals(py(label + "_main.sculpt.json"), r.sculptJson(), "main.sculpt.json");
        JsonObject info = JsonParser.parseString(r.infoJson()).getAsJsonObject();
        JsonObject pinfo = JsonParser.parseString(py(label + "_main.json")).getAsJsonObject();
        for (String k : pinfo.keySet()) {
            if (!k.startsWith("t_")) {                // the timings are the run's own
                assertEquals(pinfo.get(k), info.get(k), "main.json " + k);
            }
        }
        assertEquals(pinfo.keySet(), info.keySet(), "main.json keys");

        r.write(tmp.resolve("main"));
        assertEquals(py(label + "_main.sculpt.json"), Files.readString(tmp.resolve("main.sculpt.json")));
    }
}
