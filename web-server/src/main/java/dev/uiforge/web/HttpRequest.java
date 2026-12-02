package dev.uiforge.web;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * A fully aggregated HTTP request, independent of Netty so routes are unit-testable.
 *
 * @param method   upper-case method
 * @param path     decoded path without query string
 * @param query    query parameters (first value wins in {@link #query(String)})
 * @param headers  lower-case header names
 * @param body     request body (may be empty)
 * @param remote   peer address
 */
public record HttpRequest(String method, String path, Map<String, List<String>> query, Map<String, String> headers,
                          byte[] body, InetSocketAddress remote) {

    public Optional<String> header(String name) {
        return Optional.ofNullable(headers.get(name.toLowerCase(java.util.Locale.ROOT)));
    }

    public Optional<String> query(String name) {
        List<String> values = query.get(name);
        return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    public String bodyText() {
        return new String(body, StandardCharsets.UTF_8);
    }

    /** Cookie value by name, if present. */
    public Optional<String> cookie(String name) {
        Optional<String> header = header("cookie");
        if (header.isEmpty()) {
            return Optional.empty();
        }
        for (String part : header.get().split(";")) {
            String p = part.trim();
            int eq = p.indexOf('=');
            if (eq > 0 && p.substring(0, eq).equals(name)) {
                return Optional.of(p.substring(eq + 1));
            }
        }
        return Optional.empty();
    }
}
