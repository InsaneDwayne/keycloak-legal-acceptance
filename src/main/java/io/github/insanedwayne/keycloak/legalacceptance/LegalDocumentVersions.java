package io.github.insanedwayne.keycloak.legalacceptance;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * The versions of one legal document. A version id is the date it takes
 * effect, {@code YYYY-MM-DD}; the newest version whose date is today or
 * earlier is the effective one. Versions with a future date can be configured
 * early and take effect on their date.
 */
public final class LegalDocumentVersions {

    private static final Pattern VERSION = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");

    private final List<LocalDate> versions;

    private LegalDocumentVersions(List<LocalDate> versions) {
        this.versions = versions;
    }

    /**
     * Parses a comma-separated list of versions, in any order. Blank entries
     * and duplicates are ignored.
     *
     * @throws IllegalArgumentException if the list has no versions or an
     *         entry is not a valid {@code YYYY-MM-DD} date. A partly valid
     *         list is rejected as a whole, so a typo never silently hides a
     *         newer version.
     */
    public static LegalDocumentVersions parse(String commaSeparated) {
        TreeSet<LocalDate> dates = new TreeSet<>();
        if (commaSeparated != null) {
            for (String entry : commaSeparated.split(",")) {
                String version = entry.strip();
                if (!version.isEmpty()) {
                    dates.add(parseVersion(version));
                }
            }
        }
        if (dates.isEmpty()) {
            throw new IllegalArgumentException("no versions configured");
        }
        return new LegalDocumentVersions(Collections.unmodifiableList(new ArrayList<>(dates)));
    }

    /**
     * Parses one version id.
     *
     * @throws IllegalArgumentException if it is not a valid {@code YYYY-MM-DD} date
     */
    public static LocalDate parseVersion(String version) {
        if (version == null || !VERSION.matcher(version).matches()) {
            throw new IllegalArgumentException("invalid version '" + version + "', expected YYYY-MM-DD");
        }
        try {
            return LocalDate.parse(version);
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("invalid version '" + version + "', not a calendar date");
        }
    }

    /** Like {@link #parseVersion(String)}, but empty for anything that is not a version. */
    public static Optional<LocalDate> tryParseVersion(String version) {
        try {
            return Optional.of(parseVersion(version));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * The version in effect on {@code today}: the newest one whose date is
     * {@code today} or earlier. Empty if every version is still in the future.
     * Callers pass the current date in UTC.
     */
    public Optional<String> effective(LocalDate today) {
        LocalDate effective = null;
        for (LocalDate version : versions) {
            if (!version.isAfter(today)) {
                effective = version;
            }
        }
        return Optional.ofNullable(effective).map(LocalDate::toString);
    }

    /**
     * The next version to take effect after {@code today}: the oldest one
     * whose date is after {@code today}. Empty if no version is in the future.
     * Callers pass the current date in UTC.
     */
    public Optional<String> upcoming(LocalDate today) {
        return versions.stream()
                .filter(version -> version.isAfter(today))
                .findFirst()
                .map(LocalDate::toString);
    }

    /** All versions, oldest first, as {@code YYYY-MM-DD}. */
    public List<String> all() {
        return versions.stream().map(LocalDate::toString).toList();
    }

    @Override
    public String toString() {
        return String.join(",", all());
    }
}
