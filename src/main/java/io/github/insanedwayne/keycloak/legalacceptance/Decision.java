package io.github.insanedwayne.keycloak.legalacceptance;

import java.util.Optional;

/** What a user decided about one version of a document. */
public enum Decision {

    ACCEPTED("accepted", "accept"),
    DECLINED("declined", "decline");

    private final String value;
    private final String formValue;

    Decision(String value, String formValue) {
        this.value = value;
        this.formValue = formValue;
    }

    /** As stored in the history and in events: {@code accepted} or {@code declined}. */
    public String value() {
        return value;
    }

    /** As submitted by the form's {@code decision} field: {@code accept} or {@code decline}. */
    public String formValue() {
        return formValue;
    }

    public static Optional<Decision> fromValue(String value) {
        for (Decision decision : values()) {
            if (decision.value.equals(value)) {
                return Optional.of(decision);
            }
        }
        return Optional.empty();
    }

    public static Optional<Decision> fromFormValue(String value) {
        for (Decision decision : values()) {
            if (decision.formValue.equals(value)) {
                return Optional.of(decision);
            }
        }
        return Optional.empty();
    }
}
