package dev.uiforge.web;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/** A response a route produces. Security headers are added by the server for every response. */
public final class HttpResponse {

    private final int status;
    private final byte[] body;
    private final Map<String, String> headers = new LinkedHashMap<>();

    private HttpResponse(int status, byte[] body, String contentType) {
        this.status = status;
        this.body = body;
        if (contentType != null) {
            headers.put("Content-Type", contentType);
        }
    }

    public static HttpResponse of(int status, byte[] body, String contentType) {
        return new HttpResponse(status, body, contentType);
    }

    public static HttpResponse text(int status, String text) {
        return new HttpResponse(status, text.getBytes(StandardCharsets.UTF_8), "text/plain; charset=utf-8");
    }

    public static HttpResponse json(int status, String json) {
        return new HttpResponse(status, json.getBytes(StandardCharsets.UTF_8), "application/json; charset=utf-8");
    }

    public static HttpResponse html(int status, String html) {
        return new HttpResponse(status, html.getBytes(StandardCharsets.UTF_8), "text/html; charset=utf-8");
    }

    public static HttpResponse notFound() {
        return text(404, "not found");
    }

    public static HttpResponse methodNotAllowed() {
        return text(405, "method not allowed");
    }

    public static HttpResponse empty(int status) {
        return new HttpResponse(status, new byte[0], null);
    }

    public HttpResponse header(String name, String value) {
        headers.put(name, value);
        return this;
    }

    public int status() {
        return status;
    }

    public byte[] body() {
        return body;
    }

    public Map<String, String> headers() {
        return headers;
    }
}
