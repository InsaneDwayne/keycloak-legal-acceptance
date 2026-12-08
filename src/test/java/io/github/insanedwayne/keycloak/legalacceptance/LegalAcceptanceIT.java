package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Signs in through Keycloak's login pages against a Keycloak with the packaged
 * JAR installed, as started by {@code integration-tests/compose.yaml}.
 *
 * <p>Dates are computed in UTC, like the extension does, so the tests assume
 * the test runner and Keycloak share a clock.
 */
class LegalAcceptanceIT {

    private static final String REALM = "legal-acceptance-it";
    private static final String CLIENT = "it-app";
    private static final String REDIRECT_URI = "http://localhost/it-callback";
    private static final String PASSWORD = "correct-horse-battery";
    private static final String ACTION = "/realms/" + REALM + "/authentication/required-actions/" + LegalAcceptanceRequiredActionFactory.ID;
    private static final AtomicInteger USER_COUNT = new AtomicInteger();

    private static final String KEYCLOAK_URL = env("KEYCLOAK_URL", "http://localhost:8080").replaceAll("/+$", "");
    private static final KeycloakAdmin ADMIN = new KeycloakAdmin(KEYCLOAK_URL,
            env("KEYCLOAK_ADMIN", "admin"), env("KEYCLOAK_ADMIN_PASSWORD", "admin"));

    private static final LocalDate TODAY = LocalDate.now(ZoneOffset.UTC);
    private static final String LAST_YEAR = TODAY.minusYears(1).toString();
    private static final String YESTERDAY = TODAY.minusDays(1).toString();
    private static final String TOMORROW = TODAY.plusDays(1).toString();

    @BeforeAll
    static void createRealm() throws InterruptedException {
        ADMIN.awaitStarted(Duration.ofMinutes(3));
        ADMIN.delete("/realms/" + REALM);
        assertEquals(201, ADMIN.post("/realms", Map.of(
                "realm", REALM,
                "enabled", true,
                "internationalizationEnabled", true,
                "supportedLocales", List.of("en", "de"),
                "defaultLocale", "en",
                "eventsEnabled", true,
                "enabledEventTypes", List.of("LOGIN", "CUSTOM_REQUIRED_ACTION", "CUSTOM_REQUIRED_ACTION_ERROR"))).status());

        // Show the plugin's attributes in the admin API without declaring them.
        ObjectNode profile = (ObjectNode) ADMIN.get("/realms/" + REALM + "/users/profile").json();
        profile.put("unmanagedAttributePolicy", "ADMIN_VIEW");
        assertEquals(200, ADMIN.put("/realms/" + REALM + "/users/profile", profile).status());

        assertEquals(201, ADMIN.post("/realms/" + REALM + "/clients", Map.of(
                "clientId", CLIENT,
                "publicClient", true,
                "standardFlowEnabled", true,
                "redirectUris", List.of(REDIRECT_URI))).status());

        // Newer Keycloak versions register the action with the realm on their own.
        ADMIN.post("/realms/" + REALM + "/authentication/register-required-action", Map.of(
                "providerId", LegalAcceptanceRequiredActionFactory.ID, "name", "Accept legal documents"));
        ObjectNode action = (ObjectNode) ADMIN.get(ACTION).json();
        action.put("enabled", true);
        action.put("defaultAction", true);
        assertEquals(204, ADMIN.put(ACTION, action).status());
    }

    @AfterAll
    static void deleteRealm() {
        ADMIN.delete("/realms/" + REALM);
    }

    @Test
    void actionIsInstalled() {
        JsonNode action = ADMIN.get(ACTION).json();
        assertEquals("Accept legal documents", action.path("name").asText());
        assertTrue(action.path("enabled").asBoolean());
    }

    /** A configuration error never locks anyone out: the document is skipped and a warning logged. */
    @Test
    void invalidConfigDoesNotPrompt() {
        putConfig(Map.of(
                "legalAcceptance.documents", "terms",
                "legalAcceptance.terms.versions", YESTERDAY + ",2026-02-30",
                "legalAcceptance.terms.url", "https://app.example/legal/terms"));
        assertSignedIn(signIn(browser(), createUser(), "en"));
    }

