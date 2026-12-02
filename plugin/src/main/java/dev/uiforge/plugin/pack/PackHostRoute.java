package dev.uiforge.plugin.pack;

import dev.uiforge.core.pack.BuiltPack;
import dev.uiforge.web.HttpRequest;
import dev.uiforge.web.HttpResponse;
import dev.uiforge.web.HttpRoute;
import java.util.Optional;

/** Serves {@code /pack/<sha1>.zip} for the current and previous pack, plus {@code /pack/current.zip}. */
public final class PackHostRoute implements HttpRoute {

    private final PackService packs;

    public PackHostRoute(PackService packs) {
        this.packs = packs;
    }

    @Override
    public Optional<HttpResponse> handle(HttpRequest request) {
        String path = request.path();
        if (!path.startsWith("/pack/") || !path.endsWith(".zip")) {
            return Optional.empty();
        }
        if (!request.method().equals("GET") && !request.method().equals("HEAD")) {
            return Optional.of(HttpResponse.methodNotAllowed());
        }
        String name = path.substring("/pack/".length(), path.length() - ".zip".length());
        Optional<BuiltPack> pack = name.equals("current") ? packs.current()
                : name.matches("^[0-9a-f]{40}$") ? packs.bySha1(name) : Optional.empty();
        if (pack.isEmpty()) {
            return Optional.of(HttpResponse.notFound());
        }
        BuiltPack p = pack.get();
        String etag = '"' + p.sha1() + '"';
        if (request.header("if-none-match").map(etag::equals).orElse(false)) {
            return Optional.of(HttpResponse.empty(304).header("ETag", etag));
        }
        byte[] body = request.method().equals("HEAD") ? new byte[0] : p.zip();
        return Optional.of(HttpResponse.of(200, body, "application/zip")
                .header("ETag", etag)
                .header("Content-Disposition", "attachment; filename=\"" + name + ".zip\"")
                .header("Cache-Control", name.equals("current") ? "no-store" : "public, max-age=31536000, immutable"));
    }
}
