package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class LegalAcceptanceConfigTest {

    @Test
    void parsesOneDocument() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms",
                "legalAcceptance.terms.versions", "2026-09-01,2027-03-01",
                "legalAcceptance.terms.url", "https://app.example/legal/terms?version={version}",
                "legalAcceptance.privacyUrl", "https://app.example/legal/privacy"));

        assertEquals(List.of(), config.problems());
        assertEquals(1, config.documents().size());
        LegalDocument terms = config.documents().get(0);
        assertEquals("terms", terms.id());
        assertEquals(List.of("2026-09-01", "2027-03-01"), terms.versions().all());
        assertEquals("https://app.example/legal/terms?version=2027-03-01", terms.url("2027-03-01"));
        assertEquals("https://app.example/legal/privacy", config.privacyUrl());
    }

    @Test
    void announceDaysDefaultsToZero() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms,dpa",
                "legalAcceptance.terms.versions", "2026-09-01",
                "legalAcceptance.terms.url", "https://app.example/terms",
                "legalAcceptance.terms.announceDays", " 30 ",
                "legalAcceptance.dpa.versions", "2026-09-01",
                "legalAcceptance.dpa.url", "https://app.example/dpa"));
        assertEquals(List.of(), config.problems());
        assertEquals(30, config.documents().get(0).announceDays());
        assertEquals(0, config.documents().get(1).announceDays());
    }

    @Test
    void anInvalidAnnounceDaysOnlyTurnsOffAskingEarly() {
        for (String days : List.of("-1", "two weeks", "1.5", "99999")) {
            LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                    "legalAcceptance.documents", "terms",
                    "legalAcceptance.terms.versions", "2026-09-01",
                    "legalAcceptance.terms.url", "https://app.example/terms",
                    "legalAcceptance.terms.announceDays", days));
            assertEquals(1, config.documents().size(), days);
            assertEquals(0, config.documents().get(0).announceDays(), days);
            assertEquals(1, config.problems().size(), days);
            assertTrue(config.problems().get(0).startsWith("legalAcceptance.terms.announceDays"), days);
        }
    }

    @Test
    void attributeNamesArePerDocument() {
        LegalDocument terms = new LegalDocument("terms", LegalDocumentVersions.parse("2026-09-01"), "https://a.example");
        assertEquals("legal_terms_accepted_version", terms.acceptedAttribute());
        assertEquals("legal_terms_declined_version", terms.declinedAttribute());
        assertEquals("legal_terms_history", terms.historyAttribute());

        LegalDocument dpa = new LegalDocument("data-processing", terms.versions(), "https://a.example");
        assertEquals("legal_data_processing_history", dpa.historyAttribute());
    }

    @Test
    void aSecondDocumentOnlyNeedsItsOwnSettings() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms, dpa",
                "legalAcceptance.terms.versions", "2026-09-01",
                "legalAcceptance.terms.url", "https://app.example/legal/terms?version={version}",
                "legalAcceptance.dpa.versions", "2027-01-01",
                "legalAcceptance.dpa.url", "https://app.example/legal/dpa/{version}"));

        assertEquals(List.of(), config.problems());
        assertEquals(List.of("terms", "dpa"), config.documents().stream().map(LegalDocument::id).toList());
        assertEquals("https://app.example/legal/dpa/2027-01-01", config.documents().get(1).url("2027-01-01"));
        assertNull(config.privacyUrl());
    }

    @Test
    void aBrokenDocumentIsLeftOutAndReported() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms,dpa,cookies,Bad_Id",
                "legalAcceptance.terms.versions", "2026-09-01",
                "legalAcceptance.terms.url", "https://app.example/legal/terms",
                "legalAcceptance.dpa.versions", "2027-01-32",
                "legalAcceptance.dpa.url", "https://app.example/legal/dpa",
                "legalAcceptance.cookies.versions", "2027-01-01"));

        assertEquals(List.of("terms"), config.documents().stream().map(LegalDocument::id).toList());
        assertEquals(3, config.problems().size(), config.problems().toString());
        assertTrue(config.problems().get(0).startsWith("legalAcceptance.dpa.versions"));
        assertTrue(config.problems().get(1).startsWith("legalAcceptance.cookies.url"));
        assertTrue(config.problems().get(2).contains("Bad_Id"));
    }

    @Test
    void linksMustBeAbsoluteHttpUrls() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms",
                "legalAcceptance.terms.versions", "2026-09-01",
                "legalAcceptance.terms.url", "javascript:alert(1)",
                "legalAcceptance.privacyUrl", "/legal/privacy"));

        assertEquals(List.of(), config.documents());
        assertNull(config.privacyUrl());
        assertEquals(2, config.problems().size(), config.problems().toString());
    }

    @Test
    void emptyConfigHasNoDocumentsAndNoProblems() {
        assertEquals(LegalAcceptanceConfig.EMPTY, LegalAcceptanceConfig.parse(null));
        assertEquals(LegalAcceptanceConfig.EMPTY, LegalAcceptanceConfig.parse(Map.of()));
        assertEquals(LegalAcceptanceConfig.EMPTY,
                LegalAcceptanceConfig.parse(Map.of("legalAcceptance.privacyUrl", "https://a.example")));
        assertEquals(LegalAcceptanceConfig.EMPTY, LegalAcceptanceConfig.parse(Map.of("legalAcceptance.documents", " ")));
    }

    @Test
    void otherRealmAttributesAreIgnored() {
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms",
                "legalAcceptance.terms.versions", "2026-09-01",
                "legalAcceptance.terms.url", "https://app.example/terms",
                "terms.versions", "not-a-date",
                "adminEventsExpiration", "2592000"));
        assertEquals(List.of(), config.problems());
        assertEquals(1, config.documents().size());
    }
}