    /** Scenario 1: a new user sees the page in their language, accepts, and gets in. */
    @Test
    void newUserAccepts() {
        useVersions(LAST_YEAR + "," + YESTERDAY);
        String user = createUser();
        Browser browser = browser();

        Browser.Page page = signIn(browser, user, "de");
        assertLegalPage(page, YESTERDAY);
        assertTrue(page.contains("Allgemeine Geschäftsbedingungen"), page.body());
        assertTrue(page.contains("Bitte lesen und akzeptieren Sie"), "intro for new users");
        assertTrue(page.contains("https://app.example/legal/terms?version=" + YESTERDAY), "versioned link");
        assertTrue(page.contains("https://app.example/legal/privacy"), "privacy link");
        assertTrue(page.contains("id=\"kc-decline\""), "decline button");

        assertSignedIn(decide(browser, page, "accept"));

        Map<String, List<String>> attributes = attributes(user);
        assertEquals(List.of(YESTERDAY), attributes.get("legal_terms_accepted_version"));
        assertNull(attributes.get("legal_terms_declined_version"));
        List<String> history = attributes.get("legal_terms_history");
        assertEquals(1, history.size(), history.toString());
        HistoryEntry entry = HistoryEntry.parse(history.get(0)).orElseThrow();
        assertEquals(new HistoryEntry(YESTERDAY, Decision.ACCEPTED, "de", entry.epochSeconds()), entry);
        assertTrue(Math.abs(entry.epochSeconds() - System.currentTimeMillis() / 1000) < 300, "timestamp is now");

        assertSignedIn(signIn(browser(), user, "en"));
        assertEventDetails(user, "accepted", YESTERDAY);
    }

    /** Scenario 2: declining is recorded, the sign-in continues, and the next sign-in doesn't ask. */
    @Test
    void declineDoesNotBlockAndIsNotAskedAgain() {
        useVersions(YESTERDAY);
        String user = createUser();

        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "en");
        assertLegalPage(page, YESTERDAY);
        assertTrue(page.contains("you can still sign in"), "decline hint");
        assertSignedIn(decide(browser, page, "decline"));

        Map<String, List<String>> attributes = attributes(user);
        assertNull(attributes.get("legal_terms_accepted_version"));
        assertEquals(List.of(YESTERDAY), attributes.get("legal_terms_declined_version"));
        assertEquals(List.of(Decision.DECLINED), decisions(attributes));

