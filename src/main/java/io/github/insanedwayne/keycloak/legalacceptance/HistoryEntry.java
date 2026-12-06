package io.github.insanedwayne.keycloak.legalacceptance;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/**
 * One decision in a user's {@code legal_<doc>_history} attribute:
 *
 * <pre>
 * v1;&lt;version&gt;;&lt;accepted|declined&gt;;&lt;locale&gt;;&lt;epochSeconds&gt;
 * v1;2026-09-01;accepted;de;1788220800
 * </pre>
 *
 * The {@code v1} prefix versions the format. The locale is the BCP 47 tag of
 * the language the page was shown in.
 */
public record HistoryEntry(String version, Decision decision, String locale, long epochSeconds) {

    static final String FORMAT_VERSION = "v1";
    private static final String SEPARATOR = ";";

    public HistoryEntry {
        LegalDocumentVersions.parseVersion(version);
        Objects.requireNonNull(decision, "decision");
        if (locale == null || locale.isBlank() || locale.contains(SEPARATOR)) {
            throw new IllegalArgumentException("invalid locale '" + locale + "'");
        }
        if (epochSeconds < 0) {
            throw new IllegalArgumentException("epochSeconds must not be negative");
        }
    }

    public static HistoryEntry of(String version, Decision decision, Locale locale, long epochSeconds) {
        String tag = locale == null ? "und" : locale.toLanguageTag();
        return new HistoryEntry(version, decision, tag, epochSeconds);
    }

    public String format() {
        return String.join(SEPARATOR, FORMAT_VERSION, version, decision.value(), locale, Long.toString(epochSeconds));
    }

    /** Parses an entry; empty for anything not in the {@code v1} format. */
    public static Optional<HistoryEntry> parse(String value) {
        if (value == null) {
            return Optional.empty();
        }
        String[] parts = value.split(SEPARATOR, -1);
        if (parts.length != 5 || !FORMAT_VERSION.equals(parts[0])) {
            return Optional.empty();
        }
        try {
            return Decision.fromValue(parts[2])
                    .map(decision -> new HistoryEntry(parts[1], decision, parts[3], Long.parseLong(parts[4])));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    @Override
    public String toString() {
        return format();
    }
}
