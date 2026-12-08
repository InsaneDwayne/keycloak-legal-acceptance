package io.github.insanedwayne.keycloak.legalacceptance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The messages the template needs exist in every shipped language. */
class ThemeResourcesTest {

    static final List<String> DOCUMENT_KEYS = List.of("title", "introNew", "introUpdate", "introUpcoming", "link",
            "declineHint");
    static final List<String> SHARED_KEYS = List.of("legalAcceptance.accept", "legalAcceptance.decline",
            "legalAcceptance.later", "legalAcceptance.privacyLink");

    @ParameterizedTest
    @ValueSource(strings = {"en", "de"})
    void everyLanguageHasEveryKey(String locale) throws IOException {
        Properties messages = messages(locale);
        for (String key : SHARED_KEYS) {
            assertTrue(messages.containsKey(key), locale + ": " + key);
        }
        for (String key : DOCUMENT_KEYS) {
            assertTrue(messages.containsKey("legalAcceptance.terms." + key), locale + ": terms." + key);
        }
        assertEquals(keys(messages("en")), keys(messages), "Same keys in " + locale + " as in en");
    }

    @ParameterizedTest
    @ValueSource(strings = {"introUpdate", "introUpcoming", "link"})
    void dateParameterIsUsed(String key) throws IOException {
        for (String locale : List.of("en", "de")) {
            assertTrue(messages(locale).getProperty("legalAcceptance.terms." + key).contains("{0}"), locale + ": " + key);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"title", "introNew", "introUpdate", "introUpcoming", "link", "declineHint"})
    void templateUsesThePerDocumentKeys(String key) throws IOException {
        try (InputStream in = resource("theme-resources/templates/legal-acceptance.ftl")) {
            String template = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(template.contains("prefix + \"" + key + "\""), key);
        }
    }

    private static Properties messages(String locale) throws IOException {
        Properties properties = new Properties();
        try (InputStream in = resource("theme-resources/messages/messages_" + locale + ".properties")) {
            properties.load(new InputStreamReader(in, StandardCharsets.UTF_8));
        }
        return properties;
    }

    private static Set<Object> keys(Properties properties) {
        return new TreeSet<>(properties.keySet());
    }

    private static InputStream resource(String path) {
        InputStream in = ThemeResourcesTest.class.getClassLoader().getResourceAsStream(path);
        assertNotNull(in, path);
        return in;
    }
}
