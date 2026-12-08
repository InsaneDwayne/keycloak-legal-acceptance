package io.github.insanedwayne.keycloak.legalacceptance;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The configuration, read from realm attributes:
 *
 * <pre>
 * legalAcceptance.documents          = terms                 (comma-separated document ids)
 * legalAcceptance.terms.versions     = 2026-09-01,2027-03-01
 * legalAcceptance.terms.url          = https://app.example/legal/terms?version={version}
 * legalAcceptance.terms.announceDays = 30                              (optional, default 0)
 * legalAcceptance.privacyUrl         = https://app.example/legal/privacy   (optional)
 * </pre>
 *
 * <p>Realm attributes rather than the required action's own config: Keycloak
 * only stores the config keys a required action declares up front, and the
 * keys here depend on the document ids.
 *
 * <p>A document with missing or invalid settings is left out and reported in
 * {@link #problems()}; the other documents still apply. A configuration error
 * therefore never prompts users for a document it can't show correctly. An
 * invalid {@code announceDays} is reported too, but only turns off asking
 * early: the document itself still applies.
 *
 * @param documents the usable documents, in the order of {@code legalAcceptance.documents}
 * @param privacyUrl link to the privacy policy, or {@code null}
 * @param problems one message per setting that could not be used
 */
public record LegalAcceptanceConfig(List<LegalDocument> documents, String privacyUrl, List<String> problems) {

    public static final String PREFIX = "legalAcceptance.";
    public static final String DOCUMENTS = PREFIX + "documents";
    public static final String PRIVACY_URL = PREFIX + "privacyUrl";

    /** Document ids become part of user attribute names, so they are kept simple. */
    private static final Pattern DOCUMENT_ID = Pattern.compile("[a-z][a-z0-9]*(?:-[a-z0-9]+)*");

    private static final Pattern DAYS = Pattern.compile("\\d{1,4}");

    public static final LegalAcceptanceConfig EMPTY = new LegalAcceptanceConfig(List.of(), null, List.of());

    public LegalAcceptanceConfig {
        documents = List.copyOf(documents);
        problems = List.copyOf(problems);
    }

    /** {@code legalAcceptance.<id>.versions} */
    public static String versionsKey(String documentId) {
        return PREFIX + documentId + ".versions";
    }

    /** {@code legalAcceptance.<id>.url} */
    public static String urlKey(String documentId) {
        return PREFIX + documentId + ".url";
    }

    /** {@code legalAcceptance.<id>.announceDays} */
    public static String announceDaysKey(String documentId) {
        return PREFIX + documentId + ".announceDays";
    }

    /**
     * Parses the configuration from a realm's attributes. Attributes without
     * the {@value #PREFIX} prefix are ignored.
     */
    public static LegalAcceptanceConfig parse(Map<String, String> attributes) {
        if (attributes == null || blankToNull(attributes.get(DOCUMENTS)) == null) {
            return EMPTY;
        }
        List<String> problems = new ArrayList<>();
        List<LegalDocument> documents = new ArrayList<>();
        for (String id : documentIds(attributes.get(DOCUMENTS))) {
            if (!DOCUMENT_ID.matcher(id).matches()) {
                problems.add(DOCUMENTS + ": document id '" + id
                        + "' is invalid; use lowercase letters, digits and single hyphens");
                continue;
            }
            LegalDocumentVersions versions;
            try {
                versions = LegalDocumentVersions.parse(attributes.get(versionsKey(id)));
            } catch (IllegalArgumentException e) {
                problems.add(versionsKey(id) + ": " + e.getMessage());
                continue;
            }
            String url = blankToNull(attributes.get(urlKey(id)));
            if (url == null) {
                problems.add(urlKey(id) + ": missing");
                continue;
            }
            String urlProblem = urlProblem(url.replace(LegalDocument.VERSION_PLACEHOLDER, "2000-01-01"));
            if (urlProblem != null) {
                problems.add(urlKey(id) + ": " + urlProblem);
                continue;
            }
            int announceDays = 0;
            String days = blankToNull(attributes.get(announceDaysKey(id)));
            if (days != null) {
                if (DAYS.matcher(days).matches()) {
                    announceDays = Integer.parseInt(days);
                } else {
                    problems.add(announceDaysKey(id) + ": '" + days
                            + "' is not a number of days (0-9999); users are not asked early");
                }
            }
            documents.add(new LegalDocument(id, versions, url, announceDays));
        }
        String privacyUrl = blankToNull(attributes.get(PRIVACY_URL));
        if (privacyUrl != null) {
            String urlProblem = urlProblem(privacyUrl);
            if (urlProblem != null) {
                problems.add(PRIVACY_URL + ": " + urlProblem);
                privacyUrl = null;
            }
        }
        return new LegalAcceptanceConfig(documents, privacyUrl, problems);
    }

    private static Set<String> documentIds(String value) {
        Set<String> ids = new LinkedHashSet<>();
        for (String id : value.split(",")) {
            if (!id.isBlank()) {
                ids.add(id.strip());
            }
        }
        return ids;
    }

    /** Only absolute http(s) links: they end up as {@code href} on the login page. */
    private static String urlProblem(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme();
            if (scheme == null || !(scheme.equalsIgnoreCase("https") || scheme.equalsIgnoreCase("http"))
                    || uri.getHost() == null) {
                return "'" + url + "' is not an absolute http(s) URL";
            }
            return null;
        } catch (URISyntaxException e) {
            return "'" + url + "' is not a valid URL";
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
