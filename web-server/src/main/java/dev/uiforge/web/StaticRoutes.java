package dev.uiforge.web;

import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/** Route helpers shared by the pack host and the editor bundle. */
public final class StaticRoutes {

    private StaticRoutes() {
    }

    /** Serves immutable bytes under an exact path with a strong ETag and long caching. */
    public static HttpRoute bytes(String path, Function<Void, byte[]> supplier, String contentType, String etag) {
        return request -> {
            if (!request.path().equals(path)) {
                return Optional.empty();
            }
            if (!request.method().equals("GET") && !request.method().equals("HEAD")) {
                return Optional.of(HttpResponse.methodNotAllowed());
            }
            if (request.header("if-none-match").map(v -> v.equals('"' + etag + '"')).orElse(false)) {
                return Optional.of(HttpResponse.empty(304).header("ETag", '"' + etag + '"'));
            }
            byte[] body = supplier.apply(null);
            if (body == null) {
                return Optional.of(HttpResponse.notFound());
            }
            return Optional.of(HttpResponse.of(200, request.method().equals("HEAD") ? new byte[0] : body, contentType)
                    .header("ETag", '"' + etag + '"')
                    .header("Cache-Control", "public, max-age=31536000, immutable"));
        };
    }

    /** Content type by file extension for the editor bundle. */
    public static String contentType(String path) {
        int dot = path.lastIndexOf('.');
        String ext = dot < 0 ? "" : path.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
        return Map.of(
                "html", "text/html; charset=utf-8",
                "js", "text/javascript; charset=utf-8",
                "css", "text/css; charset=utf-8",
                "json", "application/json; charset=utf-8",
                "png", "image/png",
                "svg", "image/svg+xml",
                "ico", "image/x-icon",
                "woff2", "font/woff2",
                "zip", "application/zip",
                "map", "application/json").getOrDefault(ext, "application/octet-stream");
    }
}
