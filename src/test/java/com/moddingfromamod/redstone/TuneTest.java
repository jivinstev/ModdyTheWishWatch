package com.moddingfromamod.redstone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class TuneTest {

    @Test
    void namedNotesBecomeNoteBlockPitches() {
        // a note block's 0 is F#3: C4 is 6, G4 13, A4 15, the octave up F#5 is 24
        Tune t = Tune.parse("C4 C4 G4 G4 A4 A4 G4:2");
        assertTrue(t.ok(), t.why());
        assertEquals(List.of(List.of(6), List.of(6), List.of(13), List.of(13), List.of(15), List.of(15), List.of(13)),
                t.beats(), "a held last note adds nothing after it");
        assertEquals(List.of(6, 13, 15), t.pitches());
        assertEquals(7, t.notes());
    }

    @Test
    void heldNotesRestsAndChords() {
        Tune t = Tune.parse("C4:2 - E4+G4 c4");
        assertTrue(t.ok(), t.why());
        assertEquals(List.of(List.of(6), List.of(), List.of(), List.of(10, 13), List.of(6)), t.beats());
    }

    @Test
    void sharpsFlatsAndOctaveMoves() {
        assertEquals(Tune.parse("F#4").beats(), Tune.parse("Gb4").beats());
        // written too low, it is moved up by whole octaves
        assertEquals(List.of(List.of(6)), Tune.parse("C2").beats());
        // too high: down
        assertEquals(List.of(List.of(18)), Tune.parse("C7").beats(), "too high: down to C5");
        // two octaves exactly fit, from wherever they start
        assertTrue(Tune.parse("C4 C6").ok());
        assertFalse(Tune.parse("C4 D6").ok(), "wider than a note block plays");
    }

    @Test
    void noteBlockNumbersAreKeptAsWritten() {
        Tune t = Tune.parse("0 12 24");
        assertEquals(List.of(List.of(0), List.of(12), List.of(24)), t.beats());
        assertFalse(Tune.parse("25").ok());
        assertFalse(Tune.parse("C4 12").ok(), "not names and numbers mixed");
    }

    @Test
    void whatIsNotATuneSaysWhy() {
        assertFalse(Tune.parse("").ok());
        assertFalse(Tune.parse("- - -").ok());
        assertTrue(Tune.parse("H4").why().contains("not a note"));
        assertTrue(Tune.parse("C4:0").why().contains("held"));
        assertFalse(Tune.parse("C4 ".repeat(Tune.MAX_BEATS + 1)).ok());
    }

    @Test
    void happyBirthdayFits() {
        Tune t = Tune.parse("G4 G4 A4:2 G4:2 C5:2 B4:4 G4 G4 A4:2 G4:2 D5:2 C5:4 G4 G4 G5:2 E5:2 C5:2 B4:2 A4:4 "
                + "F5 F5 E5:2 C5:2 D5:2 C5:4");
        assertTrue(t.ok(), t.why());
        assertEquals(25, t.notes());
        assertTrue(t.pitches().size() <= 25);
    }
}
