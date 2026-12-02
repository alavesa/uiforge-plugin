package dev.uiforge.core.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Cross-file checks: image references, screen references, slot ranges. Produces messages, never throws. */
public final class SemanticChecker {

    /** One finding. {@code source} is the file (for example {@code screens/main_menu.yml}). */
    public record Problem(Severity severity, String source, String path, String message) {
        public enum Severity { ERROR, WARNING }

        public String display() {
            return severity + " " + source + "#" + path + ": " + message;
        }
    }

    private SemanticChecker() {
    }

    public static List<Problem> checkScreen(Screen screen, String source, ImageRegistry images, Set<String> screenIds) {
        List<Problem> out = new ArrayList<>();
        screen.background().flatMap(Background::image).ifPresent(img -> checkImage(out, source, "/background/image", img, images));
        screen.cursorImage().ifPresent(img -> checkImage(out, source, "/cursor/image", img, images));
        checkElements(out, source, "/elements", screen.elements(), images, screenIds);
        if (screen.elements().stream().noneMatch(e -> e instanceof Element.Button || e instanceof Element.Slot)
                && screen.closeKey() == Screen.CloseKey.NONE) {
            out.add(new Problem(Problem.Severity.WARNING, source, "/close-key",
                    "screen has no buttons and no close key; players can only leave through the failsafe"));
        }
        return out;
    }

    public static List<Problem> checkHud(Hud hud, String source, ImageRegistry images, Set<String> screenIds) {
        List<Problem> out = new ArrayList<>();
        checkElements(out, source, "/elements", hud.elements(), images, screenIds);
        return out;
    }

    private static void checkElements(List<Problem> out, String source, String path, List<Element> elements,
                                      ImageRegistry images, Set<String> screenIds) {
        int i = 0;
        for (Element e : elements) {
            String p = path + "/" + i++;
            switch (e) {
                case Element.Image img -> {
                    checkImage(out, source, p + "/image", img.image(), images);
                    img.animation().ifPresent(a -> images.get(img.image()).ifPresent(entry -> {
                        if (entry.frames().count() < 2) {
                            out.add(new Problem(Problem.Severity.WARNING, source, p + "/animation",
                                    "image '" + img.image() + "' is not a frame strip; animation has no effect"));
                        } else if (a.ticksPerFrame() == 1 && entry.frames().count() >= 20) {
                            out.add(new Problem(Problem.Severity.WARNING, source, p + "/animation",
                                    "20+ frames at 1 tick per frame means 20 packets per second per viewer"));
                        }
                    }));
                }
                case Element.Button b -> {
                    b.image().ifPresent(img -> checkImage(out, source, p + "/image", img, images));
                    b.states().forEach((kind, state) -> state.image().ifPresent(img ->
                            checkImage(out, source, p + "/states/" + kind.name().toLowerCase(java.util.Locale.ROOT) + "/image",
                                    img, images)));
                    checkActions(out, source, p + "/actions", b.actions(), screenIds);
                }
                case Element.Slot s -> checkActions(out, source, p + "/actions", s.actions(), screenIds);
                case Element.Group g -> checkElements(out, source, p + "/children", g.children(), images, screenIds);
                case Element.Text t -> {
                    if (t.style().text().isBlank()) {
                        out.add(new Problem(Problem.Severity.WARNING, source, p + "/text", "empty text element"));
                    }
                }
            }
        }
    }

    private static void checkActions(List<Problem> out, String source, String path, Actions actions, Set<String> screenIds) {
        checkActionList(out, source, path + "/click", actions.click(), screenIds);
        checkActionList(out, source, path + "/right-click", actions.rightClick(), screenIds);
        checkActionList(out, source, path + "/hover", actions.hover(), screenIds);
    }

    private static void checkActionList(List<Problem> out, String source, String path, List<Action> list, Set<String> screenIds) {
        int i = 0;
        for (Action a : list) {
            if (a instanceof Action.OpenScreen open && !screenIds.contains(open.screen())) {
                out.add(new Problem(Problem.Severity.ERROR, source, path + "/" + i + "/screen",
                        "unknown screen '" + open.screen() + "'"));
            }
            if (a instanceof Action.RunAsConsole) {
                out.add(new Problem(Problem.Severity.WARNING, source, path + "/" + i,
                        "run-as-console requires actions.allow-run-as-console and the admin permission"));
            }
            i++;
        }
    }

    private static void checkImage(List<Problem> out, String source, String path, String key, ImageRegistry images) {
        if (!images.contains(key)) {
            out.add(new Problem(Problem.Severity.ERROR, source, path, "unknown image '" + key + "' (not in images.yml)"));
        }
    }
}
