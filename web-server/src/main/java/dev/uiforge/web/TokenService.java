package dev.uiforge.web;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One-time login tokens and the sessions they open (docs/WEB_SERVER.md).
 *
 * <ul>
 *   <li>Tokens: 32 random bytes, base64url, single use, expire after the configured TTL, bound to a player and a
 *       permission scope set. Compared in constant time through their SHA-256 digests.</li>
 *   <li>Sessions: random id in an HttpOnly, SameSite=Strict cookie plus a separate CSRF token the page must echo in
 *       the {@code X-UIForge-CSRF} header on every state-changing request. Sliding expiry.</li>
 * </ul>
 */
public final class TokenService {

    public record Issued(String token, long expiresAtMillis) { }

    public record Session(String id, String csrf, UUID player, String playerName, Set<String> scopes, long createdAt) {
        public boolean has(String scope) {
            return scopes.contains(scope) || scopes.contains("admin");
        }
    }

    private record PendingToken(byte[] digest, UUID player, String playerName, Set<String> scopes, long expiresAt) { }

    public static final String COOKIE = "uiforge_session";
    public static final String CSRF_HEADER = "x-uiforge-csrf";

    private final SecureRandom random = new SecureRandom();
    private final Map<String, PendingToken> tokens = new ConcurrentHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final Map<String, Long> lastSeen = new ConcurrentHashMap<>();
    private final long tokenTtlMillis;
    private final long sessionTtlMillis;

    public TokenService(long tokenTtlMillis, long sessionTtlMillis) {
        this.tokenTtlMillis = tokenTtlMillis;
        this.sessionTtlMillis = sessionTtlMillis;
    }

    private String randomToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static byte[] digest(String value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Issues a one-time token for a player. Any previous unredeemed token of that player is revoked. */
    public Issued issue(UUID player, String playerName, Set<String> scopes) {
        sweep();
        tokens.values().removeIf(t -> t.player().equals(player));
        String token = randomToken();
        long expires = System.currentTimeMillis() + tokenTtlMillis;
        // Keyed by the digest's base64 so the raw token never sits in memory longer than this call.
        tokens.put(Base64.getUrlEncoder().encodeToString(digest(token)), new PendingToken(digest(token), player, playerName, Set.copyOf(scopes), expires));
        return new Issued(token, expires);
    }

    /** Redeems a token exactly once; returns the new session. */
    public Optional<Session> redeem(String token) {
        if (token == null || token.length() > 128) {
            return Optional.empty();
        }
        sweep();
        byte[] d = digest(token);
        String key = Base64.getUrlEncoder().encodeToString(d);
        PendingToken pending = tokens.remove(key);
        if (pending == null || !MessageDigest.isEqual(pending.digest(), d) || pending.expiresAt() < System.currentTimeMillis()) {
            return Optional.empty();
        }
        Session session = new Session(randomToken(), randomToken(), pending.player(), pending.playerName(), pending.scopes(),
                System.currentTimeMillis());
        sessions.put(session.id(), session);
        lastSeen.put(session.id(), System.currentTimeMillis());
        return Optional.of(session);
    }

    /** Looks a session up by cookie value (constant-time compare over the stored ids). */
    public Optional<Session> session(String cookieValue) {
        if (cookieValue == null || cookieValue.length() > 128) {
            return Optional.empty();
        }
        sweep();
        byte[] probe = cookieValue.getBytes(StandardCharsets.UTF_8);
        for (Session s : sessions.values()) {
            if (MessageDigest.isEqual(s.id().getBytes(StandardCharsets.UTF_8), probe)) {
                lastSeen.put(s.id(), System.currentTimeMillis());
                return Optional.of(s);
            }
        }
        return Optional.empty();
    }

    public boolean csrfValid(Session session, String header) {
        return header != null && MessageDigest.isEqual(session.csrf().getBytes(StandardCharsets.UTF_8), header.getBytes(StandardCharsets.UTF_8));
    }

    public void revoke(String sessionId) {
        sessions.remove(sessionId);
        lastSeen.remove(sessionId);
    }

    public void revokePlayer(UUID player) {
        sessions.values().removeIf(s -> s.player().equals(player));
        tokens.values().removeIf(t -> t.player().equals(player));
    }

    public List<Session> sessions() {
        sweep();
        return List.copyOf(sessions.values());
    }

    private void sweep() {
        long now = System.currentTimeMillis();
        tokens.values().removeIf(t -> t.expiresAt() < now);
        sessions.keySet().removeIf(id -> now - lastSeen.getOrDefault(id, 0L) > sessionTtlMillis);
    }

    /** Set-Cookie header value for a session. */
    public static String cookie(Session session, boolean secure) {
        return COOKIE + "=" + session.id() + "; Path=/; HttpOnly; SameSite=Strict" + (secure ? "; Secure" : "");
    }

    public static String clearCookie() {
        return COOKIE + "=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0";
    }
}
