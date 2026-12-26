package com.moddingfromamod.species.mesh;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import com.google.gson.JsonObject;
import com.moddingfromamod.reference.CharacterLinks;

/**
 * <b>A named character's reference picture, found once and kept</b> (docs/MESH_CREATURES.md, "Reuse and forget"). Wraps
 * the job's picture step: a character whose kept picture is linked ({@link CharacterLinks#pictureFor}) gets that
 * picture at once and no search runs; otherwise the search runs, and the clean picture it finds is kept and linked for
 * the next wish. Forgetting the character deletes the kept picture, so the next wish searches again.
 */
final class MeshKeptPicture implements MeshPipeline.Picture {

    /** The record's key that says the picture was the kept one (no search ran). */
    static final String KEPT = "kept";

    private final MeshPipeline.Picture search;

    MeshKeptPicture(MeshPipeline.Picture search) {
        this.search = search;
    }

    @Override
    public JsonObject find(String name, Path job, MeshPipeline.Cancel cancel) throws IOException, InterruptedException {
        Optional<Path> kept = CharacterLinks.pictureFor(name);
        if (kept.isPresent()) {
            Files.createDirectories(job);
            Path ref = job.resolve("kept_picture.png");
            Files.copy(kept.get(), ref, StandardCopyOption.REPLACE_EXISTING);
            JsonObject rec = new JsonObject();
            rec.addProperty("ref", ref.toString());
            rec.addProperty("won", KEPT);
            rec.addProperty("picture_s", 0.0);
            rec.addProperty(KEPT, true);
            return rec;
        }
        JsonObject rec = search.find(name, job, cancel);
        if (search.failure(rec, name) == null && rec.has("ref")) {
            CharacterLinks.keepPicture(name, Path.of(rec.get("ref").getAsString()));
        }
        return rec;
    }

    @Override
    public String failure(JsonObject rec, String name) {
        return rec.has(KEPT) ? null : search.failure(rec, name);
    }
}
