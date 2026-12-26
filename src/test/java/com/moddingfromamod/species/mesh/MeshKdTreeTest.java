package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshKdTree} answers what scipy's {@code cKDTree.query} answers, TIES INCLUDED: points on small integer grids,
 * duplicates among them, so most queries have several equally near points and only scipy's own build and search order
 * says which one comes back ({@code kdtree-ties.json}, scipy 1.18.1 on macOS arm64; the median split's order inside a
 * half is libc++'s {@code nth_element}).
 */
class MeshKdTreeTest {

    @Test
    void tiesFallWhereScipysFall() throws IOException {
        JsonObject f = JsonParser.parseString(Files.readString(MeshModelTest.res("kdtree-ties.json"))).getAsJsonObject();
        int queries = 0;
        for (JsonElement ce : f.getAsJsonArray("cases")) {
            JsonObject c = ce.getAsJsonObject();
            JsonArray p = c.getAsJsonArray("pts");
            double[] pts = new double[p.size()];
            for (int i = 0; i < pts.length; i++) {
                pts[i] = p.get(i).getAsDouble();
            }
            MeshKdTree t = new MeshKdTree(pts);
            JsonArray q = c.getAsJsonArray("q");
            JsonArray near = c.getAsJsonArray("near");
            JsonArray dist = c.getAsJsonArray("dist");
            for (int i = 0; i < near.size(); i++) {
                double x = q.get(i * 3).getAsDouble();
                double y = q.get(i * 3 + 1).getAsDouble();
                double z = q.get(i * 3 + 2).getAsDouble();
                assertEquals(near.get(i).getAsInt(), t.nearest(x, y, z), "query " + i);
                assertEquals(dist.get(i).getAsDouble(), t.distance(x, y, z), 0.0, "distance " + i);
                queries++;
            }
        }
        assertEquals(14 * 120, queries);
    }
}
