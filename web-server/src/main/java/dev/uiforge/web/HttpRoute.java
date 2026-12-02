package dev.uiforge.web;

import java.util.Optional;

/** A request handler. Routes are matched in registration order; the first one that returns a response wins. */
public interface HttpRoute {
    /** Returns a response when this route handles the request, otherwise empty to let the next route try. */
    Optional<HttpResponse> handle(HttpRequest request);
}
