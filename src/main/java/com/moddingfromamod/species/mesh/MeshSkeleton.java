package com.moddingfromamod.species.mesh;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * <b>The skeleton sculpt of a mesh creature</b>: one box per moving part instead of the hundreds the mesh fit makes
 * (docs/MESH_CREATURES.md). Ported from the prototype's {@code skeleton.py} and held to it by {@code MeshSkeletonTest}.
 *
 * <p>Each part (a box's {@code part} label: body, head, arm_l, leg_r, wing_l, tail...) keeps only its ROOT box (the
 * first box whose parent is in another part, or none: its name is what the core's anatomy reads), grown to the whole
 * part's bounds, with the root's own pivot and parent. Parents come before children, as the core reads them.
 */
public final class MeshSkeleton {

    private MeshSkeleton() {
    }

    public static JsonObject skeleton(JsonObject sculpt) {
        JsonArray parts = sculpt.getAsJsonArray("parts");
        Map<String, String> label = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            label.put(name(p), p.has("part") ? p.get("part").getAsString() : "body");
        }
        Map<String, JsonObject> roots = new LinkedHashMap<>();
        for (JsonElement e : parts) {
            JsonObject p = e.getAsJsonObject();
            String lab = label.get(name(p));
            String par = parent(p);
            if ((par == null || !lab.equals(label.get(par))) && !roots.containsKey(lab)) {
                roots.put(lab, p);
            }
        }
        List<JsonObject> out = new ArrayList<>();
        for (Map.Entry<String, JsonObject> r : roots.entrySet()) {
            String lab = r.getKey();
            JsonObject root = r.getValue();
            double[] lo = {Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY};
            double[] hi = {Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY};
            for (JsonElement e : parts) {
                JsonObject p = e.getAsJsonObject();
                if (!lab.equals(label.get(name(p)))) {
                    continue;
                }
                JsonArray f = p.getAsJsonArray("from");
                JsonArray t = p.getAsJsonArray("to");
                for (int k = 0; k < 3; k++) {
                    lo[k] = Math.min(lo[k], f.get(k).getAsDouble());
                    hi[k] = Math.max(hi[k], t.get(k).getAsDouble());
                }
            }
            String par = parent(root);
            String parRoot = par != null && roots.containsKey(label.get(par)) ? name(roots.get(label.get(par))) : null;
            JsonObject box = new JsonObject();
            for (Map.Entry<String, JsonElement> kv : root.entrySet()) {
                if (!kv.getKey().equals("from") && !kv.getKey().equals("to") && !kv.getKey().equals("parent")) {
                    box.add(kv.getKey(), kv.getValue().deepCopy());
                }
            }
            box.add("from", vec(lo));
            box.add("to", vec(hi));
            box.addProperty("part", lab);
            if (parRoot != null && !parRoot.equals(name(root))) {
                box.addProperty("parent", parRoot);
            }
            out.add(box);
        }
        Set<String> names = new HashSet<>();
        JsonArray ordered = new JsonArray();
        while (ordered.size() < out.size()) {
            int before = ordered.size();
            for (JsonObject b : out) {
                String n = name(b);
                if (!names.contains(n) && (parent(b) == null || names.contains(parent(b)))) {
                    ordered.add(b);
                    names.add(n);
                }
            }
            if (ordered.size() == before) {
                throw new IllegalArgumentException("the parts' parents form a loop");   // skeleton.py would hang
            }
        }
        JsonObject s = new JsonObject();
        s.add("parts", ordered);
        return s;
    }

    private static String name(JsonObject p) {
        return p.get("name").getAsString();
    }

    private static String parent(JsonObject p) {
        JsonElement e = p.get("parent");
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    /** Numbers are written as doubles; the core reads every coordinate as a double either way. */
    private static JsonArray vec(double[] v) {
        JsonArray a = new JsonArray();
        for (double d : v) {
            a.add(d);
        }
        return a;
    }
}
