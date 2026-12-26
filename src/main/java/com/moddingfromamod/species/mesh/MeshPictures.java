package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.moddingfromamod.config.HelperRoute;

/**
 * The job's named-character picture step ({@code hqmesh.named_picture}): the picture race ({@link MeshPictureRace}),
 * with the server's HTTP and its {@code muse} command, every Muse process it starts counted as the job's, so ending the
 * job ends them too.
 *
 * <p>A helper call, so it follows its route ({@link HelperRoute.Job#MESH_PICTURE}). The race is Ember's alone (a web
 * search and a contact-sheet pick inside {@code muse exec}), so it runs on the route's first Muse step that can be
 * used: {@code muse-subscription} (the sign-in, no key in its environment; with no Magician picks in charge this is the
 * whole route, as it always was) or {@code muse-key} ({@code --api-key-stdin}, the key on its stdin). A route with no
 * usable Muse step (a Claude-only helper pick, or {@code none}) skips the race: the record says why, and the creature
 * is made from the wish's words, as when the race finds no clean picture.
 */
final class MeshPictures {

    private MeshPictures() {
    }

    static MeshPipeline.Picture race(String muse, MeshPipeline.Cancel cancel) {
        return race(muse, cancel, MeshPictureRace.http(), () -> HelperRoute.steps(HelperRoute.Job.MESH_PICTURE, true),
                com.moddingfromamod.agent.MuseExec::key, ProcessBuilder::start);
    }

    static MeshPipeline.Picture race(String muse, MeshPipeline.Cancel cancel, MeshPictureFetch.Http http,
                                     Supplier<List<HelperRoute.Step>> route, Supplier<String> museKey,
                                     MeshDescribe.Starter starter) {
        return new MeshPipeline.Picture() {
            @Override
            public JsonObject find(String name, Path job, MeshPipeline.Cancel c) throws IOException,
                    InterruptedException {
                List<HelperRoute.Step> steps = route.get();
                String key = museKey.get();
                HelperRoute.Step st = HelperRoute.first(steps, museSteps -> raceStep(museSteps, key), null);
                if (st == null) {
                    JsonObject rec = skipped(steps);
                    MeshPictureFetch.write(rec, job.resolve("picture.json"));
                    return rec;
                }
                return MeshPictureRace.namedPicture(name, job, http, museOn(muse, st, key, cancel, starter));
            }

            @Override
            public String failure(JsonObject rec, String name) {
                if (rec.has("skipped")) {
                    return "picture: not searched (" + rec.get("skipped").getAsString() + ")";
                }
                return MeshPictureRace.failure(rec, name);
            }
        };
    }

    /** The Muse step the race runs on: the first usable one of {@code museSteps}, or null when none is. */
    static HelperRoute.Step raceStep(List<HelperRoute.Step> museSteps, String key) {
        for (HelperRoute.Step st : museSteps) {
            if (st == HelperRoute.Step.MUSE_SUBSCRIPTION) {
                return st;
            }
            if (st == HelperRoute.Step.MUSE_KEY && key != null && !key.isBlank()) {
                return st;
            }
        }
        return null;
    }

    /** The record of a race that was not run: why, and the route it read. */
    static JsonObject skipped(List<HelperRoute.Step> steps) {
        JsonObject rec = new JsonObject();
        JsonArray route = new JsonArray();
        steps.forEach(st -> route.add(st.id));
        rec.add("route", route);
        rec.addProperty("skipped", steps.isEmpty() ? HelperRoute.Job.MESH_PICTURE.key() + " is none"
                : "the helper route " + route + " has no Muse step this machine can use");
        rec.add("lanes", new JsonObject());
        return rec;
    }

    /** {@code muse} on {@code step}: no key in its environment; on the key step, {@code --api-key-stdin} and the key
     *  written to its stdin. */
    static MeshPictureEmber.Muse museOn(String muse, HelperRoute.Step step, String key, MeshPipeline.Cancel cancel,
                                        MeshDescribe.Starter starter) {
        boolean onKey = step == HelperRoute.Step.MUSE_KEY;
        return (args, cwd) -> {
            List<String> cmd = new ArrayList<>();
            cmd.add(muse);
            cmd.addAll(args);
            ProcessBuilder pb = new ProcessBuilder(onKey ? MeshDescribe.withKeyOnStdin(cmd) : cmd)
                    .directory(cwd.toFile());
            MeshPipeline.noKeys(pb.environment());
            Process p = starter.start(pb);
            try (OutputStream in = p.getOutputStream()) {
                if (onKey) {
                    in.write(key.getBytes(StandardCharsets.UTF_8));
                }
            }
            cancel.track(p);
            return p;
        };
    }
}
