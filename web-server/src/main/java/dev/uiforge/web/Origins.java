package dev.uiforge.web;

import java.net.URI;
import java.util.Optional;

/** Origin checks for WebSocket upgrades and state-changing requests. */
public final class Origins {

    private Origins() {
    }

    /** scheme://host[:port] of a URL, lower-case, without default ports. */
    public static Optional<String> originOf(String url) {
        try {
            URI u = URI.create(url);
            if (u.getScheme() == null || u.getHost() == null) {
                return Optional.empty();
            }
            int port = u.getPort();
            boolean defaultPort = port == -1 || (u.getScheme().equals("http") && port == 80) || (u.getScheme().equals("https") && port == 443);
            return Optional.of(u.getScheme().toLowerCase(java.util.Locale.ROOT) + "://" + u.getHost().toLowerCase(java.util.Locale.ROOT)
                    + (defaultPort ? "" : ":" + port));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * A request is same-origin when its Origin header matches the public URL's origin, or, when no public URL is set,
     * when it matches {@code http://<Host header>}. Requests without an Origin header are allowed only when they also
     * carry no {@code Sec-Fetch-Site} other than {@code same-origin}/{@code none} (non-browser clients, curl).
     */
    public static boolean sameOrigin(HttpRequest request, String publicUrl) {
        Optional<String> origin = request.header("origin").map(o -> o.toLowerCase(java.util.Locale.ROOT));
        Optional<String> site = request.header("sec-fetch-site");
        if (origin.isEmpty()) {
            return site.map(s -> s.equals("same-origin") || s.equals("none")).orElse(true);
        }
        Optional<String> expected = publicUrl == null || publicUrl.isBlank() ? Optional.empty() : originOf(publicUrl);
        if (expected.isPresent()) {
            return origin.get().equals(expected.get());
        }
        Optional<String> host = request.header("host");
        return host.isPresent() && (origin.get().equals("http://" + host.get().toLowerCase(java.util.Locale.ROOT))
                || origin.get().equals("https://" + host.get().toLowerCase(java.util.Locale.ROOT)));
    }
}