        assertSignedIn(signIn(browser(), user, "en"));
        assertEquals(1, attributes(user).get("legal_terms_history").size());
    }

    /** Scenario 3: a version taking effect today asks users who accepted the previous one again. */
    @Test
    void newVersionPromptsAgain() {
        useVersions(LAST_YEAR);
        String user = createUser();
        assertSignedIn(signInAndDecide(user, "accept"));

        useVersions(LAST_YEAR + "," + TODAY);
        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "en");
        assertLegalPage(page, TODAY.toString());
        assertTrue(page.contains("Our terms of service changed on"), "intro for updates");
        assertSignedIn(decide(browser, page, "accept"));

        Map<String, List<String>> attributes = attributes(user);
        assertEquals(List.of(TODAY.toString()), attributes.get("legal_terms_accepted_version"));
        assertEquals(List.of(Decision.ACCEPTED, Decision.ACCEPTED), decisions(attributes));
    }

    /** Scenario 4: a version dated tomorrow doesn't prompt yet. */
    @Test
    void futureVersionDoesNotPromptYet() {
        useVersions(YESTERDAY);
        String user = createUser();
        assertSignedIn(signInAndDecide(user, "accept"));

        useVersions(YESTERDAY + "," + TOMORROW);
        assertSignedIn(signIn(browser(), user, "en"));

        // Only future versions: new users aren't asked either.
        useVersions(TOMORROW);
        assertSignedIn(signIn(browser(), createUser(), "en"));
    }

    /** Scenario 5: after a decline, the application starts the action and the user accepts. */
    @Test
    void applicationInitiatedActionAfterDecline() {
        useVersions(YESTERDAY);
        String user = createUser();
        Browser browser = browser();
        assertSignedIn(decide(browser, signIn(browser, user, "en"), "decline"));

        // Cancelling records nothing.
        Browser.Page page = browser.get(authUrl("en") + "&kc_action=" + LegalAcceptanceRequiredActionFactory.ID);
        assertLegalPage(page, YESTERDAY);
        assertTrue(page.contains("id=\"kc-cancel\""), "cancel button");
        assertFalse(page.contains("id=\"kc-decline\""), "no decline button");
        assertSignedIn(browser.post(page.formAction("kc-legal-acceptance-form"), Browser.form("cancel-aia", "true")));
        assertEquals(1, attributes(user).get("legal_terms_history").size());

        page = browser.get(authUrl("en") + "&kc_action=" + LegalAcceptanceRequiredActionFactory.ID);
        assertLegalPage(page, YESTERDAY);
        assertSignedIn(decide(browser, page, "accept"));

        Map<String, List<String>> attributes = attributes(user);
        assertEquals(List.of(YESTERDAY), attributes.get("legal_terms_accepted_version"));
        assertNull(attributes.get("legal_terms_declined_version"));
        assertEquals(List.of(Decision.ACCEPTED, Decision.DECLINED), decisions(attributes).stream().sorted().toList());
    }

    /** Scenario 6: submitting the same decision twice adds one history entry. */
    @Test
    void doubleSubmitAddsOneEntry() {
        useVersions(YESTERDAY);
        String user = createUser();
        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "en");
        assertLegalPage(page, YESTERDAY);

        String action = page.formAction("kc-legal-acceptance-form");
        Map<String, String> form = Browser.form("decision", "accept", "document", "terms", "version", YESTERDAY);
        assertSignedIn(browser.post(action, form));
        browser.post(action, form);

        assertEquals(List.of(Decision.ACCEPTED), decisions(attributes(user)));
    }

    /** A stale form (another version took effect since it was shown) records nothing. */
    @Test
    void staleVersionIsNotRecorded() {
        useVersions(YESTERDAY);
        String user = createUser();
        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "en");

        page = browser.post(page.formAction("kc-legal-acceptance-form"),
                Browser.form("decision", "accept", "document", "terms", "version", LAST_YEAR));
        assertLegalPage(page, YESTERDAY);
        assertNull(attributes(user).get("legal_terms_history"));
    }

    /**
     * Scenario 7: the application offers the upcoming version to a user who
     * accepted the effective one; without an announcement window, sign-in
     * doesn't ask early.
     */
    @Test
    void applicationInitiatedActionAcceptsTheUpcomingVersion() {
        useVersions(YESTERDAY);
        String user = createUser();
        assertSignedIn(signInAndDecide(user, "accept"));

        useVersions(YESTERDAY + "," + TOMORROW);
        Browser browser = browser();
        assertSignedIn(signIn(browser, user, "en"));

        // Cancelling records nothing.
        Browser.Page page = browser.get(authUrl("en") + "&kc_action=" + LegalAcceptanceRequiredActionFactory.ID);
        assertLegalPage(page, TOMORROW);
        assertTrue(page.contains("takes effect on"), "intro for upcoming versions");
        assertTrue(page.contains("https://app.example/legal/terms?version=" + TOMORROW), "link to the upcoming version");
        assertTrue(page.contains("id=\"kc-cancel\""), "cancel button");
        assertFalse(page.contains("id=\"kc-decline\""), "no decline button");
        assertFalse(page.contains("id=\"kc-later\""), "no later button");
        assertSignedIn(browser.post(page.formAction("kc-legal-acceptance-form"), Browser.form("cancel-aia", "true")));
        assertEquals(1, attributes(user).get("legal_terms_history").size());

        page = browser.get(authUrl("en") + "&kc_action=" + LegalAcceptanceRequiredActionFactory.ID);
        assertLegalPage(page, TOMORROW);
        assertSignedIn(decide(browser, page, "accept"));

        Map<String, List<String>> attributes = attributes(user);
        assertEquals(List.of(TOMORROW), attributes.get("legal_terms_accepted_version"));
        assertEquals(List.of(Decision.ACCEPTED, Decision.ACCEPTED), decisions(attributes));
        assertEquals(TOMORROW, HistoryEntry.parse(attributes.get("legal_terms_history").get(1)).orElseThrow().version());
        assertEventDetails(user, "accepted", TOMORROW);

        // Nothing left to accept.
        assertSignedIn(signIn(browser(), user, "en"));
    }

    /**
     * Scenario 8: inside the announcement window, sign-in asks for the
     * upcoming version with Accept and Later. Later records nothing and asks
     * again at the next sign-in; declining ahead is refused.
     */
    @Test
    void announcedVersionIsAskedAtSignInWithLater() {
        useVersions(YESTERDAY);
        String user = createUser();
        assertSignedIn(signInAndDecide(user, "accept"));

        useVersions(YESTERDAY + "," + TOMORROW, "7");
        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "de");
        assertLegalPage(page, TOMORROW);
        assertTrue(page.contains("tritt eine neue Fassung"), "German intro for upcoming versions");
        assertTrue(page.contains("id=\"kc-later\""), "later button");
        assertFalse(page.contains("id=\"kc-decline\""), "no decline button");
        assertFalse(page.contains("id=\"kc-legal-acceptance-decline-hint\""), "no decline hint");

        // A forged decline of a version not in effect is not recorded.
        Browser.Page refused = decide(browser, page, "decline");
        assertLegalPage(refused, TOMORROW);
        assertEquals(1, attributes(user).get("legal_terms_history").size());
        assertNull(attributes(user).get("legal_terms_declined_version"));

        assertSignedIn(decide(browser, refused, "later"));
        Map<String, List<String>> attributes = attributes(user);
        assertEquals(List.of(YESTERDAY), attributes.get("legal_terms_accepted_version"));
        assertEquals(1, attributes.get("legal_terms_history").size());

        // Asked again at the next sign-in; accepting ahead ends it.
        browser = browser();
        page = signIn(browser, user, "en");
        assertLegalPage(page, TOMORROW);
        assertSignedIn(decide(browser, page, "accept"));
        assertEquals(List.of(TOMORROW), attributes(user).get("legal_terms_accepted_version"));
        assertSignedIn(signIn(browser(), user, "en"));
    }

    /** Outside the announcement window, sign-in behaves as without one. */
    @Test
    void versionOutsideTheWindowIsNotAskedAtSignIn() {
        useVersions(YESTERDAY);
        String user = createUser();
        assertSignedIn(signInAndDecide(user, "accept"));

        useVersions(YESTERDAY + "," + TODAY.plusDays(10), "7");
        assertSignedIn(signIn(browser(), user, "en"));

        // A user who still owes the effective version is asked for that one, with Decline.
        Browser browser = browser();
        Browser.Page page = signIn(browser, createUser(), "en");
        assertLegalPage(page, YESTERDAY);
        assertTrue(page.contains("id=\"kc-decline\""), "decline button");
    }

    /** Without documents, nobody is asked. */
    @Test
    void withoutDocumentsNobodyIsAsked() {
        putConfig(Map.of("legalAcceptance.documents", ""));
        assertSignedIn(signIn(browser(), createUser(), "en"));
    }

    // ---------------------------------------------------------------------

    private static void useVersions(String versions) {
        useVersions(versions, "");
    }

    /** {@code announceDays} empty means the default, 0. */
    private static void useVersions(String versions, String announceDays) {
        putConfig(Map.of(
                "legalAcceptance.documents", "terms",
                "legalAcceptance.terms.versions", versions,
                "legalAcceptance.terms.announceDays", announceDays,
                "legalAcceptance.terms.url", "https://app.example/legal/terms?version={version}",
                "legalAcceptance.privacyUrl", "https://app.example/legal/privacy"));
    }

    /** Sets realm attributes; the realm keeps the ones not given. */
    private static void putConfig(Map<String, String> attributes) {
        KeycloakAdmin.Response response = ADMIN.put("/realms/" + REALM, Map.of("attributes", attributes));
        assertEquals(204, response.status(), response.body());
    }

    private static String createUser() {
        String email = "user-" + USER_COUNT.incrementAndGet() + "-" + System.nanoTime() + "@example.com";
        KeycloakAdmin.Response created = ADMIN.post("/realms/" + REALM + "/users", Map.of(
                "username", email, "email", email, "emailVerified", true,
                "firstName", "Jane", "lastName", "Doe", "enabled", true,
                "credentials", List.of(Map.of("type", "password", "value", PASSWORD, "temporary", false))));
        assertEquals(201, created.status(), created.body());
        return created.location().substring(created.location().lastIndexOf('/') + 1) + " " + email;
    }

    private static Browser browser() {
        return new Browser(REDIRECT_URI);
    }

    private static String authUrl(String locale) {
        return KEYCLOAK_URL + "/realms/" + REALM + "/protocol/openid-connect/auth?response_type=code&scope=openid"
                + "&client_id=" + CLIENT
                + "&redirect_uri=" + URLEncoder.encode(REDIRECT_URI, StandardCharsets.UTF_8)
                + "&ui_locales=" + locale;
    }

    /** Signs in with username and password; returns the page after the login form. */
    private static Browser.Page signIn(Browser browser, String user, String locale) {
        Browser.Page login = browser.get(authUrl(locale));
        assertEquals(200, login.status(), login.body());
        return browser.post(login.formAction("kc-form-login"),
                Browser.form("username", user.split(" ")[1], "password", PASSWORD));
    }

    /** Signs in with a fresh browser, checks the legal page is shown, and decides. */
    private static Browser.Page signInAndDecide(String user, String decision) {
        Browser browser = browser();
        Browser.Page page = signIn(browser, user, "en");
        assertLegalPage(page, hiddenValue(page, "version"));
        return decide(browser, page, decision);
    }

    private static Browser.Page decide(Browser browser, Browser.Page page, String decision) {
        return browser.post(page.formAction("kc-legal-acceptance-form"), Browser.form(
                "decision", decision,
                "document", hiddenValue(page, "document"),
                "version", hiddenValue(page, "version")));
    }

    private static String hiddenValue(Browser.Page page, String name) {
        Matcher matcher = Pattern.compile("name=\"" + name + "\" value=\"([^\"]*)\"").matcher(page.body());
        assertTrue(matcher.find(), "hidden field " + name);
        return matcher.group(1);
    }

    private static void assertLegalPage(Browser.Page page, String version) {
        assertEquals(200, page.status(), page.body());
        assertTrue(page.contains("<!-- template: legal-acceptance.ftl -->"), page.uri() + "\n" + page.body());
        assertEquals(version, hiddenValue(page, "version"));
    }

    private static void assertSignedIn(Browser.Page page) {
        assertTrue(page.isRedirectToClient(REDIRECT_URI), page.uri() + " " + page.status() + "\n" + page.body());
        assertTrue(page.uri().getQuery().contains("code="), page.uri().toString());
    }

    private static Map<String, List<String>> attributes(String user) {
        JsonNode attributes = ADMIN.get("/realms/" + REALM + "/users/" + user.split(" ")[0]).json().path("attributes");
        Map<String, List<String>> result = new HashMap<>();
        attributes.fields().forEachRemaining(field -> {
            List<String> values = new ArrayList<>();
            field.getValue().forEach(value -> values.add(value.asText()));
            result.put(field.getKey(), values);
        });
        return result;
    }

    private static List<Decision> decisions(Map<String, List<String>> attributes) {
        return attributes.getOrDefault("legal_terms_history", List.of()).stream()
                .map(value -> HistoryEntry.parse(value).orElseThrow(() -> new AssertionError("Bad entry " + value)))
                .map(HistoryEntry::decision)
                .toList();
    }

    private static void assertEventDetails(String user, String decision, String version) {
        JsonNode events = ADMIN.get("/realms/" + REALM + "/events?type=CUSTOM_REQUIRED_ACTION&user="
                + user.split(" ")[0]).json();
        for (JsonNode event : events) {
            JsonNode details = event.path("details");
            if (decision.equals(details.path(LegalAcceptanceRequiredAction.EVENT_DECISION).asText())) {
                assertEquals("terms", details.path(LegalAcceptanceRequiredAction.EVENT_DOCUMENT).asText());
                assertEquals(version, details.path(LegalAcceptanceRequiredAction.EVENT_VERSION).asText());
                return;
            }
        }
        throw new AssertionError("No CUSTOM_REQUIRED_ACTION event with the decision: " + events);
    }

    private static String env(String name, String defaultValue) {
        String value = System.getenv(name);
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
