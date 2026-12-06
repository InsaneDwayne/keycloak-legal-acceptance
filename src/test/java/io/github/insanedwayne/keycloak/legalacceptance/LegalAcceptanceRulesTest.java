package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import io.github.insanedwayne.keycloak.legalacceptance.LegalAcceptanceRules.Change;
import io.github.insanedwayne.keycloak.legalacceptance.LegalAcceptanceRules.Pending;

class LegalAcceptanceRulesTest {

    private static final LocalDate TODAY = LocalDate.of(2027, 3, 1);

    private static final LegalAcceptanceConfig TWO_DOCUMENTS = LegalAcceptanceConfig.parse(Map.of(
            "legalAcceptance.documents", "terms,dpa",
            "legalAcceptance.terms.versions", "2026-09-01,2027-03-01,2028-01-01",
            "legalAcceptance.terms.url", "https://app.example/terms/{version}",
            "legalAcceptance.dpa.versions", "2026-10-01",
            "legalAcceptance.dpa.url", "https://app.example/dpa/{version}"));

    private final Map<String, String> user = new HashMap<>();

    @ParameterizedTest(name = "effective={0} accepted={1} declined={2} -> {3}")
    @CsvSource(nullValues = "-", value = {
        // effective,  accepted,     declined,     prompt
        "-,            -,            -,            false", // nothing in effect yet
        "2027-03-01,   -,            -,            true",  // new user
        "2027-03-01,   2026-09-01,   -,            true",  // accepted an older version
        "2027-03-01,   2027-03-01,   -,            false", // accepted the effective version
        "2027-03-01,   2028-01-01,   -,            false", // accepted a newer version (e.g. removed later)
        "2027-03-01,   -,            2027-03-01,   false", // declined the effective version
        "2027-03-01,   2026-09-01,   2027-03-01,   false", // declined the update
        "2027-03-01,   2026-09-01,   2026-09-01,   true",  // declined an older version, new one in effect
        "2027-03-01,   garbage,      -,            true",  // unreadable accepted value counts as none
    })
    void triggerDecisionTable(String effective, String accepted, String declined, boolean prompt) {
        assertEquals(prompt, LegalAcceptanceRules.needsDecision(effective, accepted, declined));
    }

    @Test
    void newUserIsPromptedForTheFirstDocument() {
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", false)), prompt());
    }

    @Test
    void userWhoAcceptedAnOlderVersionSeesAnUpdate() {
        user.put("legal_terms_accepted_version", "2026-09-01");
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", true)), prompt());
    }

    @Test
    void documentsAreIndependent() {
        // Terms done: the DPA is still open.
        user.put("legal_terms_accepted_version", "2027-03-01");
        assertEquals("dpa", prompt().orElseThrow().document().id());

        // DPA declined: no prompt at sign-in, terms stay accepted.
        user.put("legal_dpa_declined_version", "2026-10-01");
        assertEquals(Optional.empty(), prompt());

        // Terms declined, DPA open: the DPA is asked, the terms are not.
        user.clear();
        user.put("legal_terms_declined_version", "2027-03-01");
        assertEquals("dpa", prompt().orElseThrow().document().id());
    }

    @Test
    void futureVersionsDoNotPromptBeforeTheirDate() {
        user.put("legal_terms_accepted_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");
        assertEquals(Optional.empty(), prompt());
        assertEquals("2028-01-01", LegalAcceptanceRules.toPrompt(TWO_DOCUMENTS, LocalDate.of(2028, 1, 1), user::get)
                .orElseThrow().version());
    }

    @Test
    void applicationInitiatedActionShowsDeclinedDocuments() {
        user.put("legal_terms_accepted_version", "2026-09-01");
        user.put("legal_terms_declined_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");
        assertEquals(Optional.empty(), prompt());
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", true)),
                LegalAcceptanceRules.toShow(TWO_DOCUMENTS, TODAY, user::get));

        user.put("legal_terms_accepted_version", "2027-03-01");
        assertEquals(Optional.empty(), LegalAcceptanceRules.toShow(TWO_DOCUMENTS, TODAY, user::get));
    }

    @ParameterizedTest(name = "{0} {1} with accepted={2} declined={3} -> history={4} accepted={5} declined={6}")
    @CsvSource(nullValues = "-", value = {
        // decision, version,     accepted,    declined,    history, newAccepted, newDeclined
        "ACCEPTED,   2027-03-01,  -,           -,           true,    2027-03-01,  -",
        "ACCEPTED,   2027-03-01,  2026-09-01,  -,           true,    2027-03-01,  -",
        "ACCEPTED,   2027-03-01,  2026-09-01,  2027-03-01,  true,    2027-03-01,  -",          // AIA after decline
        "ACCEPTED,   2027-03-01,  2027-03-01,  -,           false,   2027-03-01,  -",          // double submit
        "ACCEPTED,   2027-03-01,  2028-01-01,  -,           false,   2028-01-01,  -",          // never downgrades
        "DECLINED,   2027-03-01,  2026-09-01,  -,           true,    2026-09-01,  2027-03-01",
        "DECLINED,   2027-03-01,  -,           2026-09-01,  true,    -,           2027-03-01",
        "DECLINED,   2027-03-01,  2026-09-01,  2027-03-01,  false,   2026-09-01,  2027-03-01", // double submit
        "DECLINED,   2027-03-01,  2027-03-01,  -,           false,   2027-03-01,  -",          // already accepted
    })
    void decisionTable(Decision decision, String version, String accepted, String declined,
            boolean history, String newAccepted, String newDeclined) {
        assertEquals(new Change(history, newAccepted, newDeclined),
                LegalAcceptanceRules.apply(decision, version, accepted, declined));
    }

    @Test
    void isOlderTreatsMissingAsOlder() {
        assertTrue(LegalAcceptanceRules.isOlder(null, "2026-09-01"));
        assertTrue(LegalAcceptanceRules.isOlder("2026-08-31", "2026-09-01"));
        assertFalse(LegalAcceptanceRules.isOlder("2026-09-01", "2026-09-01"));
    }

    private Optional<Pending> prompt() {
        return LegalAcceptanceRules.toPrompt(TWO_DOCUMENTS, TODAY, user::get);
    }

    private static LegalDocument document(String id) {
        return TWO_DOCUMENTS.documents().stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
    }
}
