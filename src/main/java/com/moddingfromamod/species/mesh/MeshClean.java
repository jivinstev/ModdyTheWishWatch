package com.moddingfromamod.species.mesh;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * One character per mesh: the job's {@code mesh.glb} cut down to its main character, a port of the
 * prototype's {@code clean24.clean}. A generated mesh can hold several disconnected pieces (a picture that was a sheet
 * of poses gave seven copies of one character); pieces are found on the mesh with its seam vertices joined, the one with the most
 * surface is the character, and a piece stays with it only when its bounding box comes within {@link #GAP} px of the
 * character's at 32 px tall. The kept faces are cut from the ORIGINAL mesh, so the texture and UVs stay. Held to the
 * Python by {@code MeshCleanTest}.
 *
 * <p>Writes {@code mesh_main.glb} that trimesh (and {@link MeshModel#readGlb}) load to the same vertices, faces, UVs
 * and texture pixels as the prototype's: the texture travels as the source's own bytes (trimesh re-encodes it as PNG),
 * so the file is not byte-identical, only identical as a mesh.
 */
public final class MeshClean {

    /** {@code CLEAN_GAP}: a piece this close (px at 32 tall) to the character is part of it. */
    public static final double GAP = 1.0;

    private MeshClean() {
    }

    /** One piece, as {@code clean.json} lists it. */
    public record Piece(double share, double gapPx, boolean kept) {
    }

    /** {@code clean.json}: pieces, kept, dropped share and the pieces largest first. */
    public record Result(int pieces, int kept, double droppedShare, List<Piece> detail, MeshModel.Mesh main) {

        /** The JSON {@code clean24} writes ({@code json.dump(..., indent=1)}). */
        public String json() {
            StringBuilder s = new StringBuilder();
            s.append("{\n \"pieces\": ").append(pieces).append(",\n \"kept\": ").append(kept)
                    .append(",\n \"dropped_share\": ").append(MeshNd.repr(droppedShare)).append(",\n \"pieces_detail\": [");
            for (int i = 0; i < detail.size(); i++) {
                Piece p = detail.get(i);
                s.append(i == 0 ? "\n" : ",\n").append("  {\n   \"share\": ").append(MeshNd.repr(p.share))
                        .append(",\n   \"gap_px\": ").append(MeshNd.repr(p.gapPx)).append(",\n   \"kept\": ")
                        .append(p.kept).append("\n  }");
            }
            s.append(detail.isEmpty() ? "]\n}" : "\n ]\n}");
            return s.toString();
        }
    }

    /** {@code clean24.clean(path, out)}: writes {@code out} and returns what {@code clean.json} holds. */
    public static Result clean(Path in, Path out) throws IOException {
        MeshModel.Mesh m = MeshModel.readGlb(in);
        MeshModel.merge(m, m.uv != null);                 // as trimesh loads it
        Result r = clean(m);
        writeGlb(out, r.main(), texture(in));
        return r;
    }

    /** The decision on a loaded mesh; the result's {@code main} is the kept part of {@code m}. */
    public static Result clean(MeshModel.Mesh m) {
        int nf = m.faceCount();
        double ylo = Double.POSITIVE_INFINITY;
        double yhi = Double.NEGATIVE_INFINITY;
        for (int id : m.f) {
            ylo = Math.min(ylo, m.v[id * 3 + 1]);
            yhi = Math.max(yhi, m.v[id * 3 + 1]);
        }
        double px = 32.0 / (yhi - ylo);
        MeshModel.Mesh g = MeshModel.joined(m);
        int[] comp = components(g.f, nf);
        int nc = 0;
        for (int c : comp) {
            nc = Math.max(nc, c + 1);
        }
        double[] faceArea = areas(g.v, g.f);
        double[] area = new double[nc];
        double[][] lo = new double[nc][];
        double[][] hi = new double[nc][];
        int[] cnt = new int[nc];
        for (int c : comp) {
            cnt[c]++;
        }
        double[][] per = new double[nc][];
        for (int c = 0; c < nc; c++) {
            per[c] = new double[cnt[c]];
            lo[c] = new double[]{Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            hi[c] = new double[]{Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        }
        int[] fill = new int[nc];
        for (int fi = 0; fi < nf; fi++) {
            int c = comp[fi];
            per[c][fill[c]++] = faceArea[fi];
            for (int k = 0; k < 3; k++) {
                int vid = g.f[fi * 3 + k];
                for (int a = 0; a < 3; a++) {
                    lo[c][a] = Math.min(lo[c][a], g.v[vid * 3 + a]);
                    hi[c][a] = Math.max(hi[c][a], g.v[vid * 3 + a]);
                }
            }
        }
        for (int c = 0; c < nc; c++) {
            area[c] = NumpyRandom.sum(per[c]);
        }
        int main = 0;
        for (int c = 1; c < nc; c++) {
            if (area[c] > area[main]) {
                main = c;
            }
        }
        double total = NumpyRandom.sum(area);
        boolean[] keep = new boolean[nc];
        List<Piece> rows = new ArrayList<>();
        int kept = 0;
        for (int c = 0; c < nc; c++) {
            double s = 0;
            for (int a = 0; a < 3; a++) {
                double d = Math.max(Math.max(lo[main][a] - hi[c][a], 0), Math.max(lo[c][a] - hi[main][a], 0));
                s += d * d;
            }
            double gap = Math.sqrt(s) * px;
            keep[c] = c == main || gap <= GAP;
            kept += keep[c] ? 1 : 0;
            rows.add(new Piece(MeshNd.round(area[c] / total, 3), MeshNd.round(gap, 1), keep[c]));
        }
        rows.sort((x, y) -> Double.compare(-x.share(), -y.share()));     // stable, as Python's sorted
        double[] dropped = new double[nc - kept];
        int di = 0;
        for (int c = 0; c < nc; c++) {
            if (!keep[c]) {
                dropped[di++] = area[c];
            }
        }
        double droppedSum = dropped.length == 0 ? 0.0 : NumpyRandom.sum(dropped);      // an empty sum is +0.0
        double droppedShare = MeshNd.round(droppedSum / total, 3);
        int nk = 0;
        for (int fi = 0; fi < nf; fi++) {
            nk += keep[comp[fi]] ? 1 : 0;
        }
        int[] faces = new int[nk];
        nk = 0;
        for (int fi = 0; fi < nf; fi++) {
            if (keep[comp[fi]]) {
                faces[nk++] = fi;
            }
        }
        return new Result(nc, kept, droppedShare, rows, submesh(m, faces));
    }

    /** trimesh's {@code face_adjacency} (an edge shared by exactly two faces) labelled as scipy's connected_components. */
    static int[] components(int[] f, int nf) {
        MeshFit.EdgeMap ids = new MeshFit.EdgeMap(nf * 3);
        int[] cnt = new int[nf * 3];
        int[] f1 = new int[nf * 3];
        int[] f2 = new int[nf * 3];
        int ne = 0;
        for (int fi = 0; fi < nf; fi++) {
            for (int k = 0; k < 3; k++) {
                int a = f[fi * 3 + k];
                int b = f[fi * 3 + (k + 1) % 3];
                long key = ((long) Math.min(a, b) << 32) | Math.max(a, b);
                int e = ids.get(key);
                if (e == MeshFit.EdgeMap.NONE) {
                    e = ne++;
                    ids.put(key, e);
                    f1[e] = fi;
                } else if (cnt[e] == 1) {
                    f2[e] = fi;
                }
                cnt[e]++;
            }
        }
        int[] par = new int[nf];
        for (int i = 0; i < nf; i++) {
            par[i] = i;
        }
        for (int e = 0; e < ne; e++) {
            if (cnt[e] == 2 && f1[e] != f2[e]) {
                int a = find(par, f1[e]);
                int b = find(par, f2[e]);
                if (a != b) {
                    par[Math.max(a, b)] = Math.min(a, b);
                }
            }
        }
        int[] label = new int[nf];
        int[] rootLabel = new int[nf];
        Arrays.fill(rootLabel, -1);
        int n = 0;
        for (int i = 0; i < nf; i++) {
            int r = find(par, i);
            if (rootLabel[r] < 0) {
                rootLabel[r] = n++;
            }
            label[i] = rootLabel[r];
        }
        return label;
    }

    private static int find(int[] par, int i) {
        while (par[i] != i) {
            par[i] = par[par[i]];
            i = par[i];
        }
        return i;
    }

    /** trimesh's {@code area_faces}: |(b - a) x (c - b)| / 2. */
    static double[] areas(double[] v, int[] f) {
        int nf = f.length / 3;
        double[] out = new double[nf];
        double[] c = new double[3];
        for (int fi = 0; fi < nf; fi++) {
            cross(v, f[fi * 3], f[fi * 3 + 1], f[fi * 3 + 2], c);
            out[fi] = Math.sqrt(c[0] * c[0] + c[1] * c[1] + c[2] * c[2]) / 2.0;
        }
        return out;
    }

    /** {@code np.cross(v1 - v0, v2 - v1)}, trimesh's triangle cross. */
    static void cross(double[] v, int i0, int i1, int i2, double[] out) {
        double ax = v[i1 * 3] - v[i0 * 3];
        double ay = v[i1 * 3 + 1] - v[i0 * 3 + 1];
        double az = v[i1 * 3 + 2] - v[i0 * 3 + 2];
        double bx = v[i2 * 3] - v[i1 * 3];
        double by = v[i2 * 3 + 1] - v[i1 * 3 + 1];
        double bz = v[i2 * 3 + 2] - v[i1 * 3 + 2];
        out[0] = ay * bz - az * by;
        out[1] = az * bx - ax * bz;
        out[2] = ax * by - ay * bx;
    }

    /** trimesh's {@code submesh([faces], append=True)}: the faces' vertices in index order, faces renumbered. */
    static MeshModel.Mesh submesh(MeshModel.Mesh m, int[] faces) {
        boolean[] used = new boolean[m.vertexCount()];
        for (int fi : faces) {
            for (int k = 0; k < 3; k++) {
                used[m.f[fi * 3 + k]] = true;
            }
        }
        int[] remap = new int[used.length];
        int n = 0;
        for (int i = 0; i < used.length; i++) {
            remap[i] = used[i] ? n++ : -1;
        }
        MeshModel.Mesh out = new MeshModel.Mesh();
        out.v = new double[n * 3];
        out.uv = m.uv == null ? null : new double[n * 2];
        for (int i = 0; i < used.length; i++) {
            if (used[i]) {
                System.arraycopy(m.v, i * 3, out.v, remap[i] * 3, 3);
                if (out.uv != null) {
                    System.arraycopy(m.uv, i * 2, out.uv, remap[i] * 2, 2);
                }
            }
        }
        out.f = new int[faces.length * 3];
        for (int j = 0; j < faces.length; j++) {
            for (int k = 0; k < 3; k++) {
                out.f[j * 3 + k] = remap[m.f[faces[j] * 3 + k]];
            }
        }
        out.tex = m.tex;
        return out;
    }

    // ------------------------------------------------------------------------------------------------ GLB out

    /** The source's base-colour texture as stored: {mime type, bytes}, or null. */
    static Object[] texture(Path glb) throws IOException {
        ByteBuffer b = ByteBuffer.wrap(Files.readAllBytes(glb)).order(ByteOrder.LITTLE_ENDIAN);
        int jsonLen = b.getInt(12);
        JsonObject gl = JsonParser.parseString(new String(b.array(), 20, jsonLen, StandardCharsets.UTF_8)).getAsJsonObject();
        int binAt = 20 + jsonLen + 8;
        if (!gl.has("materials") || !gl.has("textures") || !gl.has("images")) {
            return null;
        }
        JsonObject mat = gl.getAsJsonArray("materials").get(0).getAsJsonObject();
        if (!mat.has("pbrMetallicRoughness") || !mat.getAsJsonObject("pbrMetallicRoughness").has("baseColorTexture")) {
            return null;
        }
        int ti = mat.getAsJsonObject("pbrMetallicRoughness").getAsJsonObject("baseColorTexture").get("index").getAsInt();
        int ii = gl.getAsJsonArray("textures").get(ti).getAsJsonObject().get("source").getAsInt();
        JsonObject img = gl.getAsJsonArray("images").get(ii).getAsJsonObject();
        JsonObject bv = gl.getAsJsonArray("bufferViews").get(img.get("bufferView").getAsInt()).getAsJsonObject();
        int off = bv.has("byteOffset") ? bv.get("byteOffset").getAsInt() : 0;
        byte[] bytes = Arrays.copyOfRange(b.array(), binAt + off, binAt + off + bv.get("byteLength").getAsInt());
        String mime = img.has("mimeType") ? img.get("mimeType").getAsString() : "image/png";
        return new Object[]{mime, bytes};
    }

    /** A GLB of one textured triangle mesh, laid out as trimesh exports it (indices, positions, UVs, image). */
    static void writeGlb(Path out, MeshModel.Mesh m, Object[] tex) throws IOException {
        int nv = m.vertexCount();
        ByteArrayOutputStream bin = new ByteArrayOutputStream();
        JsonArray views = new JsonArray();
        JsonArray accs = new JsonArray();
        ByteBuffer idx = ByteBuffer.allocate(m.f.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        int maxId = 0;
        for (int id : m.f) {
            idx.putInt(id);
            maxId = Math.max(maxId, id);
        }
        addView(bin, views, idx.array());
        accs.add(accessor(0, 5125, "SCALAR", m.f.length, new double[]{maxId}, new double[]{0}, false));
        ByteBuffer pos = ByteBuffer.allocate(nv * 12).order(ByteOrder.LITTLE_ENDIAN);
        double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
        double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
        for (int i = 0; i < nv * 3; i++) {
            float x = (float) m.v[i];
            pos.putFloat(x);
            lo[i % 3] = Math.min(lo[i % 3], x);
            hi[i % 3] = Math.max(hi[i % 3], x);
        }
        addView(bin, views, pos.array());
        accs.add(accessor(1, 5126, "VEC3", nv, hi, lo, true));
        JsonObject attrs = new JsonObject();
        attrs.addProperty("POSITION", 1);
        boolean textured = m.uv != null && tex != null;
        if (textured) {
            byte[] imgBytes = (byte[]) tex[1];
            addView(bin, views, imgBytes);
            ByteBuffer uv = ByteBuffer.allocate(nv * 8).order(ByteOrder.LITTLE_ENDIAN);
            double[] ulo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            double[] uhi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (int i = 0; i < nv * 2; i++) {
                float x = (float) (i % 2 == 1 ? 1.0 - m.uv[i] : m.uv[i]);   // back to glTF's V
                uv.putFloat(x);
                ulo[i % 2] = Math.min(ulo[i % 2], x);
                uhi[i % 2] = Math.max(uhi[i % 2], x);
            }
            addView(bin, views, uv.array());
            accs.add(accessor(3, 5126, "VEC2", nv, uhi, ulo, true));
            attrs.addProperty("TEXCOORD_0", 2);
        }
        JsonObject prim = new JsonObject();
        prim.add("attributes", attrs);
        prim.addProperty("indices", 0);
        prim.addProperty("mode", 4);
        JsonObject gl = new JsonObject();
        gl.addProperty("scene", 0);
        JsonArray scenes = new JsonArray();
        JsonObject scene = new JsonObject();
        JsonArray sn = new JsonArray();
        sn.add(0);
        scene.add("nodes", sn);
        scenes.add(scene);
        gl.add("scenes", scenes);
        JsonObject asset = new JsonObject();
        asset.addProperty("version", "2.0");
        asset.addProperty("generator", "moddy-house MeshClean");
        gl.add("asset", asset);
        gl.add("accessors", accs);
        JsonObject mesh = new JsonObject();
        mesh.addProperty("name", "GLTF");
        JsonArray prims = new JsonArray();
        prims.add(prim);
        mesh.add("primitives", prims);
        JsonArray meshes = new JsonArray();
        meshes.add(mesh);
        gl.add("meshes", meshes);
        if (textured) {
            prim.addProperty("material", 0);
            JsonArray images = new JsonArray();
            JsonObject im = new JsonObject();
            im.addProperty("bufferView", 2);
            im.addProperty("mimeType", (String) tex[0]);
            images.add(im);
            gl.add("images", images);
            JsonArray textures = new JsonArray();
            JsonObject t = new JsonObject();
            t.addProperty("source", 0);
            textures.add(t);
            gl.add("textures", textures);
            JsonObject pbr = new JsonObject();
            JsonObject bct = new JsonObject();
            bct.addProperty("index", 0);
            pbr.add("baseColorTexture", bct);
            pbr.addProperty("roughnessFactor", 1.0);
            pbr.addProperty("metallicFactor", 0.0);
            JsonObject mat = new JsonObject();
            mat.add("pbrMetallicRoughness", pbr);
            mat.addProperty("doubleSided", true);
            JsonArray mats = new JsonArray();
            mats.add(mat);
            gl.add("materials", mats);
        }
        JsonArray nodes = new JsonArray();
        JsonObject node = new JsonObject();
        node.addProperty("name", "GLTF");
        node.addProperty("mesh", 0);
        nodes.add(node);
        gl.add("nodes", nodes);
        JsonArray buffers = new JsonArray();
        JsonObject buf = new JsonObject();
        buf.addProperty("byteLength", bin.size());
        buffers.add(buf);
        gl.add("buffers", buffers);
        gl.add("bufferViews", views);
        byte[] js = gl.toString().getBytes(StandardCharsets.UTF_8);
        int jsPad = (4 - js.length % 4) % 4;
        int binPad = (4 - bin.size() % 4) % 4;
        int total = 12 + 8 + js.length + jsPad + 8 + bin.size() + binPad;
        ByteBuffer o = ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN);
        o.putInt(0x46546C67).putInt(2).putInt(total);
        o.putInt(js.length + jsPad).putInt(0x4E4F534A).put(js);
        for (int i = 0; i < jsPad; i++) {
            o.put((byte) ' ');
        }
        o.putInt(bin.size() + binPad).putInt(0x004E4942).put(bin.toByteArray());
        for (int i = 0; i < binPad; i++) {
            o.put((byte) 0);
        }
        Path tmp = out.resolveSibling(out.getFileName() + ".tmp");
        Files.write(tmp, o.array());
        Files.move(tmp, out, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void addView(ByteArrayOutputStream bin, JsonArray views, byte[] data) {
        while (bin.size() % 4 != 0) {
            bin.write(0);
        }
        JsonObject v = new JsonObject();
        v.addProperty("buffer", 0);
        v.addProperty("byteOffset", bin.size());
        v.addProperty("byteLength", data.length);
        bin.writeBytes(data);
        views.add(v);
    }

    private static JsonObject accessor(int view, int type, String shape, int count, double[] max, double[] min,
                                       boolean floats) {
        JsonObject a = new JsonObject();
        a.addProperty("componentType", type);
        a.addProperty("type", shape);
        a.addProperty("bufferView", view);
        if (floats) {
            a.addProperty("byteOffset", 0);
        }
        a.addProperty("count", count);
        JsonArray mx = new JsonArray();
        JsonArray mn = new JsonArray();
        for (int i = 0; i < max.length; i++) {
            if (floats) {
                mx.add(max[i]);
                mn.add(min[i]);
            } else {
                mx.add((long) max[i]);
                mn.add((long) min[i]);
            }
        }
        a.add("max", mx);
        a.add("min", mn);
        return a;
    }
}
