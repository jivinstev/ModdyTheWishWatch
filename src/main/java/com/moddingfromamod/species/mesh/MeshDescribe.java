package com.moddingfromamod.species.mesh;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * <b>Ember describes the creature's body</b> (the parts step's one model call; a port of
 * {@code seg24f.describe}): how many legs, arms and wings, a tail, legs hidden by clothing, a shell on the back, how it
 * stands. Ember never names a limb; {@link MeshParts} assigns them by logic (docs/MESH_CREATURES.md).
 *
 * <p>Asked with the reference picture the mesh was made from; when the mesh session made none (seen 2026-12-24: a
 * "detailed tiger"), from the wish's words instead. One {@code muse exec} call on the server's subscription (any
 * {@code MUSE_API_KEY}/{@code META_API_KEY} is removed from its environment), held to a JSON schema; an empty answer
 * is asked again, up to three times in all, 5 s then 10 s later.
 */
public class MeshDescribe {

    static final String MODEL_DEFAULT = "muse-ember-1.0";
    static final String SYSTEM = "You describe the body plans of creatures in pictures. Answer with JSON only.";
    static final List<String> STANDS = List.of("upright on two legs", "on all fours", "slithers", "swims", "flies");

    /** What the parts step reads of the answer. */
    public record Desc(int legs, int arms, int wings, boolean tail, boolean legsHidden, boolean shell, String stands) {

        /** The answer's fields, refused when one is missing or of the wrong kind (the schema Ember was held to). */
        public static Desc of(JsonObject o) {
            return new Desc(integer(o, "legs"), integer(o, "arms"), integer(o, "wings"), bool(o, "tail"),
                bool(o, "legs_hidden_by_clothing"), bool(o, "shell_on_back"), stands(o));
        }

        private static int integer(JsonObject o, String k) {
            JsonElement e = o.get(k);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isNumber()) {
                throw new IllegalArgumentException("describe: '" + k + "' is not a number: " + e);
            }
            double v = e.getAsDouble();
            if (v != Math.rint(v)) {
                throw new IllegalArgumentException("describe: '" + k + "' is not a whole number: " + e);
            }
            return (int) v;
        }

