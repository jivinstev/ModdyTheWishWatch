package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

/**
 * The job's named-character picture step ({@code hqmesh.named_picture}): the picture race ({@link MeshPictureRace}),
 * with the server's HTTP and its {@code muse} command, every Muse process it starts counted as the job's, so ending the
 * job ends them too.
 */
final class MeshPictures {

    private MeshPictures() {
    }

    static MeshPipeline.Picture race(String muse, MeshPipeline.Cancel cancel) {
        MeshPictureFetch.Http http = MeshPictureRace.http();
        MeshPictureEmber.Muse tracked = (args, cwd) -> {
            List<String> cmd = new ArrayList<>();
            cmd.add(muse);
            cmd.addAll(args);
            ProcessBuilder pb = new ProcessBuilder(cmd).directory(cwd.toFile());
            MeshPipeline.noKeys(pb.environment());
            Process p = pb.start();
            p.getOutputStream().close();
            cancel.track(p);
            return p;
        };
        return new MeshPipeline.Picture() {
            @Override
            public JsonObject find(String name, Path job, MeshPipeline.Cancel c) throws IOException,
                    InterruptedException {
                return MeshPictureRace.namedPicture(name, job, http, tracked);
            }

            @Override
            public String failure(JsonObject rec, String name) {
                return MeshPictureRace.failure(rec, name);
            }
        };
    }
}
