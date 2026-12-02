package dev.uiforge.web;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Objects;

/**
 * Bind settings of the embedded web server, independent of Bukkit. Parsed from {@code config.yml} by the plugin.
 *
 * @param bindAddress address to listen on; {@code 127.0.0.1} unless remote binding is explicitly allowed
 * @param port        TCP port
 * @param publicUrl   URL that clients (players, browsers) use to reach the server; empty means "derive from bind"
 * @param allowRemoteBind whether a non-loopback {@code bindAddress} is accepted (loud warning in the log)
 */
public record WebServerSettings(String bindAddress, int port, String publicUrl, boolean allowRemoteBind) {

    public WebServerSettings {
        Objects.requireNonNull(bindAddress, "bindAddress");
        Objects.requireNonNull(publicUrl, "publicUrl");
        if (port < 1 || port > 65535) {
            throw new IllegalArgumentException("port out of range: " + port);
        }
    }

    /** True when the bind address is a loopback address (the safe default). */
    public boolean isLoopback() {
        try {
            return InetAddress.getByName(bindAddress).isLoopbackAddress();
        } catch (UnknownHostException e) {
            return false;
        }
    }

    /**
     * The settings are usable when either the bind is loopback or remote binding was opted into.
     * Callers refuse to start otherwise.
     */
    public boolean isPermitted() {
        return isLoopback() || allowRemoteBind;
    }

    /** Effective base URL without a trailing slash. */
    public String effectivePublicUrl() {
        if (!publicUrl.isBlank()) {
            return publicUrl.endsWith("/") ? publicUrl.substring(0, publicUrl.length() - 1) : publicUrl;
        }
        return "http://" + bindAddress + ":" + port;
    }
}
