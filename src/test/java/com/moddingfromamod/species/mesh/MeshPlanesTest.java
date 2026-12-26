package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshPlanes#snapPlanes} and {@link MeshPlanes#features} against the prototype ({@code trimesh24.snap_planes}
 * with V9's settings, then {@code features}) on the fox fixture ({@code fox_part_planes.json}: 10 planes, 631 vertices
 * snapped, 413 feature faces). Measured once on the full fox too: the same plane, the same 49 vertices within 3.6e-14,
 * the same 254 feature faces; snapping 1.2 s against the Python's 10.7 s.
 */
class MeshPlanesTest {

    @Test
    void planesAndFeaturesAreThePrototypes() throws IOException {
        JsonObject o = JsonParser.parseString(Files.readString(MeshModelTest.res("fox_part_planes.json"))).getAsJsonObject();
        MeshModel.Mesh m = MeshModel.load(MeshModelTest.res("fox_part.glb"), 32);
        double[][] cols = MeshModel.faceColours(m);
        MeshModel.Mesh g = MeshModel.joined(m);
        MeshModel.smooth(g, 0.5, 0.53, 12);
        MeshPlanes.PlaneInfo info = MeshPlanes.snapPlanes(g, cols, 15.0);
        JsonObject pi = o.getAsJsonObject("info");
        assertEquals(pi.get("planes").getAsInt(), info.planes(), "planes");
        assertEquals(pi.get("vertices_snapped").getAsInt(), info.snapped(), "vertices snapped");
        assertEquals(pi.get("plane_share").getAsDouble(), info.share(), 0.0005, "plane share (rounded to 3 places)");
        JsonArray sv = o.getAsJsonArray("snapped_v");
        for (int i = 0; i < sv.size(); i++) {
            assertEquals(sv.get(i).getAsDouble(), g.v[i], 1e-9, "snapped vertex coordinate " + i);
        }
        boolean[] feat = MeshPlanes.features(g, cols);
        JsonArray fj = o.getAsJsonArray("feat");
        for (int i = 0; i < fj.size(); i++) {
            assertEquals(fj.get(i).getAsInt() != 0, feat[i], "feature face " + i);
        }
    }
}
