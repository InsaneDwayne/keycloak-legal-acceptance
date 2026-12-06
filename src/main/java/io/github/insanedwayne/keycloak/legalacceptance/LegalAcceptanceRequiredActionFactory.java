package io.github.insanedwayne.keycloak.legalacceptance;

import java.lang.System.Logger;
import java.lang.System.Logger.Level;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.keycloak.Config;
import org.keycloak.authentication.RequiredActionFactory;
import org.keycloak.authentication.RequiredActionProvider;
import org.keycloak.models.KeycloakSession;
import org.keycloak.models.KeycloakSessionFactory;
import org.keycloak.models.RealmModel;

/**
 * Registers the {@value #ID} required action. It is configured per realm with
 * realm attributes; see {@link LegalAcceptanceConfig}.
 */
public class LegalAcceptanceRequiredActionFactory implements RequiredActionFactory {

    public static final String ID = "legal-acceptance";

    private static final Logger LOG = System.getLogger(LegalAcceptanceRequiredActionFactory.class.getName());

    /**
     * Parsed configuration per realm, replaced when the realm's config
     * changes. Parsing once per change also means each problem is logged once,
     * not at every sign-in.
     */
    private final Map<String, Parsed> configs = new ConcurrentHashMap<>();

    private record Parsed(Map<String, String> raw, LegalAcceptanceConfig config) {
    }

    @Override
    public String getId() {
        return ID;
    }

    @Override
    public String getDisplayText() {
        return "Accept legal documents";
    }

    @Override
    public RequiredActionProvider create(KeycloakSession session) {
        return new LegalAcceptanceRequiredAction(this);
    }

    /**
     * The realm's parsed configuration. Problems are logged once per change;
     * documents with problems are left out, so they never prompt anyone.
     */
    LegalAcceptanceConfig config(RealmModel realm) {
        Map<String, String> current = new HashMap<>();
        realm.getAttributes().forEach((key, value) -> {
            if (key.startsWith(LegalAcceptanceConfig.PREFIX) && value != null) {
                current.put(key, value);
            }
        });
        Parsed parsed = configs.get(realm.getId());
        if (parsed != null && parsed.raw().equals(current)) {
            return parsed.config();
        }
        LegalAcceptanceConfig config = LegalAcceptanceConfig.parse(current);
        Parsed previous = configs.put(realm.getId(), new Parsed(Map.copyOf(current), config));
        // Concurrent sign-ins may parse the same change; only the first logs.
        if (previous == null || !previous.raw().equals(current)) {
            for (String problem : config.problems()) {
                LOG.log(Level.WARNING, "Realm {0}: required action {1} ignores an invalid setting: {2}",
                        realm.getName(), ID, problem);
            }
            if (config.documents().isEmpty()) {
                LOG.log(Level.WARNING, "Realm {0}: required action {1} is enabled but no usable documents are "
                        + "configured in the realm attribute {2}; users are not prompted",
                        realm.getName(), ID, LegalAcceptanceConfig.DOCUMENTS);
            }
        }
        return config;
    }

    @Override
    public void init(Config.Scope config) {
    }

    @Override
    public void postInit(KeycloakSessionFactory factory) {
    }

    @Override
    public void close() {
    }
}
