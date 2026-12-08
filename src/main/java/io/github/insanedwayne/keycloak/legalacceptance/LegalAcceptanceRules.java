package io.github.insanedwayne.keycloak.legalacceptance;

import java.time.LocalDate;
import java.util.Optional;
import java.util.Set;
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
     * @param isUpcoming the version doesn't apply yet: the user can accept it
     *        ahead of its date or decide later, but not decline it
     */
    public record Pending(LegalDocument document, String version, boolean isUpdate, boolean isUpcoming) {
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
     * The version of {@code document} the user may accept ahead of its date:
     * the upcoming version, if the user accepted the effective version (or
     * none is in effect yet) but not the upcoming one. A user who still owes
     * a decision on the effective version is offered that one first, so an
     * early acceptance never stands in for a text that applies now.
     *
     * @param acceptedVersion the user's {@code accepted_version}
     */
    public static Optional<String> acceptableAhead(LegalDocument document, LocalDate today, String acceptedVersion) {
        Optional<String> effective = document.versions().effective(today);
        if (effective.isPresent() && isOlder(acceptedVersion, effective.get())) {
            return Optional.empty();
        }
        return document.versions().upcoming(today).filter(upcoming -> isOlder(acceptedVersion, upcoming));
    }

    /**
     * Whether {@code today} is in the announcement window of the upcoming
     * {@code version}: at most {@link LegalDocument#announceDays()} days before
     * it takes effect. Never with {@code announceDays} {@code 0}.
     */
    public static boolean isAnnounced(LegalDocument document, String version, LocalDate today) {
        return document.announceDays() > 0
                && !today.isBefore(LegalDocumentVersions.parseVersion(version).minusDays(document.announceDays()));
    }

    /**
     * What to ask at sign-in, in configuration order: first a document whose
     * effective version {@link #needsDecision needs a decision}, else one
     * whose upcoming version is {@link #isAnnounced announced} and
     * {@link #acceptableAhead acceptable ahead}.
     *
     * @param attributes the user's single-valued attributes by name
     * @param postponed ids of documents whose upcoming version the user put off
     *        ("Later") in this sign-in; they are not asked again in it
     */
    public static Optional<Pending> toPrompt(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes, Set<String> postponed) {
        return effectiveToDecide(config, today, attributes)
                .or(() -> upcoming(config, today, attributes, false, postponed));
    }

    /** {@link #toPrompt(LegalAcceptanceConfig, LocalDate, Function, Set)} with nothing postponed. */
    public static Optional<Pending> toPrompt(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes) {
        return toPrompt(config, today, attributes, Set.of());
    }

    /**
     * The document to show, in this order:
     *
     * <ol>
     *   <li>the one {@link #toPrompt} picks for an effective version;</li>
     *   <li>else the first whose effective version is not accepted yet,
     *       including declined ones: the application-initiated action that
     *       lets a user who declined accept after all;</li>
     *   <li>else the first whose upcoming version is
     *       {@link #acceptableAhead acceptable ahead}: when the application
     *       started the action, always; at sign-in, only while it is
     *       {@link #isAnnounced announced} and not postponed.</li>
     * </ol>
     *
     * @param appInitiated the application started the action ({@code kc_action})
     * @param postponed see {@link #toPrompt(LegalAcceptanceConfig, LocalDate, Function, Set)}
     */
    public static Optional<Pending> toShow(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes, boolean appInitiated, Set<String> postponed) {
        Optional<Pending> toDecide = effectiveToDecide(config, today, attributes);
        if (toDecide.isPresent()) {
            return toDecide;
        }
        for (LegalDocument document : config.documents()) {
            Optional<String> effective = document.versions().effective(today);
            String accepted = attributes.apply(document.acceptedAttribute());
            if (effective.isPresent() && isOlder(accepted, effective.get())) {
                return Optional.of(pending(document, effective.get(), accepted, false));
            }
        }
        return upcoming(config, today, attributes, appInitiated, postponed);
    }

    private static Optional<Pending> effectiveToDecide(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes) {
        for (LegalDocument document : config.documents()) {
            Optional<String> effective = document.versions().effective(today);
            String accepted = attributes.apply(document.acceptedAttribute());
            String declined = attributes.apply(document.declinedAttribute());
            if (effective.isPresent() && needsDecision(effective.get(), accepted, declined)) {
                return Optional.of(pending(document, effective.get(), accepted, false));
            }
        }
        return Optional.empty();
    }

    private static Optional<Pending> upcoming(LegalAcceptanceConfig config, LocalDate today,
            Function<String, String> attributes, boolean appInitiated, Set<String> postponed) {
        for (LegalDocument document : config.documents()) {
            if (!appInitiated && postponed.contains(document.id())) {
                continue;
            }
            String accepted = attributes.apply(document.acceptedAttribute());
            Optional<String> upcoming = acceptableAhead(document, today, accepted)
                    .filter(version -> appInitiated || isAnnounced(document, version, today));
            if (upcoming.isPresent()) {
                return Optional.of(pending(document, upcoming.get(), accepted, true));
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

    private static Pending pending(LegalDocument document, String version, String acceptedVersion,
            boolean isUpcoming) {
        return new Pending(document, version, LegalDocumentVersions.tryParseVersion(acceptedVersion).isPresent(),
                isUpcoming);
    }
}
