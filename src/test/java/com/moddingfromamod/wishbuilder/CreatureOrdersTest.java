package com.moddingfromamod.wishbuilder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** #452: typed words that tell a creature already in the world what to do, and the wishes that are not that. */
class CreatureOrdersTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "make that golem fight the zombies|golem||zombies|false",
        "make Goliath guard me|goliath|guard||false",
        "my wolf attacks the skeleton|wolf||skeleton|true",
        "make the iron golem fight zombies|iron golem||zombies|false",
        "tell my wolf to follow me|wolf|pet||true",
        "make that golem stay here|golem|stays||false",
        "can you make the wolf be friendly|wolf|friendly||false",
        "make Rex protect me now|rex|guard||false",
        "make the wolf fight me|wolf||me|false",
        "that zombie goes after the skeletons|zombie||skeletons|false",
        "make the golem guard my house|golem|guard||false",
    })
    void readsAnOrder(String text, String who, String act, String foe, boolean his) {
        assertEquals(new CreatureOrders.Order(who, act == null ? "" : act, foe == null ? "" : foe, his),
                CreatureOrders.read(text));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "a wolf that fights zombies",          // a new creature
        "make a wolf that fights zombies",
        "make me a guard dog",
        "make it fight the zombies",           // "it" is his last make: the re-wish reader's
        "make my dragon bigger",               // not an order the Builder gives a game mob
        "goliath fights zombies",              // nothing says it is one already there
        "fight",
        "",
    })
    void isNotAnOrder(String text) {
        assertNull(CreatureOrders.read(text), text);
    }

    @Test
    void aFoeOfMoreThanThreeWordsIsNotRead() {
        assertNull(CreatureOrders.read("make the wolf fight the big scary green zombie things"));
    }
}
