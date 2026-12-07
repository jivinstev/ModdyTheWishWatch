package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

/** #3043 A7: "take me to my castle". The same cases hold the Python twin (tools/test-apprentice-visit.py). */
class ApprenticeVisitTest {

    @Test
    void theWholeWishAsksToGoToOneOfHisThings() throws Exception {
        JsonObject cases;
        try (var in = ApprenticeVisitTest.class.getResourceAsStream("/apprentice/visit-asks.json")) {
            cases = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        }
        List<String> wrong = new ArrayList<>();
        cases.getAsJsonObject("asks").entrySet().forEach(e -> {
            String got = ApprenticeVisit.target(e.getKey());
            if (!Objects.equals(got, e.getValue().getAsString())) {
                wrong.add("asks: " + e.getKey() + " -> " + got);
            }
        });
        cases.getAsJsonArray("not").forEach(w -> {
            if (ApprenticeVisit.target(w.getAsString()) != null) {
                wrong.add("not: " + w.getAsString() + " -> " + ApprenticeVisit.target(w.getAsString()));
            }
        });
        JsonObject places = cases.getAsJsonObject("places");   // #401: a place that is not his
        places.getAsJsonObject("asks").entrySet().forEach(e -> {
            String got = ApprenticeVisit.placeTarget(e.getKey());
            if (!Objects.equals(got, e.getValue().getAsString())) {
                wrong.add("places asks: " + e.getKey() + " -> " + got);
            }
        });
        places.getAsJsonArray("not").forEach(w -> {
            if (ApprenticeVisit.placeTarget(w.getAsString()) != null) {
                wrong.add("places not: " + w.getAsString() + " -> " + ApprenticeVisit.placeTarget(w.getAsString()));
            }
        });
        assertTrue(wrong.isEmpty(), String.join("\n", wrong));
    }

    @Test
    void hisWordsNameABuildingAsHeSpellsIt() {
        assertTrue(ApprenticeVisit.names("castle", "Castle"));
        assertTrue(ApprenticeVisit.names("castel", "Castle"), "one letter off");
        assertTrue(ApprenticeVisit.names("tower", "Big Tower"), "a word of its name");
        assertTrue(ApprenticeVisit.names("big red tower", "Tower"), "its whole name inside his words");
        assertTrue(ApprenticeVisit.names("treehouses", "Treehouse"));
        assertFalse(ApprenticeVisit.names("castle", "Big Tower"));
        assertFalse(ApprenticeVisit.names("cat", "Car"), "short words must match exactly");
        assertFalse(ApprenticeVisit.names("", "Castle"));
    }
}