        private static boolean bool(JsonObject o, String k) {
            JsonElement e = o.get(k);
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isBoolean()) {
                throw new IllegalArgumentException("describe: '" + k + "' is not true or false: " + e);
            }
            return e.getAsBoolean();
        }

        private static String stands(JsonObject o) {
            JsonElement e = o.get("stands");
            if (e == null || !e.isJsonPrimitive() || !e.getAsJsonPrimitive().isString()
                || !STANDS.contains(e.getAsString())) {
                throw new IllegalArgumentException("describe: 'stands' is not one of " + STANDS + ": " + e);
            }
            return e.getAsString();
        }
    }

    private final String muse;
    private final String model;
    private final java.util.function.Consumer<Process> started;

    public MeshDescribe() {
        this("muse", MODEL_DEFAULT);
    }

    public MeshDescribe(String museCommand, String model) {
        this(museCommand, model, p -> { });
    }

    /** {@code started} is told of each {@code muse exec} as it starts, so the job can end it when the wish stops. */
    public MeshDescribe(String museCommand, String model, java.util.function.Consumer<Process> started) {
        this.muse = museCommand;
        this.model = model;
        this.started = started;
    }

    /** The schema the answer is held to ({@code --output-schema}). */
    static String schema() {
        return "{\"type\": \"object\", \"additionalProperties\": false, \"required\": [\"legs\", \"arms\", \"wings\", "
            + "\"tail\", \"legs_hidden_by_clothing\", \"shell_on_back\", \"stands\"], \"properties\": {\"legs\": "
            + "{\"type\": \"integer\"}, \"arms\": {\"type\": \"integer\"}, \"wings\": {\"type\": \"integer\"}, \"tail\": "
            + "{\"type\": \"boolean\"}, \"legs_hidden_by_clothing\": {\"type\": \"boolean\"}, \"shell_on_back\": "
            + "{\"type\": \"boolean\"}, \"stands\": {\"type\": \"string\", \"enum\": [\"upright on two legs\", "
            + "\"on all fours\", \"slithers\", \"swims\", \"flies\"]}}}";
    }

    /** The question: about the picture when there is one, else about the creature as its words name it. */
    static String prompt(String who, boolean picture) {
        String lead = picture ? "The attached image shows " + who + "."
            : "The creature is " + who + ", as people usually picture it.";
        return lead + " Describe its body as built: how many legs it stands on (count legs hidden "
            + "under a dress or robe too), how many arms, how many wings, whether it has a tail (hair, capes and spines "
            + "are not tails), whether clothing (a long dress, a robe) hides its legs, whether it carries a shell on its "
            + "back, and how it stands. Ears, horns, hair and spikes are none of these. Answer with the JSON only.";
    }

    /** The {@code muse exec} command line, run in {@code work}. */
    List<String> command(Path work, Path schemaFile, Path img, String who) {
        List<String> cmd = new ArrayList<>(List.of(muse, "exec", "--json", "--trust-workspace", "--workspace",
            work.toString(), "--model", model, "--reasoning-effort", "low", "--disable-reminders", "--disable-web-tools"));
        if (img != null) {
            cmd.add("--image");
            cmd.add(img.toString());
        }
        cmd.addAll(List.of("--preset", "empty", "--no-foreign-personal-context", "-c",
            "run.system_prompt=\"" + SYSTEM + "\"", "--output-schema", schemaFile.toString(), prompt(who, img != null)));
        return cmd;
    }

    /**
     * The answer's text: the {@code run.output.delta} events of {@code muse exec --json}, joined, cut from the first
     * '{' to the last '}'. Null when there is no object in it (an empty answer).
     */
    static String answerText(String stdout) {
        StringBuilder text = new StringBuilder();
        for (String line : stdout.split("\n", -1)) {
            JsonObject e;
            try {
                JsonElement el = JsonParser.parseString(line);
                if (!el.isJsonObject()) {
                    continue;
                }
                e = el.getAsJsonObject();
            } catch (RuntimeException ex) {
                continue;
            }
            if (e.has("payload_type") && "run.output.delta".equals(e.get("payload_type").getAsString())) {
                JsonObject pl = e.has("payload") && e.get("payload").isJsonObject() ? e.getAsJsonObject("payload")
                    : new JsonObject();
                String t = str(pl, "text");
                if (t == null || t.isEmpty()) {
                    t = str(pl, "delta");
                }
                text.append(t == null ? "" : t);
            }
        }
        int a = text.indexOf("{");
        int b = text.lastIndexOf("}");
        if (a < 0) {
            return null;
        }
        return text.substring(a, b + 1);
    }

    private static String str(JsonObject o, String k) {
        JsonElement e = o.get(k);
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    /**
     * Parse and check an answer; it gains {@code seconds} (the call's time, to 0.1 s) as {@code describe.json} keeps it.
     */
    static JsonObject parse(String text, double seconds) {
        JsonObject ans = JsonParser.parseString(text).getAsJsonObject();
        Desc.of(ans);
        ans.addProperty("seconds", new BigDecimal(seconds).setScale(1, RoundingMode.HALF_EVEN).doubleValue());
        return ans;
    }

    /** Ask Ember (up to three times when the answer comes back empty). */
    public JsonObject describe(Path img, String who) throws IOException, InterruptedException {
        Path work = Files.createTempDirectory("describe-");
        Path sp = work.resolve("schema.json");
        Files.writeString(sp, schema());
        String why = "";
        for (int n = 0; n < 3; n++) {
            if (n > 0) {
                Thread.sleep(5000L * n);
            }
            long t0 = System.nanoTime();
            ProcessBuilder pb = new ProcessBuilder(command(work, sp, img, who)).directory(work.toFile());
            for (String k : Set.of("MUSE_API_KEY", "META_API_KEY")) {
                pb.environment().remove(k);
            }
            Path out = work.resolve("out.jsonl");
            Path err = work.resolve("err.txt");
            pb.redirectOutput(out.toFile()).redirectError(err.toFile());
            Process p = pb.start();
            started.accept(p);
            if (!p.waitFor(10, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                throw new IOException("describe: muse exec did not finish in 10 minutes");
            }
            String stdout = Files.readString(out, StandardCharsets.UTF_8);
            String text = answerText(stdout);
            if (text != null) {
                return parse(text, (System.nanoTime() - t0) / 1e9);
            }
            List<String> lines = Files.readAllLines(err, StandardCharsets.UTF_8);
            lines.removeIf(String::isBlank);
            why = lines.isEmpty() ? "exit " + p.exitValue() + ", " + stdout.length() + " bytes out"
                : lines.get(lines.size() - 1);
        }
        throw new IOException("describe: empty answer three times (" + why.substring(0, Math.min(300, why.length())) + ")");
    }
}
