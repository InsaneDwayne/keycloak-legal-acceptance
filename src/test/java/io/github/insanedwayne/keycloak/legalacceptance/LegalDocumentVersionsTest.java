package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class LegalDocumentVersionsTest {

    private final LegalDocumentVersions versions = LegalDocumentVersions.parse("2026-09-01,2027-03-01");

    @Test
    void noVersionIsEffectiveBeforeTheFirstDate() {
        assertEquals(Optional.empty(), versions.effective(LocalDate.of(2026, 8, 31)));
    }

    @Test
    void aVersionIsEffectiveFromItsDate() {
        assertEquals(Optional.of("2026-09-01"), versions.effective(LocalDate.of(2026, 9, 1)));
        assertEquals(Optional.of("2026-09-01"), versions.effective(LocalDate.of(2027, 2, 28)));
        assertEquals(Optional.of("2027-03-01"), versions.effective(LocalDate.of(2027, 3, 1)));
    }

    @Test
    void theNewestPastVersionStaysEffectiveAfterwards() {
        assertEquals(Optional.of("2027-03-01"), versions.effective(LocalDate.of(2030, 1, 1)));
    }

    @Test
    void theUpcomingVersionIsTheOldestFutureOne() {
        LegalDocumentVersions three = LegalDocumentVersions.parse("2027-03-01,2026-09-01,2028-01-01");
        assertEquals(Optional.of("2026-09-01"), three.upcoming(LocalDate.of(2026, 8, 31)));
        assertEquals(Optional.of("2027-03-01"), three.upcoming(LocalDate.of(2026, 9, 1)));
        assertEquals(Optional.of("2027-03-01"), three.upcoming(LocalDate.of(2027, 2, 28)));
        assertEquals(Optional.of("2028-01-01"), three.upcoming(LocalDate.of(2027, 3, 1)));
        assertEquals(Optional.empty(), three.upcoming(LocalDate.of(2028, 1, 1)));
    }

    @Test
    void inputOrderDoesNotMatter() {
        LegalDocumentVersions unsorted = LegalDocumentVersions.parse(" 2027-03-01 , 2025-01-01,2026-09-01,");
        assertEquals(List.of("2025-01-01", "2026-09-01", "2027-03-01"), unsorted.all());
        assertEquals(Optional.of("2026-09-01"), unsorted.effective(LocalDate.of(2026, 12, 6)));
    }

    @Test
    void duplicatesAreIgnored() {
        assertEquals(List.of("2026-09-01"), LegalDocumentVersions.parse("2026-09-01,2026-09-01").all());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", ",", " , "})
    void noVersionsIsInvalid(String value) {
        assertThrows(IllegalArgumentException.class, () -> LegalDocumentVersions.parse(value));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "2026-9-1",
        "2026-02-30",
        "2026-13-01",
        "01.09.2026",
        "v1",
        "2026-09-01;2027-03-01",
        "2026-09-01,latest",
    })
    void anInvalidEntryInvalidatesTheWholeList(String value) {
        assertThrows(IllegalArgumentException.class, () -> LegalDocumentVersions.parse(value));
    }

    @Test
    void tryParseVersionIsEmptyForAnythingElse() {
        assertEquals(Optional.of(LocalDate.of(2026, 9, 1)), LegalDocumentVersions.tryParseVersion("2026-09-01"));
        assertEquals(Optional.empty(), LegalDocumentVersions.tryParseVersion(null));
        assertEquals(Optional.empty(), LegalDocumentVersions.tryParseVersion("yes"));
    }
}
