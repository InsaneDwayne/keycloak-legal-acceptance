package io.github.insanedwayne.keycloak.legalacceptance;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/**
 * One legal document that users have to accept.
 *
 * @param id the document id, e.g. {@code terms}; part of the user attribute names
 * @param versions its versions
 * @param urlTemplate link to one version; {@value #VERSION_PLACEHOLDER} is replaced by the version
 * @param announceDays how many days before an upcoming version takes effect users are asked at
 *        sign-in to accept it early; {@code 0} never asks early
 */
public record LegalDocument(String id, LegalDocumentVersions versions, String urlTemplate, int announceDays) {

    public static final String VERSION_PLACEHOLDER = "{version}";

    public LegalDocument {
        if (announceDays < 0) {
            throw new IllegalArgumentException("announceDays must not be negative");
        }
    }

    /** A document whose upcoming versions are only offered when the application asks. */
    public LegalDocument(String id, LegalDocumentVersions versions, String urlTemplate) {
        this(id, versions, urlTemplate, 0);
    }

    /** The link to {@code version} of this document. */
    public String url(String version) {
        return urlTemplate.replace(VERSION_PLACEHOLDER, URLEncoder.encode(version, StandardCharsets.UTF_8));
    }

    /** {@code legal_<id>_accepted_version}: the newest accepted version. */
    public String acceptedAttribute() {
        return attribute("accepted_version");
    }

    /** {@code legal_<id>_declined_version}: the version the user declined, until they accept one. */
    public String declinedAttribute() {
        return attribute("declined_version");
    }

    /** {@code legal_<id>_history}: one {@link HistoryEntry} per decision, append-only. */
    public String historyAttribute() {
        return attribute("history");
    }

    private String attribute(String suffix) {
        return "legal_" + id.replace('-', '_') + "_" + suffix;
    }
}
