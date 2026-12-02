package dev.uiforge.plugin.web;

import dev.uiforge.core.pack.DeterministicZip;
import dev.uiforge.web.HttpRequest;
import dev.uiforge.web.HttpResponse;
import dev.uiforge.web.HttpRoute;
import dev.uiforge.web.StaticRoutes;
import java.io.IOException;
import java.io.InputStream;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Serves the web editor bundle from the jar ({@code web/} resources). Only paths that exist as resources are served
 * (no directory listing, no traversal: the path is normalised and must not contain {@code ..}). When the bundle was
 * not built, {@code /} explains how to build it.
 */
public final class StaticBundleRoute implements HttpRoute {

    private static final String CSP = "default-src 'self'; img-src 'self' data: blob:; style-src 'self' 'unsafe-inline'; "
            + "connect-src 'self' ws: wss:; object-src 'none'; base-uri 'none'; frame-ancestors 'none'";

    private final ClassLoader loader;
    private final Map<String, byte[]> cache = new ConcurrentHashMap<>();
    private final Map<String, String> etags = new ConcurrentHashMap<>();

    public StaticBundleRoute(ClassLoader loader) {
        this.loader = loader;
    }

    @Override
    public Optional<HttpResponse> handle(HttpRequest request) {
        String path = request.path();
        if (path.startsWith("/api/") || path.startsWith("/pack/") || path.equals("/ws") || path.equals("/login")) {
            return Optional.empty();
        }
        if (!request.method().equals("GET") && !request.method().equals("HEAD")) {
            return Optional.empty();
        }
        String resource = path.equals("/") ? "index.html" : path.substring(1);
        if (resource.contains("..") || resource.contains("//") || resource.startsWith("/") || resource.contains("\\")) {
            return Optional.of(HttpResponse.notFound());
        }
        byte[] body = load(resource);
        if (body == null) {
            if (resource.equals("index.html")) {
                return Optional.of(HttpResponse.html(503, "<!doctype html><title>UIForge</title><h1>Editor bundle not built</h1>"
                        + "<p>Run <code>cd web-editor &amp;&amp; npm install &amp;&amp; npm run build</code>, then rebuild the plugin jar.</p>")
                        .header("Content-Security-Policy", "default-src 'none'; style-src 'unsafe-inline'"));
            }
            return Optional.of(HttpResponse.notFound());
        }
        String etag = '"' + etags.get(resource) + '"';
        if (request.header("if-none-match").map(etag::equals).orElse(false)) {
            return Optional.of(HttpResponse.empty(304).header("ETag", etag));
        }
        HttpResponse response = HttpResponse.of(200, request.method().equals("HEAD") ? new byte[0] : body, StaticRoutes.contentType(resource))
                .header("ETag", etag);
        if (resource.endsWith(".html")) {
            response.header("Content-Security-Policy", CSP).header("Cache-Control", "no-cache");
        } else {
            response.header("Cache-Control", "public, max-age=31536000, immutable");
        }
        return Optional.of(response);
    }

    private byte[] load(String resource) {
        byte[] cached = cache.get(resource);
        if (cached != null) {
            return cached;
        }
        try (InputStream in = loader.getResourceAsStream("web/" + resource)) {
            if (in == null) {
                return null;
            }
            byte[] bytes = in.readAllBytes();
            cache.put(resource, bytes);
            etags.put(resource, DeterministicZip.sha1Hex(bytes).substring(0, 16));
            return bytes;
        } catch (IOException e) {
            return null;
        }
    }

    public boolean bundlePresent() {
        return load("index.html") != null;
    }
}
