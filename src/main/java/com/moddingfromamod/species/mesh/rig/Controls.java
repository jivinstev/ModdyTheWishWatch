package com.moddingfromamod.species.mesh.rig;

import com.google.gson.*;

import java.nio.file.*;
import java.util.*;

/**
 * Negative controls: deliberately broken copies of the core's own builder species, each expected to be caught by
 * name -- and two that are EXPECTED TO PASS because the game itself copes, which proves the instrument is measuring
 * the game rather than our expectation of it.
 */
final class Controls {
    record Ctl(String name, String species, String expectKind, String expectBone, String why,
               java.util.function.Consumer<JsonArray> breakIt) { }

    static JsonObject part(JsonArray parts, String name) {
        for (var e : parts) if (e.getAsJsonObject().get("name").getAsString().equals(name)) return e.getAsJsonObject();
        throw new IllegalArgumentException("no part " + name);
    }

    static void shift(JsonObject p, int axis, float d) {
        for (String k : new String[]{"from", "to", "pivot"}) if (p.has(k)) {
            var a = p.getAsJsonArray(k);
            a.set(axis, new JsonPrimitive(a.get(axis).getAsFloat() + d));
        }
    }

    static JsonArray vec(float x, float y, float z) {
        var a = new JsonArray(); a.add(x); a.add(y); a.add(z); return a;
    }

    static float f(JsonObject p, String k, int i) {
        if (!p.has(k) && k.equals("pivot")) {   // no pivot: use the box's middle on that axis
            return (f(p, "from", i) + f(p, "to", i)) / 2f;
        }
        return p.getAsJsonArray(k).get(i).getAsFloat();
    }

