package com.moddingfromamod.species.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * {@link MeshDescribe}, the parts step's one Ember call, as {@code seg24f.describe} makes it: the same question (about
 * the picture, or about the wish's words when there is none), the same command line, and the answer read out of
 * the {@code muse exec --json} stream. No model is called here: {@code describe-stream-fox.jsonl} is a REAL stream,
 * recorded 2026-12-25 from this class's own command ("a red fox", no picture; Ember answered in 4.3 s), cut to its
 * answer events and the run's start and end.
 */
class MeshDescribeTest {

    @Test
    void theQuestionIsThePrototypes() {
        String p = MeshDescribe.prompt("a giant tortoise", true);
        assertTrue(p.startsWith("The attached image shows a giant tortoise. Describe its body as built: how many legs"));
        assertTrue(p.endsWith("Ears, horns, hair and spikes are none of these. Answer with the JSON only."));
        String w = MeshDescribe.prompt("a detailed tiger", false);
        assertTrue(w.startsWith("The creature is a detailed tiger, as people usually picture it. Describe its body"));
        assertEquals(p.substring(p.indexOf(" Describe")), w.substring(w.indexOf(" Describe")));
    }

    @Test
    void thePictureGoesOnTheCommandLineOnlyWhenThereIsOne() {
        MeshDescribe d = new MeshDescribe();
        Path work = Path.of("/w");
        List<String> with = d.command(work, work.resolve("schema.json"), Path.of("/w/reference.png"), "a fox");
        List<String> without = d.command(work, work.resolve("schema.json"), null, "a fox");
        assertEquals(List.of("muse", "exec", "--json", "--trust-workspace", "--workspace", "/w", "--model",
            "muse-ember-1.0", "--reasoning-effort", "low", "--disable-reminders", "--disable-web-tools", "--image",
            "/w/reference.png", "--preset", "empty", "--no-foreign-personal-context", "-c",
            "run.system_prompt=\"You describe the body plans of creatures in pictures. Answer with JSON only.\"",
            "--output-schema", "/w/schema.json"), with.subList(0, with.size() - 1));
        assertFalse(without.contains("--image"));
        assertEquals(with.size() - 2, without.size());
        assertTrue(without.get(without.size() - 1).startsWith("The creature is a fox"));
    }

    @Test
    void theSchemaHoldsTheAnswerToItsSevenFields() {
        JsonObject s = JsonParser.parseString(MeshDescribe.schema()).getAsJsonObject();
        assertEquals(7, s.getAsJsonArray("required").size());
        assertFalse(s.get("additionalProperties").getAsBoolean());
        assertEquals(5, s.getAsJsonObject("properties").getAsJsonObject("stands").getAsJsonArray("enum").size());
    }

    @Test
    void theAnswerIsReadFromARecordedStream() throws IOException {
        String stream = Files.readString(MeshModelTest.res("describe-stream-fox.jsonl"));
        String text = MeshDescribe.answerText(stream);
        assertEquals("{\"legs\": 4, \"arms\": 0, \"wings\": 0, \"tail\": true, \"legs_hidden_by_clothing\": false, "
            + "\"shell_on_back\": false, \"stands\": \"on all fours\"}", text, "the deltas only, not the final echo");
        JsonObject ans = MeshDescribe.parse(text, 4.2985);
        assertEquals(4.3, ans.get("seconds").getAsDouble());
        MeshDescribe.Desc d = MeshDescribe.Desc.of(ans);
        assertEquals(new MeshDescribe.Desc(4, 0, 0, true, false, false, "on all fours"), d);
        assertEquals("quadruped", MeshParts.planOf(d));
    }

    @Test
    void anEmptyAnswerIsNoAnswer() {
        assertNull(MeshDescribe.answerText(""));
        assertNull(MeshDescribe.answerText("not json\n{\"payload_type\":\"run.output.delta\",\"payload\":{\"text\":\"\"}}"));
        assertEquals("{\"a\": 1}", MeshDescribe.answerText(
            "{\"payload_type\":\"run.output.delta\",\"payload\":{\"delta\":\"ok {\\\"a\\\": 1} done\"}}"));
    }

    @Test
    void anAnswerMissingAFieldIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> MeshDescribe.parse("{\"legs\": 4}", 1.0));
        assertThrows(IllegalArgumentException.class, () -> MeshDescribe.Desc.of(JsonParser.parseString(
            "{\"legs\": 2.5, \"arms\": 0, \"wings\": 0, \"tail\": true, \"legs_hidden_by_clothing\": false, "
                + "\"shell_on_back\": false, \"stands\": \"on all fours\"}").getAsJsonObject()));
        assertThrows(IllegalArgumentException.class, () -> MeshDescribe.Desc.of(JsonParser.parseString(
            "{\"legs\": 2, \"arms\": 0, \"wings\": 0, \"tail\": true, \"legs_hidden_by_clothing\": false, "
                + "\"shell_on_back\": false, \"stands\": \"hops\"}").getAsJsonObject()));
    }
}
