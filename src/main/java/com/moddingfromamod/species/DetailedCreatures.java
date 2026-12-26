package com.moddingfromamod.species;

import com.google.gson.JsonObject;
import com.moddingfromamod.world.Bases;

import java.util.Optional;
import java.util.UUID;

/**
 * <b>A maker of detailed creatures</b>: what {@code sculpt_creature} hands a creature to when the player asked for
 * one in high quality ({@code quality: "high"}) — from the Magician's agent, the Builder's "Detail: Detailed" or the
 * Apprentice's "a really detailed dragon". Moddy has its own ({@code species/mesh/MeshMaker}: a 3D model made on the
 * player's own Muse Code subscription, docs/MESH_CREATURES.md), used when the Magician is on with Muse Code and no
 * plug-in registered one; a plug-in's maker comes first. With none, every creature is the ordinary fast sculpt and the
 * tool's reply says high quality is not available here.
 *
 * <p><b>A documented extension point</b> ({@code docs/EXTENDING.md}, "{@code DetailedCreatures}"), read with
 * {@code first}.
 *
 * <p>The player <b>waits</b> for the detailed creature: there is no stand-in made first and swapped later. So a maker
 * tells the player what it is doing through {@link Progress} as it goes, and the wish's bar shows those steps instead
 * of the plan's while it works, then goes back to the plan when it answers.
 */
public interface DetailedCreatures {

    /**
     * Make this creature detailed, or say {@link Answer#notHandled()} to have the ordinary fast sculpt made instead.
     *
     * <p>Called on a thread of its own, never the server thread, and may take minutes; the core waits at most
     * {@link DetailedSculpt#MAX_WAIT_MS} and gives up early when the wish is stopped (then {@link Progress#stopped()}
     * turns true; stop working). An exception or a {@code null} answer is read as "not handled".
     *
     * @param ask      what the fast sculpt would have been made from
     * @param progress where to say what you are doing, as you do it
     */
    Answer make(Ask ask, Progress progress);

    /**
     * What a detailed creature is made from: what the fast sculpt receives.
     *
     * @param player    who wished it
     * @param wish      the wish it is part of, or {@code null} outside a wish (a test)
     * @param words     the wish's own words (typed words, or a Builder make's {@code Builder: …} line)
     * @param character the named character the wish is about, when there is one ("" for an invented creature or a
     *                  real animal: "a really detailed wolf" is a wolf made from the words, not a character called
     *                  Wolf)
     * @param id        the creature's id ({@code frog_knight}); the answer is made under this id, whatever it says
     * @param name      the name shown above it
     * @param where     where it was aimed, locked when the wish was made, or {@code null}
     * @param sculpt    a copy of the whole fast sculpt the call carried (its parts, kits, palette, scale, stats):
     *                  a reference to start from, never needed
     */
    record Ask(UUID player, UUID wish, String words, String character, String id, String name, Bases.Pos where,
               JsonObject sculpt) {
        public Ask {
            words = words == null ? "" : words;
            character = character == null ? "" : character;
            id = id == null ? "" : id;
            name = name == null ? "" : name;
            sculpt = sculpt == null ? new JsonObject() : sculpt.deepCopy();
        }
    }

    /**
     * The maker's answer: not handled (make the fast one), or the detailed shape. The shape is given as
     * {@code sculpt_creature} arguments, and only its shape keys are read ({@link DetailedSculpt#SHAPE_KEYS}:
     * {@code parts}, {@code kits}, {@code palette}, {@code scale}); everything else (the id, the name, where it lands,
     * its stats, powers and voice) stays what the call said. The shape is then built exactly as a fast sculpt is,
     * with every rule and limit the tool has.
     *
     * <p>A maker that hangs only a few bones of its creature gives those as {@code parts} and the whole shape as
     * {@link DetailedSculpt#FULL_SHAPE}, which the carrier, its hit boxes, seat, name plate and movement are decided
     * from; never hung, and not held to the 64 parts a rig hangs.
     */
    final class Answer {
        private final JsonObject shape;
        private final String note;

        private Answer(JsonObject shape, String note) {
            this.shape = shape;
            this.note = note == null ? "" : note;
        }

        /** Not this one: the ordinary fast sculpt is made, and the tool says it could not make it detailed. */
        public static Answer notHandled() {
            return new Answer(null, "");
        }

        /** The detailed shape, as {@code sculpt_creature} arguments (only the shape keys are read). */
        public static Answer made(JsonObject shape) {
            return new Answer(shape == null ? null : shape.deepCopy(), "");
        }

        /**
         * {@link #made} with a line for the agent that asked (never shown to the player), e.g. what was left out.
         */
        public static Answer made(JsonObject shape, String noteForAgent) {
            return new Answer(shape == null ? null : shape.deepCopy(), noteForAgent);
        }

        public boolean handled() {
            return shape != null;
        }

        public Optional<JsonObject> shape() {
            return shape == null ? Optional.empty() : Optional.of(shape.deepCopy());
        }

        public String note() {
            return note;
        }
    }

    /**
     * Where a maker says what it is doing. Any thread, as often as it likes (each call replaces the last). What it
     * says is shown to a child, so it passes the same text check as everything else the child reads; words that do
     * not pass are replaced by the core's own for that point.
     */
    interface Progress {

        /**
         * Say what is happening now: {@code words} for the player ("Sculpting your dragon in 3D..."; blank: the core's
         * own words for that point, {@link DetailedSculpt#defaultWords}) and {@code fraction}, 0 to 1, how far through
         * the whole detailed creature. A fraction never moves the bar backwards.
         */
        void step(String words, double fraction);

        /** Say it in the core's own words for that point ({@link DetailedSculpt#defaultWords}). */
        default void step(double fraction) {
            step("", fraction);
        }

        /** True once the wish was stopped or the core stopped waiting: stop working, nothing more will be shown. */
        boolean stopped();
    }

    /** The maker: a plug-in's, else Moddy's own when detailed creatures are on here, else none. */
    static Optional<DetailedCreatures> provider() {
        Optional<DetailedCreatures> p = com.moddingfromamod.plugin.Plugins.shared().first(DetailedCreatures.class);
        if (p.isPresent()) {
            return p;
        }
        return com.moddingfromamod.species.mesh.MeshMaker.available()
                ? Optional.of(com.moddingfromamod.species.mesh.MeshMaker.SHARED) : Optional.empty();
    }
}