    static List<Map<String, Object>> run(JsonArray rows, Path dir) throws Exception {
        Map<String, Path> species = new HashMap<>();
        for (var el : rows) {
            var r = el.getAsJsonObject();
            if (r.get("set").getAsString().equals("control_species"))
                species.put(r.get("creature").getAsString(), Paths.get(r.get("path").getAsString()));
        }
        List<Ctl> ctls = List.of(
            new Ctl("leg_pivot_at_foot", "lion", "none", "legL",
                "legL's pivot moved to the bottom of its foot. EXPECTED TO PASS: RigLocomotion turns a leg about RigAnatomy's hip "
                + "(the top of the box), never about the bone's pivot, and the walk drops the clip's legL keys.",
                ps -> { var p = part(ps, "legL"); p.add("pivot", vec(f(p, "pivot", 0), f(p, "from", 1), f(p, "pivot", 2))); }),
            new Ctl("arm_pivot_at_hand", "person", "joint_gap", "armR",
                "armR pivoted at the bottom of its hand instead of the shoulder: the attack clip turns armR about its pivot, "
                + "so the arm swings round its fist and leaves the shoulder.",
                ps -> { var p = part(ps, "armR"); var h = part(ps, "handR");
                        float low = Math.min(f(p, "from", 1), f(h, "from", 1));
                        p.add("pivot", vec(f(p, "pivot", 0), low, f(p, "pivot", 2))); }),
            new Ctl("wing_floating", "eagle", "floating_limb", "wingL",
                "wingL left unparented and moved 2 px further out from the body: it touches nothing at rest.",
                ps -> { var p = part(ps, "wingL"); p.remove("parent"); var body = part(ps, "body");
                        float lo = Math.min(f(p, "from", 0), f(p, "to", 0)), hi = Math.max(f(p, "from", 0), f(p, "to", 0));
                        float blo = Math.min(f(body, "from", 0), f(body, "to", 0)), bhi = Math.max(f(body, "from", 0), f(body, "to", 0));
                        // put its inner edge exactly 2 px clear of the body's side
                        shift(p, 0, (lo + hi) / 2f >= (blo + bhi) / 2f ? (bhi + 2f) - lo : (blo - 2f) - hi); }),
            new Ctl("claw_root_by_tilted_arm", "person", "left_behind", "clawR",
                "handR renamed clawR and made a ROOT beside armR, and armR tilted 10 deg about Z: SculptLimbAdoption skips a "
                + "rotated carrier (`!on.rotated()`), so the claw is not adopted and the attack swings the arm away from it.",
                ps -> { var a = part(ps, "armR"); a.add("rotation", vec(0, 0, 10));
                        var h = part(ps, "handR"); h.remove("parent"); h.addProperty("name", "clawR"); }),
            new Ctl("tail_segment_unchained", "t_rex", "none", "tail2",
                "tail2 unparented (not chained to tail). EXPECTED TO PASS: RigAnatomy takes every top-level 'tail' box as a "
                + "segment and RigLocomotion composes them as a chain (F_i = F_(i-1) o turn(joint_i)), so it still follows.",
                ps -> part(ps, "tail2").remove("parent")),
            new Ctl("tail_segment_unchained_misnamed", "t_rex", "left_behind", "spine_end",
                "tail2 unparented AND renamed spine_end: not a tail by name, nothing moves it, and its carrier (the tail) swings away.",
                ps -> { var p = part(ps, "tail2"); p.remove("parent"); p.addProperty("name", "spine_end"); })
        );
        List<Map<String, Object>> out = new ArrayList<>();
        Path evalDir = dir.resolve("eval");
        Files.createDirectories(evalDir);
        for (Ctl c : ctls) {
            Path src = species.get(c.species());
            if (src == null) {
                continue;   // a manifest without the control species (e.g. a small proof run): no controls
            }
            var spec = JsonParser.parseString(Files.readString(src)).getAsJsonObject();
            c.breakIt().accept(spec.getAsJsonArray("parts"));
            spec.addProperty("control", c.name());
            spec.addProperty("control_why", c.why());
            Path saved = dir.resolve(c.name() + ".json");
            Files.writeString(saved, new GsonBuilder().setPrettyPrinting().create().toJson(spec));
            // evaluated as if stored where the species is (its species.json gives the archetype), clips = CreatureFiles.animations()
            var res = RigEval.evaluate("control", c.name(), c.species(), src, evalDir, spec);
            @SuppressWarnings("unchecked") var v = (Map<String, Object>) res.get("verdict");
            @SuppressWarnings("unchecked") var recs = (List<Map<String, Object>>) v.get("problem_records");
            boolean caught = false;
            for (var r : recs) if (r.get("kind").equals(c.expectKind()) && r.get("bone").equals(c.expectBone())) caught = true;
            boolean pass = c.expectKind().equals("none") ? (Boolean) v.get("ok") : caught;
            out.add(RigEval.mapOf("control", c.name(), "species", c.species(), "expect", c.expectKind() + " on " + c.expectBone(),
                    "why", c.why(), "as_expected", pass, "problems", v.get("problems"), "game_valid", res.get("game_valid"),
                    "file", saved.toString()));
        }
        return out;
    }
}

