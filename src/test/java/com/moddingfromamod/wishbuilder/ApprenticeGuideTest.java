package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** #3043 A7(b): which typed words ask what to do next. The same cases hold the Python twin (tools/test-apprentice-guide.py). */
class ApprenticeGuideTest {

    @Test
    void theWholeWishAsksWhatToDoNextOrItIsNotTheGuides() throws Exception {
        JsonObject cases;
        try (var in = ApprenticeGuideTest.class.getResourceAsStream("/apprentice/guide-asks.json")) {
            cases = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        List<String> wrong = new ArrayList<>();
        cases.getAsJsonArray("asks").forEach(w -> {
            if (!ApprenticeGuide.asks(w.getAsString())) {
                wrong.add("asks: " + w.getAsString());
            }
        });
        cases.getAsJsonArray("not").forEach(w -> {
            if (ApprenticeGuide.asks(w.getAsString())) {
                wrong.add("not: " + w.getAsString());
            }
        });
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }
}
