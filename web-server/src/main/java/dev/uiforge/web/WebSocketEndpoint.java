package dev.uiforge.web;

import java.util.Optional;

/**
 * Receives WebSocket upgrades on one path. Phase 5 implements the live-sync protocol on top of it; the server core
 * only does the handshake, origin check and frame plumbing.
 */
public interface WebSocketEndpoint {

    /** One connected socket, usable from any thread. */
    interface Connection {
        void sendText(String text);

        void close(int code, String reason);

        boolean isOpen();

        String id();

        /** Attribute storage for the session the protocol layer attaches. */
        void attach(Object attachment);

        Object attachment();
    }

    /** The path this endpoint lives on, e.g. {@code /ws}. */
    String path();

    /**
     * Called before the handshake with the HTTP upgrade request; return empty to accept, or a status code to refuse
     * (401 for a bad token, 403 for a bad origin).
     */
    Optional<Integer> authorize(HttpRequest upgradeRequest);

    void onOpen(Connection connection, HttpRequest upgradeRequest);

    void onText(Connection connection, String text);

    void onClose(Connection connection);
}
