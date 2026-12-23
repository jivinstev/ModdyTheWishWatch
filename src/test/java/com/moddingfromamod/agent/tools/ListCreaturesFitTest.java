package com.moddingfromamod.agent.tools;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;

import com.moddingfromamod.agent.tools.ListCreaturesTool.Row;
import org.junit.jupiter.api.Test;

/** Which creatures a plan's reply keeps when a crowded world does not fit: the ones this wish may be about. */
class ListCreaturesFitTest {
    @Test
    void theCreatureInHandThenHisOwnThenTheNewestAreKeptInTheListsOwnOrder() {
        List<Row> rows = List.of(new Row("stranger-old", 3, 1), new Row("his-old-one", 2, 2), new Row("stranger-new", 3, 9),
                new Row("in-hand-now", 0, 0));
        assertEquals(List.of("his-old-one", "stranger-new", "in-hand-now"),
                ListCreaturesTool.fitting(rows, 36).stream().map(Row::text).toList());
        assertEquals(List.of("in-hand-now"), ListCreaturesTool.fitting(rows, 15).stream().map(Row::text).toList());
    }

    @Test
    void everythingIsKeptWhenItFitsAndTheLimitIsBytes() {
        List<Row> rows = new ArrayList<>(List.of(new Row("é", 3, 0), new Row("é", 3, 0)));
        assertEquals(2, ListCreaturesTool.fitting(rows, Integer.MAX_VALUE).size());
        assertEquals(1, ListCreaturesTool.fitting(rows, 3).size(), "é is two bytes; two equal rows are still two");
    }
}