final class Summary {
    @SuppressWarnings("unchecked")
    static Map<String, Object> build(List<Map<String, Object>> rows, List<Map<String, Object>> controls) {
        Map<String, int[]> bySetArm = new TreeMap<>();
        Map<String, int[]> validBySetArm = new TreeMap<>();
        Map<String, Set<String>> kinds = new HashMap<>();
        Map<String, Integer> kindEvents = new HashMap<>();
        List<String> errors = new ArrayList<>();
        List<Object> controlSpecies = new ArrayList<>();
        int ctlOk = 0, ctlN = 0;
        for (var r : rows) {
            String key = r.get("set") + "/" + r.get("arm");
            String id = key + "/" + r.get("creature");
            if (r.containsKey("error")) { errors.add(id + ": " + r.get("error")); continue; }
            boolean ok = (Boolean) r.get("ok");
            int[] c = bySetArm.computeIfAbsent(key, k -> new int[2]);
            c[1]++; if (ok) c[0]++;
            var gv = (Map<String, Object>) r.get("game_valid");
            int[] g = validBySetArm.computeIfAbsent(key, k -> new int[2]);
            g[1]++; if (gv != null && (Boolean) gv.get("ok")) g[0]++;
            for (String which : new String[]{"problem_records", "warning_records"}) {
                for (var pr : (List<Map<String, Object>>) r.get(which)) {
                    String role = String.valueOf(pr.get("role"));
                    if (role.startsWith("clip:")) role = "clip arm/head";
                    String kk = (which.startsWith("warning") ? "(warning) " : "") + pr.get("kind") + " / " + role
                            + ("floating_limb".equals(pr.get("kind")) ? "" : " / " + pr.get("motion"));
                    kinds.computeIfAbsent(kk, k -> new TreeSet<>()).add(id);
                    kindEvents.merge(kk, 1, Integer::sum);
                }
            }
            if (r.get("set").equals("control_species")) {
                ctlN++; if (ok) ctlOk++;
                else controlSpecies.add(RigEval.mapOf("creature", r.get("creature"), "problems", r.get("problems")));
            }
        }
        List<Map.Entry<String, Set<String>>> ks = new ArrayList<>(kinds.entrySet());
        ks.sort((a, b) -> b.getValue().size() - a.getValue().size());
        List<Object> top = new ArrayList<>();
        List<Object> topProblems = new ArrayList<>();
        for (var k : ks) {
            long inRef = k.getValue().stream().filter(x -> x.startsWith("control_species/")).count();
            long outRef = k.getValue().size() - inRef;
            var row = RigEval.mapOf("kind", k.getKey(), "sculpts", k.getValue().size(),
                    "sculpts_excluding_reference_species", outRef, "reference_species_with_it", inRef,
                    "occurrences", kindEvents.get(k.getKey()),
                    "examples", k.getValue().stream().filter(x -> !x.startsWith("control_species/")).limit(4).toList(),
                    "reference_examples", k.getValue().stream().filter(x -> x.startsWith("control_species/")).limit(4).toList());
            top.add(row);
            if (!k.getKey().startsWith("(warning)")) topProblems.add(row);
        }
        Map<String, Object> passes = new LinkedHashMap<>();
        bySetArm.forEach((k, v) -> passes.put(k, v[0] + "/" + v[1]));
        Map<String, Object> valid = new LinkedHashMap<>();
        validBySetArm.forEach((k, v) -> valid.put(k, v[0] + "/" + v[1]));
        List<Object> ctl = new ArrayList<>();
        for (var c : controls) ctl.add(RigEval.mapOf("control", c.get("control"), "expect", c.get("expect"),
                "as_expected", c.get("as_expected"), "problems", c.get("problems")));
        Map<String, int[]> ember = new TreeMap<>();
        Map<String, int[]> dropped = new TreeMap<>();
        for (var r : rows) {
            if (r.containsKey("error")) continue;
            String key = r.get("set") + "/" + r.get("arm");
            if (r.get("drawn_by_ember") != null) {
                int[] e = ember.computeIfAbsent(r.get("set") + " drawn_by_ember=" + r.get("drawn_by_ember"), k -> new int[2]);
                e[1]++; if ((Boolean) r.get("ok")) e[0]++;
            }
            var gv = (Map<String, Object>) r.get("game_valid");
            int[] d = dropped.computeIfAbsent(key, k -> new int[2]);
            int lost = ((Number) gv.get("parts_raw")).intValue() - ((Number) gv.get("parts_kept")).intValue();
            d[0] += lost; if (lost > 0) d[1]++;
        }
        Map<String, Object> emberOut = new LinkedHashMap<>();
        ember.forEach((k, v) -> emberOut.put(k, v[0] + "/" + v[1]));
        Map<String, Object> dropOut = new LinkedHashMap<>();
        dropped.forEach((k, v) -> dropOut.put(k, v[0] + " parts dropped in " + v[1] + " sculpts"));
        Map<String, Object> report = new LinkedHashMap<>();
        report.put("animation_ok_by_set_arm", passes);
        report.put("animation_ok_by_drawn_by_ember", emberOut);
        report.put("parse_parts_dropped_by_set_arm", dropOut);
        report.put("game_valid_by_set_arm", valid);
        report.put("control_species_pass", ctlOk + "/" + ctlN);
        report.put("control_species_failures", controlSpecies);
        report.put("negative_controls", ctl);
        report.put("top_problem_kinds", topProblems.subList(0, Math.min(10, topProblems.size())));
        report.put("top_kinds_with_warnings", top.subList(0, Math.min(15, top.size())));
        report.put("errors", errors);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("report", report);
        out.put("all_problem_kinds", top);
        out.put("sculpts", rows);
        out.put("controls", controls);
        return out;
    }
}
