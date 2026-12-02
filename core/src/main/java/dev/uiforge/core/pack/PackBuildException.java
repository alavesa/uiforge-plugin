package dev.uiforge.core.pack;

import dev.uiforge.core.Diagnostic;
import java.util.List;

/** The pack could not be built; every error is listed with its source. */
public final class PackBuildException extends RuntimeException {
    private final List<Diagnostic> diagnostics;

    public PackBuildException(List<Diagnostic> diagnostics) {
        super(diagnostics.stream().filter(Diagnostic::isError).map(Diagnostic::display).reduce((a, b) -> a + "\n" + b)
                .orElse("pack build failed"));
        this.diagnostics = List.copyOf(diagnostics);
    }

    public List<Diagnostic> diagnostics() {
        return diagnostics;
    }
}
