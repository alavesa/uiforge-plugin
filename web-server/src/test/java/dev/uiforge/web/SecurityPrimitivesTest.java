package dev.uiforge.web;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SecurityPrimitivesTest {

    @Test
    void tokensAreSingleUseAndExpire() throws InterruptedException {
        TokenService ts = new TokenService(50, 60_000);
        UUID player = UUID.randomUUID();
        TokenService.Issued issued = ts.issue(player, "Piia", Set.of("edit"));
        assertTrue(issued.token().length() >= 40);
        assertTrue(ts.redeem("not-a-token").isEmpty());
        Optional<TokenService.Session> session = ts.redeem(issued.token());
        assertTrue(session.isPresent());
        assertTrue(ts.redeem(issued.token()).isEmpty(), "single use");
        assertTrue(session.get().has("edit"));
        assertFalse(session.get().has("delete"));
        TokenService.Issued expiring = ts.issue(player, "Piia", Set.of());
        Thread.sleep(80);
        assertTrue(ts.redeem(expiring.token()).isEmpty(), "expired");
        TokenService.Issued a = ts.issue(player, "Piia", Set.of());
        TokenService.Issued b = ts.issue(player, "Piia", Set.of());
        assertTrue(ts.redeem(a.token()).isEmpty(), "a newer token revokes the previous one");
        assertTrue(ts.redeem(b.token()).isPresent());
    }

    @Test
    void sessionsAndCsrf() throws InterruptedException {
        TokenService ts = new TokenService(60_000, 40);
        TokenService.Session s = ts.redeem(ts.issue(UUID.randomUUID(), "P", Set.of("admin")).token()).orElseThrow();
        assertTrue(s.has("anything"), "admin scope implies all");
        assertEquals(s.id(), ts.session(s.id()).orElseThrow().id());
        assertTrue(ts.session("x" + s.id().substring(1)).isEmpty());
        assertTrue(ts.csrfValid(s, s.csrf()));
        assertFalse(ts.csrfValid(s, s.csrf() + "x"));
        assertFalse(ts.csrfValid(s, null));
        assertTrue(TokenService.cookie(s, true).contains("Secure"));
        assertTrue(TokenService.cookie(s, false).contains("HttpOnly; SameSite=Strict"));
        Thread.sleep(60);
        assertTrue(ts.session(s.id()).isEmpty(), "idle session expired");
    }

    @Test
    void rateLimiterAllowsBurstThenRefuses() {
        RateLimiter limiter = new RateLimiter(60);
        int allowed = 0;
        for (int i = 0; i < 100; i++) {
            if (limiter.tryAcquire("1.2.3.4")) {
                allowed++;
            }
        }
        assertEquals(10, allowed, "burst is a sixth of the per-minute budget");
        assertTrue(limiter.tryAcquire("other"), "keys are independent");
    }

    @Test
    void originChecks() {
        assertEquals("https://ui.example.org", Origins.originOf("https://ui.example.org/path").orElseThrow());
        assertEquals("http://127.0.0.1:8085", Origins.originOf("http://127.0.0.1:8085").orElseThrow());
        assertEquals("https://x.org", Origins.originOf("https://x.org:443/").orElseThrow());
        assertTrue(Origins.originOf("garbage").isEmpty());
        HttpRequest same = req(Map.of("origin", "http://127.0.0.1:8085", "host", "127.0.0.1:8085"));
        assertTrue(Origins.sameOrigin(same, ""));
        HttpRequest other = req(Map.of("origin", "http://evil.example", "host", "127.0.0.1:8085"));
        assertFalse(Origins.sameOrigin(other, ""));
        assertTrue(Origins.sameOrigin(req(Map.of("origin", "https://ui.example.org")), "https://ui.example.org"));
        assertFalse(Origins.sameOrigin(req(Map.of("origin", "http://ui.example.org")), "https://ui.example.org"));
        assertTrue(Origins.sameOrigin(req(Map.of()), ""), "no origin header (curl) passes; CSRF still applies");
        assertFalse(Origins.sameOrigin(req(Map.of("sec-fetch-site", "cross-site")), ""));
    }

    private static HttpRequest req(Map<String, String> headers) {
        return new HttpRequest("POST", "/api/x", Map.of(), headers, new byte[0], null);
    }

    @Test
    void jsonHelpers() {
        assertTrue(JsonUtil.parseObject("{\"a\":1}").isPresent());
        assertTrue(JsonUtil.parseObject("[1]").isEmpty());
        assertTrue(JsonUtil.parseObject("nope").isEmpty());
        assertEquals(400, JsonUtil.fail(400, "x", "y").status());
        assertEquals(List.of("a"), List.of("a"));
    }
}
