package io.github.insanedwayne.keycloak.legalacceptance;

import java.time.LocalDate;
import java.util.Optional;
import java.util.function.Function;

/**
 * When to ask a user, and what a decision changes. Pure functions over the
 * configuration and the user's attribute values, so they can be tested
 * without Keycloak.
 */
public final class LegalAcceptanceRules {

    /**
     * A document version waiting for the user's decision.
     *
     * @param isUpdate the user accepted an older version of the document before
     */
    public record Pending(LegalDocument document, String version, boolean isUpdate) {
    }

    /**
     * How a decision changes the user's attributes.
     *
     * @param historyEntry whether to append an entry to the history; false for a
     *        decision that is already recorded, e.g. a double submit
     * @param acceptedVersion the new {@code accepted_version}, or {@code null} for none
     * @param declinedVersion the new {@code declined_version}, or {@code null} for none
     */
    public record Change(boolean historyEntry, String acceptedVersion, String declinedVersion) {
    }

    private LegalAcceptanceRules() {
    }

    /**
     * Whether to prompt at sign-in: there is an effective version, the user
     * accepted none or an older one, and didn't decline this one. A user who
     * declined the effective version isn't asked again at every sign-in; the
     * application offers re-acceptance through an application-initiated action.
     */
    public static boolean needsDecision(String effectiveVersion, String acceptedVersion, String declinedVersion) {
        return effectiveVersion != null
                && isOlder(acceptedVersion, effectiveVersion)
                && !effectiveVersion.equals(declinedVersion);
    }

    /**
     * Whether {@code acceptedVersion} is older than {@code version}. A missing
     * or unreadable accepted version counts as older, so the user is asked.
     */
    public static boolean isOlder(String acceptedVersion, String version) {
        LocalDate target = LegalDocumentVersions.parseVersion(version);
        return LegalDocumentVersions.tryParseVersion(acceptedVersion)
                .map(accepted -> accepted.isBefore(target))
                .orElse(true);
    }

    /**
     * The first document, in configuration order, that {@link #needsDecision
     * needs a decision} at sign-in.
     *
     * @param attributes the user's single-valued attributes by name
     */
    public static Optional<Pending> toPrompt(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes) {
        for (LegalDocument document : config.documents()) {
            Optional<String> effective = document.versions().effective(today);
            String accepted = attributes.apply(document.acceptedAttribute());
            String declined = attributes.apply(document.declinedAttribute());
            if (effective.isPresent() && needsDecision(effective.get(), accepted, declined)) {
                return Optional.of(pending(document, effective.get(), accepted));
            }
        }
        return Optional.empty();
    }

    /**
     * The document to show: the one {@link #toPrompt} picks, or else the first
     * whose effective version is not accepted yet, including declined ones.
     * The second case is the application-initiated action that lets a user
     * who declined accept after all.
     */
    public static Optional<Pending> toShow(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes) {
        Optional<Pending> prompt = toPrompt(config, today, attributes);
        if (prompt.isPresent()) {
            return prompt;
        }
        for (LegalDocument document : config.documents()) {
            Optional<String> effective = document.versions().effective(today);
            String accepted = attributes.apply(document.acceptedAttribute());
            if (effective.isPresent() && isOlder(accepted, effective.get())) {
                return Optional.of(pending(document, effective.get(), accepted));
            }
        }
        return Optional.empty();
    }

    /**
     * What deciding {@code decision} on {@code version} changes.
     *
     * <ul>
     *   <li>Accept: sets the accepted version (never to an older one) and
     *       removes the declined version.</li>
     *   <li>Decline: sets the declined version. Ignored for a version the user
     *       has already accepted.</li>
     * </ul>
     *
     * A decision that is already recorded adds no history entry, so a double
     * submit or the browser's back button doesn't duplicate it.
     */
    public static Change apply(Decision decision, String version, String acceptedVersion, String declinedVersion) {
        boolean accepted = !isOlder(acceptedVersion, version);
        return switch (decision) {
            case ACCEPTED -> accepted
                    ? new Change(version.equals(declinedVersion), acceptedVersion, null)
                    : new Change(true, version, null);
            case DECLINED -> accepted || version.equals(declinedVersion)
                    ? new Change(false, acceptedVersion, declinedVersion)
                    : new Change(true, acceptedVersion, version);
        };
    }

    private static Pending pending(LegalDocument document, String version, String acceptedVersion) {
        return new Pending(document, version, LegalDocumentVersions.tryParseVersion(acceptedVersion).isPresent());
    }
}
