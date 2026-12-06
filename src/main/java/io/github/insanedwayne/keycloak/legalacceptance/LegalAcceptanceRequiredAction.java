package io.github.insanedwayne.keycloak.legalacceptance;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import jakarta.ws.rs.core.MultivaluedMap;

import org.keycloak.authentication.InitiatedActionSupport;
import org.keycloak.authentication.RequiredActionContext;
import org.keycloak.authentication.RequiredActionProvider;
import org.keycloak.common.util.Time;
import org.keycloak.events.EventBuilder;
import org.keycloak.models.UserModel;

import io.github.insanedwayne.keycloak.legalacceptance.LegalAcceptanceRules.Change;
import io.github.insanedwayne.keycloak.legalacceptance.LegalAcceptanceRules.Pending;

/**
 * Required action {@value LegalAcceptanceRequiredActionFactory#ID}: asks the
 * user to accept or decline the effective version of each configured legal
 * document, and records the decision on the user.
 *
 * <p>Unlike Keycloak's {@code TERMS_AND_CONDITIONS}, declining doesn't fail the
 * sign-in: it is recorded and the sign-in continues. The application decides
 * what a user who declined may do.
 */
public class LegalAcceptanceRequiredAction implements RequiredActionProvider {

    static final String TEMPLATE = "legal-acceptance.ftl";

    static final String FORM_DECISION = "decision";
    static final String FORM_DOCUMENT = "document";
    static final String FORM_VERSION = "version";

    static final String EVENT_DOCUMENT = "legal_document";
    static final String EVENT_VERSION = "legal_version";
    static final String EVENT_DECISION = "legal_decision";

    private final LegalAcceptanceRequiredActionFactory factory;

    LegalAcceptanceRequiredAction(LegalAcceptanceRequiredActionFactory factory) {
        this.factory = factory;
    }

    @Override
    public InitiatedActionSupport initiatedActionSupport() {
        return InitiatedActionSupport.SUPPORTED;
    }

    @Override
    public void evaluateTriggers(RequiredActionContext context) {
        UserModel user = context.getUser();
        if (LegalAcceptanceRules.toPrompt(config(context), today(), user::getFirstAttribute).isPresent()) {
            user.addRequiredAction(LegalAcceptanceRequiredActionFactory.ID);
        }
    }

    @Override
    public void requiredActionChallenge(RequiredActionContext context) {
        Optional<Pending> pending = LegalAcceptanceRules.toShow(config(context), today(), context.getUser()::getFirstAttribute);
        if (pending.isEmpty()) {
            // Nothing left to decide, e.g. the configuration changed since the action was added.
            context.success();
            return;
        }
        challenge(context, pending.get());
    }

    @Override
    public void processAction(RequiredActionContext context) {
        LegalAcceptanceConfig config = config(context);
        LocalDate today = today();
        UserModel user = context.getUser();
        MultivaluedMap<String, String> form = context.getHttpRequest().getDecodedFormParameters();

        Optional<Decision> decision = Decision.fromFormValue(form.getFirst(FORM_DECISION));
        String documentId = form.getFirst(FORM_DOCUMENT);
        String version = form.getFirst(FORM_VERSION);
        Optional<LegalDocument> document = config.documents().stream()
                .filter(candidate -> candidate.id().equals(documentId))
                .findFirst();

        // Only record a decision on the version that is in effect now. If the
        // form is stale (another version took effect since it was shown) or
        // incomplete, show the current state again.
        if (decision.isEmpty() || document.isEmpty()
                || !document.get().versions().effective(today).map(v -> v.equals(version)).orElse(false)) {
            requiredActionChallenge(context);
            return;
        }

        record(context, document.get(), version, decision.get());

        Optional<Pending> next = LegalAcceptanceRules.toPrompt(config, today, user::getFirstAttribute);
        if (next.isPresent()) {
            // Keycloak logs the required action's event once, on success. With
            // more documents to go, log this decision now.
            context.getEvent().clone().success();
            challenge(context, next.get());
        } else {
            context.success();
        }
    }

    private void record(RequiredActionContext context, LegalDocument document, String version, Decision decision) {
        UserModel user = context.getUser();
        Change change = LegalAcceptanceRules.apply(decision, version,
                user.getFirstAttribute(document.acceptedAttribute()),
                user.getFirstAttribute(document.declinedAttribute()));

        if (change.historyEntry()) {
            Locale locale = context.getSession().getContext().resolveLocale(user);
            HistoryEntry entry = HistoryEntry.of(version, decision, locale, Time.currentTimeMillis() / 1000);
            // Append only: the existing values are passed through unchanged.
            List<String> history = new ArrayList<>(user.getAttributeStream(document.historyAttribute()).toList());
            history.add(entry.format());
            user.setAttribute(document.historyAttribute(), history);
        }
        setOrRemove(user, document.acceptedAttribute(), change.acceptedVersion());
        setOrRemove(user, document.declinedAttribute(), change.declinedVersion());

        EventBuilder event = context.getEvent();
        event.detail(EVENT_DOCUMENT, document.id())
                .detail(EVENT_VERSION, version)
                .detail(EVENT_DECISION, decision.value());
    }

    private static void setOrRemove(UserModel user, String attribute, String value) {
        if (value == null) {
            if (user.getFirstAttribute(attribute) != null) {
                user.removeAttribute(attribute);
            }
        } else if (!value.equals(user.getFirstAttribute(attribute))) {
            user.setSingleAttribute(attribute, value);
        }
    }

    private void challenge(RequiredActionContext context, Pending pending) {
        Locale locale = context.getSession().getContext().resolveLocale(context.getUser());
        String versionDate = LegalDocumentVersions.parseVersion(pending.version())
                .format(DateTimeFormatter.ofLocalizedDate(FormatStyle.LONG).withLocale(locale));
        LegalAcceptanceConfig config = config(context);
        context.challenge(context.form()
                .setAttribute("documentId", pending.document().id())
                .setAttribute("version", pending.version())
                .setAttribute("versionDate", versionDate)
                .setAttribute("documentUrl", pending.document().url(pending.version()))
                .setAttribute("privacyUrl", config.privacyUrl())
                .setAttribute("isUpdate", pending.isUpdate())
                .createForm(TEMPLATE));
    }

    private LegalAcceptanceConfig config(RequiredActionContext context) {
        return factory.config(context.getRealm());
    }

    /** The current date in UTC; follows Keycloak's time offset, which tests can shift. */
    static LocalDate today() {
        return Instant.ofEpochMilli(Time.currentTimeMillis()).atZone(ZoneOffset.UTC).toLocalDate();
    }

    @Override
    public void close() {
    }
}
