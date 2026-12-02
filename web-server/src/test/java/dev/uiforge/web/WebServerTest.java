package dev.uiforge.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class WebServerTest {

    private WebServer server;

    private static int freePort() throws IOException {
        try (ServerSocket s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }

    @AfterEach
    void stop() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void servesRoutesWithSecurityHeadersAnd404() throws Exception {
        int port = freePort();
        List<String> logged = new ArrayList<>();
        server = new WebServer(new WebServerSettings("127.0.0.1", port, "", false), 64 * 1024, logged::add);
        server.route(req -> req.path().equals("/hello") ? Optional.of(HttpResponse.text(200, "hi " + req.query("n").orElse("?")))
                : Optional.empty());
        server.route(StaticRoutes.bytes("/blob", v -> new byte[] {1, 2, 3}, "application/octet-stream", "abc"));
        server.start();
        assertTrue(server.isRunning());
        assertTrue(logged.get(0).contains("loopback"));

        HttpClient client = HttpClient.newHttpClient();
        var ok = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/hello?n=there")).build(),
                BodyHandlers.ofString());
        assertEquals(200, ok.statusCode());
        assertEquals("hi there", ok.body());
        assertEquals("nosniff", ok.headers().firstValue("x-content-type-options").orElseThrow());
        assertEquals("DENY", ok.headers().firstValue("x-frame-options").orElseThrow());
        assertEquals("no-store", ok.headers().firstValue("cache-control").orElseThrow());
        assertTrue(ok.headers().firstValue("content-security-policy").orElseThrow().contains("default-src 'none'"));

        var missing = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/nope")).build(),
                BodyHandlers.ofString());
        assertEquals(404, missing.statusCode());

        var blob = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/blob")).build(),
                BodyHandlers.ofByteArray());
        assertEquals(200, blob.statusCode());
        assertEquals(3, blob.body().length);
        assertEquals("\"abc\"", blob.headers().firstValue("etag").orElseThrow());
        var cached = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/blob"))
                .header("If-None-Match", "\"abc\"").build(), BodyHandlers.ofByteArray());
        assertEquals(304, cached.statusCode());

        var post = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/blob"))
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("x")).build(), BodyHandlers.ofString());
        assertEquals(405, post.statusCode());
    }

    @Test
    void oversizedBodiesAreRejectedByTheAggregator() throws Exception {
        int port = freePort();
        server = new WebServer(new WebServerSettings("127.0.0.1", port, "", false), 1024, s -> { });
        server.route(req -> Optional.of(HttpResponse.text(200, "len=" + req.body().length)));
        server.start();
        HttpClient client = HttpClient.newHttpClient();
        var small = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/x"))
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("a".repeat(500))).build(), BodyHandlers.ofString());
        assertEquals("len=500", small.body());
        var big = client.send(java.net.http.HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/x"))
                .POST(java.net.http.HttpRequest.BodyPublishers.ofString("a".repeat(5000))).build(), BodyHandlers.ofString());
        assertEquals(413, big.statusCode());
    }

    @Test
    void refusesRemoteBindWithoutOptIn() {
        WebServerSettings remote = new WebServerSettings("0.0.0.0", 8085, "", false);
        assertTrue(!remote.isPermitted());
        server = new WebServer(remote, 1024, s -> { });
        assertThrows(IllegalStateException.class, () -> server.start());
        assertTrue(new WebServerSettings("0.0.0.0", 8085, "https://ui.example.org", true).isPermitted());
        assertEquals("https://ui.example.org", new WebServerSettings("127.0.0.1", 8085, "https://ui.example.org/", false).effectivePublicUrl());
        assertEquals("http://127.0.0.1:8085", new WebServerSettings("127.0.0.1", 8085, "", false).effectivePublicUrl());
    }

    @Test
    void requestHelpers() {
        HttpRequest r = new HttpRequest("GET", "/p", java.util.Map.of("a", List.of("1", "2")),
                java.util.Map.of("cookie", "s=abc; t=1"), "body".getBytes(StandardCharsets.UTF_8), null);
        assertEquals("1", r.query("a").orElseThrow());
        assertEquals("abc", r.cookie("s").orElseThrow());
        assertEquals("1", r.cookie("t").orElseThrow());
        assertTrue(r.cookie("u").isEmpty());
        assertEquals("body", r.bodyText());
        assertEquals("text/css; charset=utf-8", StaticRoutes.contentType("a/b.css"));
        assertEquals("application/octet-stream", StaticRoutes.contentType("noext"));
    }
}
