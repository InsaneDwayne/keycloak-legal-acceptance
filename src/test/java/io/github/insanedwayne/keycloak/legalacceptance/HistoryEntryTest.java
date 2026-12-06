package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class HistoryEntryTest {

    @Test
    void formatsAsVersionedSemicolonList() {
        assertEquals("v1;2026-09-01;accepted;de;1788220800",
                HistoryEntry.of("2026-09-01", Decision.ACCEPTED, Locale.GERMAN, 1788220800L).format());
        assertEquals("v1;2027-03-01;declined;en;1803859200",
                HistoryEntry.of("2027-03-01", Decision.DECLINED, Locale.ENGLISH, 1803859200L).format());
    }

    @Test
    void localeIsALanguageTag() {
        assertEquals("v1;2026-09-01;accepted;pt-BR;0",
                HistoryEntry.of("2026-09-01", Decision.ACCEPTED, Locale.of("pt", "BR"), 0).format());
        assertEquals("v1;2026-09-01;accepted;und;0",
                HistoryEntry.of("2026-09-01", Decision.ACCEPTED, null, 0).format());
    }

    @Test
    void parsesWhatItFormats() {
        HistoryEntry entry = new HistoryEntry("2026-09-01", Decision.DECLINED, "de", 1788220800L);
        assertEquals(Optional.of(entry), HistoryEntry.parse(entry.format()));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "",
        "v2;2026-09-01;accepted;de;1",
        "v1;2026-09-01;accepted;de",
        "v1;2026-09-01;maybe;de;1",
        "v1;2026-9-1;accepted;de;1",
        "v1;2026-09-01;accepted;de;soon",
        "v1;2026-09-01;accepted;de;1;extra",
    })
    void otherValuesAreNotEntries(String value) {
        assertEquals(Optional.empty(), HistoryEntry.parse(value));
    }

    @Test
    void rejectsValuesThatWouldBreakTheFormat() {
        assertThrows(IllegalArgumentException.class, () -> new HistoryEntry("2026-09-01", Decision.ACCEPTED, "d;e", 0));
        assertThrows(IllegalArgumentException.class, () -> new HistoryEntry("latest", Decision.ACCEPTED, "de", 0));
        assertThrows(IllegalArgumentException.class, () -> new HistoryEntry("2026-09-01", Decision.ACCEPTED, "de", -1));
    }
}
