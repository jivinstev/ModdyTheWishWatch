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
import java.util.function.Supplier;

import com.moddingfromamod.config.HelperRoute;

/**
 * <b>Ember describes the creature's body</b> (the parts step's one model call; a port of
 * {@code seg24f.describe}): how many legs, arms and wings, a tail, legs hidden by clothing, a shell on the back, how it
 * stands. Ember never names a limb; {@link MeshParts} assigns them by logic (docs/MESH_CREATURES.md).
 *
 * <p>Asked with the reference picture the mesh was made from; when the mesh session made none (seen 2026-12-24: a
 * "detailed tiger"), from the wish's words instead. A helper call, so WHO answers and how it is paid is the job's route
 * ({@link HelperRoute.Job#MESH_DESCRIBE}), walked in order:
 * <ul>
 *   <li>{@code muse-subscription}: one {@code muse exec} on the Muse Code sign-in ({@code MUSE_API_KEY}/{@code
 *       META_API_KEY} removed from its environment), held to a JSON schema; an empty answer is asked again, up to
 *       three times in all, 5 s then 10 s later. With no Magician picks in charge (a dedicated server) this is the
 *       whole route, as it always was;</li>
 *   <li>{@code muse-key}: the same call with {@code --api-key-stdin}, the key written to its stdin (never on the
 *       command line);</li>
 *   <li>{@code claude-key} / {@code claude-subscription}: the pinned Haiku on the Claude CLI, one turn with no tools,
 *       the picture in its first message, the schema's fields named in the question.</li>
 * </ul>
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

    /** The Claude step's model: the pinned Haiku every helper job's Claude step runs. */
    static final String HAIKU = com.moddingfromamod.safety.SafetyGrader.HAIKU_PIN;

    /** Starts a process; a test gives recorded answers. */
    public interface Starter {
        Process start(ProcessBuilder pb) throws IOException;
    }

    private final String muse;
    private final String model;
    private final java.util.function.Consumer<Process> started;
    private final Supplier<List<HelperRoute.Step>> route;
    private final Supplier<String> museKey;
    private final Supplier<String> claudeCli;
    private final Starter starter;

    public MeshDescribe() {
        this("muse", MODEL_DEFAULT);
    }

    public MeshDescribe(String museCommand, String model) {
        this(museCommand, model, p -> { });
    }

    /** {@code started} is told of each process as it starts, so the job can end it when the wish stops. */
    public MeshDescribe(String museCommand, String model, java.util.function.Consumer<Process> started) {
        this(museCommand, model, started, () -> HelperRoute.steps(HelperRoute.Job.MESH_DESCRIBE, true),
            com.moddingfromamod.agent.MuseExec::key, com.moddingfromamod.agent.ClaudeCli::resolve, ProcessBuilder::start);
    }

    /**
     * Everything named: the route ({@link HelperRoute#steps}), the Muse key's source, the Claude CLI's path (null: none)
     * and how a process is started.
     */
    MeshDescribe(String museCommand, String model, java.util.function.Consumer<Process> started,
                 Supplier<List<HelperRoute.Step>> route, Supplier<String> museKey, Supplier<String> claudeCli,
                 Starter starter) {
        this.muse = museCommand;
        this.model = model;
        this.started = started;
        this.route = route;
        this.museKey = museKey;
        this.claudeCli = claudeCli;
        this.starter = starter;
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

    /** The {@code muse exec} command line on the API key: {@code --api-key-stdin} right after {@code exec}. */
    static List<String> withKeyOnStdin(List<String> cmd) {
        List<String> out = new ArrayList<>(cmd);
        out.add(out.indexOf("exec") + 1, "--api-key-stdin");
        return out;
    }

    /** The Claude CLI's command line: one turn, the picture in the message, no tool of any kind. */
    static List<String> claudeCommand(String cli) {
        return List.of(cli, "-p", "--input-format", "stream-json", "--output-format", "stream-json", "--verbose",
            "--system-prompt", SYSTEM, "--model", HAIKU, "--tools", "", "--strict-mcp-config", "--setting-sources", "",
            "--disable-slash-commands", "--max-turns", "1", "--permission-mode", "dontAsk", "--effort", "low");
    }

    /** The schema in words, for a model that is not held to it (the Claude step). */
    static String fields() {
        return " The JSON object has exactly these fields: \"legs\", \"arms\", \"wings\" (whole numbers), \"tail\", "
            + "\"legs_hidden_by_clothing\", \"shell_on_back\" (true or false) and \"stands\" (one of \""
            + String.join("\", \"", STANDS) + "\").";
    }

    /** The Claude step's one stream-json user message: the picture (when there is one), then the question. */
    static String claudeMessage(Path img, String who) throws IOException {
        com.google.gson.JsonArray content = new com.google.gson.JsonArray();
        if (img != null) {
            byte[] b = Files.readAllBytes(img);
            JsonObject src = new JsonObject();
            src.addProperty("type", "base64");
            src.addProperty("media_type", mediaType(b));
            src.addProperty("data", java.util.Base64.getEncoder().encodeToString(b));
            JsonObject block = new JsonObject();
            block.addProperty("type", "image");
            block.add("source", src);
            content.add(block);
        }
        JsonObject t = new JsonObject();
        t.addProperty("type", "text");
        t.addProperty("text", prompt(who, img != null) + fields());
        content.add(t);
        JsonObject msg = new JsonObject();
        msg.addProperty("role", "user");
        msg.add("content", content);
        JsonObject line = new JsonObject();
        line.addProperty("type", "user");
        line.add("message", msg);
        return line.toString();
    }

    /** A picture's type from its first bytes (a downloaded reference keeps its own format whatever its name). */
    static String mediaType(byte[] b) {
        if (b.length > 3 && (b[0] & 0xff) == 0xff && (b[1] & 0xff) == 0xd8) {
            return "image/jpeg";
        }
        if (b.length > 4 && b[0] == 'G' && b[1] == 'I' && b[2] == 'F') {
            return "image/gif";
        }
        if (b.length > 12 && b[0] == 'R' && b[1] == 'I' && b[2] == 'F' && b[3] == 'F' && b[8] == 'W' && b[9] == 'E') {
            return "image/webp";
        }
        return "image/png";
    }

    /**
     * The JSON object in the Claude CLI's stream-json {@code result} event, cut from the first '{' to the last '}';
     * null when the run did not succeed or wrote no object.
     */
    static String claudeResult(String jsonl) {
        String last = null;
        for (String l : jsonl.split("\n", -1)) {
            try {
                JsonElement el = JsonParser.parseString(l);
                if (!el.isJsonObject()) {
                    continue;
                }
                JsonObject o = el.getAsJsonObject();
                if ("result".equals(str(o, "type"))) {
                    boolean error = o.has("is_error") && o.get("is_error").isJsonPrimitive()
                        && o.get("is_error").getAsBoolean();
                    last = "success".equals(str(o, "subtype")) && !error ? str(o, "result") : null;
                }
            } catch (RuntimeException ignored) {
                // a line that is not JSON is not the result
            }
        }
        if (last == null) {
            return null;
        }
        int a = last.indexOf('{');
        int b = last.lastIndexOf('}');
        return a < 0 || b < a ? null : last.substring(a, b + 1);
    }

    /** A step's answer, or its failure. */
    private interface Ask {
        JsonObject ask() throws IOException, InterruptedException;
    }

    /** An interrupt carried out of the route's walk. */
    private static final class Stopped extends RuntimeException {
        final InterruptedException interrupt;

        Stopped(InterruptedException interrupt) {
            super(interrupt);
            this.interrupt = interrupt;
        }
    }

    private static JsonObject attempt(Ask a, List<Exception> fails) {
        try {
            return a.ask();
        } catch (IOException | RuntimeException e) {
            fails.add(e);
            return null;
        } catch (InterruptedException e) {
            throw new Stopped(e);
        }
    }

    /**
     * Ask the route's steps in turn ({@link HelperRoute#first}); the first answer wins. With one step tried, its own
     * failure is thrown as it was; with several, one {@link IOException} naming each.
     */
    public JsonObject describe(Path img, String who) throws IOException, InterruptedException {
        List<HelperRoute.Step> steps = route.get();
        Path work = Files.createTempDirectory("describe-");
        Path sp = work.resolve("schema.json");
        Files.writeString(sp, schema());
        List<Exception> fails = new ArrayList<>();
        JsonObject ans;
        try {
            ans = HelperRoute.first(steps, museSteps -> {
                for (HelperRoute.Step st : museSteps) {
                    JsonObject a = attempt(() -> askMuse(st, work, sp, img, who), fails);
                    if (a != null) {
                        return a;
                    }
                }
                return null;
            }, st -> attempt(() -> askClaude(st, work, img, who), fails));
        } catch (Stopped s) {
            throw s.interrupt;
        }
        if (ans != null) {
            return ans;
        }
        if (fails.size() == 1) {
            Exception e = fails.get(0);
            if (e instanceof IOException io) {
                throw io;
            }
            throw (RuntimeException) e;
        }
        if (fails.isEmpty()) {
            throw new IOException("describe: no step of the route " + ids(steps) + " could be asked ("
                + HelperRoute.Job.MESH_DESCRIBE.key() + ")");
        }
        StringBuilder why = new StringBuilder();
        for (Exception e : fails) {
            why.append(why.length() == 0 ? "" : "; ").append(e.getMessage());
        }
        throw new IOException("describe: no answer on " + ids(steps) + " (" + why + ")");
    }

    private static String ids(List<HelperRoute.Step> steps) {
        return steps.stream().map(st -> st.id).toList().toString();
    }

    /** Ember through {@code muse exec}, on the sign-in or the key (up to three times when the answer is empty). */
    JsonObject askMuse(HelperRoute.Step step, Path work, Path sp, Path img, String who)
            throws IOException, InterruptedException {
        String key = null;
        if (step == HelperRoute.Step.MUSE_KEY) {
            key = museKey.get();
            if (key == null || key.isBlank()) {
                throw new IOException("describe: the muse-key step has no MUSE_API_KEY");
            }
        }
        String why = "";
        for (int n = 0; n < 3; n++) {
            if (n > 0) {
                Thread.sleep(5000L * n);
            }
            long t0 = System.nanoTime();
            List<String> cmd = command(work, sp, img, who);
            ProcessBuilder pb = new ProcessBuilder(key != null ? withKeyOnStdin(cmd) : cmd).directory(work.toFile());
            for (String k : Set.of("MUSE_API_KEY", "META_API_KEY")) {
                pb.environment().remove(k);         // the sign-in pays; on the key step the key goes on stdin only
            }
            Path out = work.resolve("out.jsonl");
            Path err = work.resolve("err.txt");
            pb.redirectOutput(out.toFile()).redirectError(err.toFile());
            Process p = starter.start(pb);
            started.accept(p);
            if (key != null) {
                try (var in = p.getOutputStream()) {
                    in.write(key.getBytes(StandardCharsets.UTF_8));
                }
            }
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

    /** The pinned Haiku on the Claude CLI, paid as {@code step} says. */
    JsonObject askClaude(HelperRoute.Step step, Path work, Path img, String who)
            throws IOException, InterruptedException {
        String cli = claudeCli.get();
        if (cli == null || cli.isBlank()) {
            throw new IOException("describe: no Claude CLI for the " + step.id + " step");
        }
        ProcessBuilder pb = new ProcessBuilder(com.moddingfromamod.agent.WindowsArgs.forProcess(claudeCommand(cli)))
            .directory(work.toFile());
        if (!HelperRoute.claudeEnv(step, pb.environment())) {
            throw new IOException("describe: the claude-key step has no ANTHROPIC_API_KEY");
        }
        long t0 = System.nanoTime();
        Path out = work.resolve("claude.jsonl");
        pb.redirectOutput(out.toFile()).redirectError(work.resolve("claude-err.txt").toFile());
        Process p = starter.start(pb);
        started.accept(p);
        try (var in = p.getOutputStream()) {        // the one message, then EOF
            in.write(claudeMessage(img, who).getBytes(StandardCharsets.UTF_8));
            in.write('\n');
        }
        if (!p.waitFor(5, TimeUnit.MINUTES)) {
            p.destroyForcibly();
            throw new IOException("describe: the Claude CLI did not finish in 5 minutes");
        }
        String text = claudeResult(Files.readString(out, StandardCharsets.UTF_8));
        if (text == null) {
            throw new IOException("describe: " + HAIKU + " gave no answer (exit " + p.exitValue() + ")");
        }
        return parse(text, (System.nanoTime() - t0) / 1e9);
    }
}
