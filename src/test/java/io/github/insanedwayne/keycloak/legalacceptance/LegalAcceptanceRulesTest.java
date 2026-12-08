package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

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
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", false, false)), prompt());
    }

    @Test
    void userWhoAcceptedAnOlderVersionSeesAnUpdate() {
        user.put("legal_terms_accepted_version", "2026-09-01");
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", true, false)), prompt());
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
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", true, false)),
                LegalAcceptanceRules.toShow(TWO_DOCUMENTS, TODAY, user::get, false, Set.of()));

        user.put("legal_terms_accepted_version", "2027-03-01");
        assertEquals(Optional.empty(), LegalAcceptanceRules.toShow(TWO_DOCUMENTS, TODAY, user::get, false, Set.of()));
    }

    // --- Accepting ahead: the upcoming version (2028-01-01 for the terms) ---

    @Test
    void applicationInitiatedActionOffersTheUpcomingVersionOnceTheEffectiveOneIsAccepted() {
        user.put("legal_terms_accepted_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");
        assertEquals(Optional.of(new Pending(document("terms"), "2028-01-01", true, true)), show(TODAY, true));
        // Without an announcement window, sign-in doesn't ask early.
        assertEquals(Optional.empty(), show(TODAY, false));
        assertEquals(Optional.empty(), prompt());

        user.put("legal_terms_accepted_version", "2028-01-01");
        assertEquals(Optional.empty(), show(TODAY, true));
    }

    @Test
    void theEffectiveVersionComesBeforeTheUpcomingOne() {
        user.put("legal_terms_accepted_version", "2026-09-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");
        assertEquals(Optional.of(new Pending(document("terms"), "2027-03-01", true, false)), show(TODAY, true));

        // Declined the effective version: offered that one, not the upcoming one.
        user.put("legal_terms_declined_version", "2027-03-01");
        assertEquals("2027-03-01", show(TODAY, true).orElseThrow().version());
        assertEquals(Optional.empty(), LegalAcceptanceRules.acceptableAhead(document("terms"), TODAY, "2026-09-01"));
    }

    @Test
    void everyEffectiveVersionComesBeforeAnyUpcomingOne() {
        // Terms accepted, but the DPA (second in order) is due: the DPA first.
        user.put("legal_terms_accepted_version", "2027-03-01");
        assertEquals(new Pending(document("dpa"), "2026-10-01", false, false), show(TODAY, true).orElseThrow());
    }

    @ParameterizedTest(name = "today={0} accepted={1} -> {2}")
    @CsvSource(nullValues = "-", value = {
        // today,      accepted,    acceptable ahead
        "2027-03-01,   2027-03-01,  2028-01-01",
        "2027-03-01,   2026-09-01,  -",          // effective version not accepted yet
        "2027-03-01,   -,           -",          // new user: the effective version first
        "2027-03-01,   2028-01-01,  -",          // already accepted ahead
        "2028-01-01,   2028-01-01,  -",          // took effect, nothing upcoming
        "2026-08-01,   -,           2026-09-01", // nothing in effect yet: the first version
    })
    void acceptableAheadTable(LocalDate today, String accepted, String expected) {
        assertEquals(Optional.ofNullable(expected), LegalAcceptanceRules.acceptableAhead(document("terms"), today, accepted));
    }

    @ParameterizedTest(name = "announceDays={0} today={1} -> {2}")
    @CsvSource({
        "0,   2027-12-31, false",
        "30,  2027-12-01, false",
        "30,  2027-12-02, true",
        "30,  2027-12-31, true",
        "1,   2027-12-31, true",
        "1,   2027-12-30, false",
    })
    void announcementWindow(int announceDays, LocalDate today, boolean announced) {
        LegalDocument terms = new LegalDocument("terms", document("terms").versions(), "https://a.example", announceDays);
        assertEquals(announced, LegalAcceptanceRules.isAnnounced(terms, "2028-01-01", today));
    }

    @Test
    void signInAsksForTheUpcomingVersionOnlyInsideTheWindow() {
        LegalAcceptanceConfig config = announced(30);
        user.put("legal_terms_accepted_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");

        assertEquals(Optional.empty(), LegalAcceptanceRules.toPrompt(config, LocalDate.of(2027, 12, 1), user::get));
        Pending pending = LegalAcceptanceRules.toPrompt(config, LocalDate.of(2027, 12, 2), user::get).orElseThrow();
        assertEquals("2028-01-01", pending.version());
        assertTrue(pending.isUpcoming());
        assertTrue(pending.isUpdate());
        assertEquals(Optional.of(pending),
                LegalAcceptanceRules.toShow(config, LocalDate.of(2027, 12, 2), user::get, false, Set.of()));
    }

    @Test
    void laterIsNotAskedAgainInTheSameSignIn() {
        LegalAcceptanceConfig config = announced(30);
        LocalDate inWindow = LocalDate.of(2027, 12, 20);
        user.put("legal_terms_accepted_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");

        assertEquals(Optional.empty(), LegalAcceptanceRules.toPrompt(config, inWindow, user::get, Set.of("terms")));
        assertEquals(Optional.empty(), LegalAcceptanceRules.toShow(config, inWindow, user::get, false, Set.of("terms")));
        // The application can still offer it.
        assertEquals("2028-01-01",
                LegalAcceptanceRules.toShow(config, inWindow, user::get, true, Set.of("terms")).orElseThrow().version());
        // The next sign-in asks again.
        assertEquals("2028-01-01", LegalAcceptanceRules.toPrompt(config, inWindow, user::get).orElseThrow().version());
    }

    @Test
    void ignoringTheEarlyPromptIsTheSameAsTodayOnceTheVersionTakesEffect() {
        LegalAcceptanceConfig config = announced(30);
        LocalDate effectiveDate = LocalDate.of(2028, 1, 1);
        user.put("legal_terms_accepted_version", "2027-03-01");
        user.put("legal_dpa_accepted_version", "2026-10-01");
        assertEquals(LegalAcceptanceRules.toPrompt(TWO_DOCUMENTS, effectiveDate, user::get).map(Pending::version),
                LegalAcceptanceRules.toPrompt(config, effectiveDate, user::get).map(Pending::version));
        assertFalse(LegalAcceptanceRules.toPrompt(config, effectiveDate, user::get).orElseThrow().isUpcoming());

        // Accepted ahead: nothing to do on the date.
        user.put("legal_terms_accepted_version", "2028-01-01");
        assertEquals(Optional.empty(), LegalAcceptanceRules.toPrompt(config, effectiveDate, user::get));
    }

    @Test
    void acceptingAheadRemovesAnOldDecline() {
        assertEquals(new Change(true, "2028-01-01", null),
                LegalAcceptanceRules.apply(Decision.ACCEPTED, "2028-01-01", "2027-03-01", "2026-09-01"));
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

    private Optional<Pending> show(LocalDate today, boolean appInitiated) {
        return LegalAcceptanceRules.toShow(TWO_DOCUMENTS, today, user::get, appInitiated, Set.of());
    }

    /** {@link #TWO_DOCUMENTS} with an announcement window for the terms. */
    private static LegalAcceptanceConfig announced(int days) {
        return LegalAcceptanceConfig.parse(Map.of(
                "legalAcceptance.documents", "terms,dpa",
                "legalAcceptance.terms.versions", "2026-09-01,2027-03-01,2028-01-01",
                "legalAcceptance.terms.url", "https://app.example/terms/{version}",
                "legalAcceptance.terms.announceDays", Integer.toString(days),
                "legalAcceptance.dpa.versions", "2026-10-01",
                "legalAcceptance.dpa.url", "https://app.example/dpa/{version}"));
    }

    private Optional<Pending> prompt() {
        return LegalAcceptanceRules.toPrompt(TWO_DOCUMENTS, TODAY, user::get);
    }

    private static LegalDocument document(String id) {
        return TWO_DOCUMENTS.documents().stream().filter(d -> d.id().equals(id)).findFirst().orElseThrow();
    }
}
