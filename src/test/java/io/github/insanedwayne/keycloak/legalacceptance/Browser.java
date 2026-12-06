package io.github.insanedwayne.keycloak.legalacceptance;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A minimal browser for Keycloak's login pages: keeps cookies, follows
 * redirects until the client's redirect URI (not requested) or a page, and
 * submits forms. One instance is one browser with its own SSO session.
 */
final class Browser {

    /** Where a navigation ended. */
    record Page(URI uri, int status, String body) {

        /** Whether the sign-in finished: Keycloak redirected back to the client. */
        boolean isRedirectToClient(String redirectUri) {
            return uri.toString().startsWith(redirectUri);
        }

        boolean contains(String text) {
            return body != null && body.contains(text);
        }

        /** The {@code action} of the form with the given id, HTML-unescaped. */
        String formAction(String formId) {
            Matcher form = Pattern.compile("<form[^>]*id=\"" + Pattern.quote(formId) + "\"[^>]*>", Pattern.DOTALL)
                    .matcher(body);
            if (!form.find()) {
                throw new IllegalStateException("No form #" + formId + " on " + uri + ":\n" + body);
            }
            Matcher action = Pattern.compile("action=\"([^\"]*)\"").matcher(form.group());
            if (!action.find()) {
                throw new IllegalStateException("Form #" + formId + " has no action");
            }
            return action.group(1).replace("&amp;", "&");
        }
    }

    private final HttpClient http = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    /**
     * Cookies by name. Keycloak marks its cookies {@code Secure} even on
     * plain-HTTP localhost, which browsers accept but java.net.CookieManager
     * doesn't send back; one host and realm, so name and value are enough.
     */
    private final Map<String, String> cookies = new LinkedHashMap<>();
    private final String redirectUri;

    Browser(String redirectUri) {
        this.redirectUri = redirectUri;
    }

    Page get(String url) {
        return follow(HttpRequest.newBuilder(URI.create(url)).GET());
    }

    Page post(String url, Map<String, String> form) {
        String body = form.entrySet().stream()
                .map(e -> encode(e.getKey()) + "=" + encode(e.getValue()))
                .collect(Collectors.joining("&"));
        return follow(HttpRequest.newBuilder(URI.create(url))
                .header("Content-Type", "application/x-www-form-urlencoded")
                .POST(BodyPublishers.ofString(body)));
    }

    static Map<String, String> form(String... keyValues) {
        Map<String, String> form = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            form.put(keyValues[i], keyValues[i + 1]);
        }
        return form;
    }

    private Page follow(HttpRequest.Builder builder) {
        try {
            for (int hops = 0; hops < 20; hops++) {
                if (!cookies.isEmpty()) {
                    builder.setHeader("Cookie", cookies.entrySet().stream()
                            .map(e -> e.getKey() + "=" + e.getValue())
                            .collect(Collectors.joining("; ")));
                }
                HttpRequest request = builder.build();
                HttpResponse<String> response = http.send(request, BodyHandlers.ofString());
                response.headers().allValues("Set-Cookie").forEach(this::store);
                int status = response.statusCode();
                if (status < 300 || status >= 400) {
                    return new Page(request.uri(), status, response.body());
                }
                URI next = request.uri().resolve(response.headers().firstValue("Location").orElseThrow());
                if (next.toString().startsWith(redirectUri)) {
                    return new Page(next, status, null);
                }
                builder = HttpRequest.newBuilder(next).GET();
            }
            throw new IllegalStateException("Too many redirects");
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    private void store(String setCookie) {
        String[] parts = setCookie.split(";");
        int eq = parts[0].indexOf('=');
        String name = parts[0].substring(0, eq).strip();
        String value = parts[0].substring(eq + 1).strip();
        boolean expired = value.isEmpty();
        for (String attribute : parts) {
            String a = attribute.strip().toLowerCase();
            if (a.equals("max-age=0") || a.startsWith("expires=thu, 01 jan 1970") || a.startsWith("expires=thu, 01-jan-1970")) {
                expired = true;
            }
        }
        if (expired) {
            cookies.remove(name);
        } else {
            cookies.put(name, value);
        }
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
