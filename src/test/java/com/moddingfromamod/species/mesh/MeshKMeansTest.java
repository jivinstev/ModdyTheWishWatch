package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshKMeans} against scipy's {@code kmeans2(cols / 255, k, minit="++", seed=7)} on the fox fixture's real face
 * colours ({@code fox_part_kmeans.json}), at the prototype's two k: 28 (features, palette regions) and 12.
 */
class MeshKMeansTest {

    @Test
    void theClustersAreScipys() throws IOException {
        MeshModel.Mesh m = MeshModel.load(MeshModelTest.res("fox_part.glb"), 32);
        double[][] cols = MeshModel.faceColours(m);
        double[][] lab = new double[cols.length][3];
        for (int i = 0; i < cols.length; i++) {
            for (int a = 0; a < 3; a++) {
                lab[i][a] = cols[i][a] / 255.0;
            }
        }
        JsonObject o = JsonParser.parseString(Files.readString(MeshModelTest.res("fox_part_kmeans.json")))
                .getAsJsonObject();
        for (String k : o.keySet()) {
            MeshKMeans.Result r = MeshKMeans.kmeans2(lab, Integer.parseInt(k), 7);
            JsonArray labels = o.getAsJsonObject(k).getAsJsonArray("labels");
            for (int i = 0; i < labels.size(); i++) {
                assertEquals(labels.get(i).getAsInt(), r.labels()[i], "k=" + k + " label " + i);
            }
            JsonArray cent = o.getAsJsonObject(k).getAsJsonArray("centres");
            for (int i = 0; i < cent.size(); i++) {
                assertEquals(cent.get(i).getAsDouble(), r.centres()[i / 3][i % 3], 1e-12, "k=" + k + " centre " + i);
            }
        }
    }
}
