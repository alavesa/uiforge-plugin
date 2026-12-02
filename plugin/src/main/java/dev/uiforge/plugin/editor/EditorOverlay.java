package dev.uiforge.plugin.editor;

import dev.uiforge.core.layout.Placed;
import dev.uiforge.core.layout.Viewport;
import dev.uiforge.core.model.Anchor;
import dev.uiforge.core.model.Common;
import dev.uiforge.core.model.Element;
import dev.uiforge.core.model.Rgb;
import dev.uiforge.core.model.TextStyle;
import dev.uiforge.plugin.screen.ScreenSession;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** Builds the editor's overlay elements: selection outline, rulers, optional grid, status line. All ids start with {@code __ed_}. */
public final class EditorOverlay {

    public static final String PREFIX = "__ed_";
    private static final Rgb SELECTION = Rgb.parse("#FFD166");
    private static final Rgb GRAB = Rgb.parse("#6B9CFF");
    private static final Rgb RULER = Rgb.parse("#8891A0");
    private static final Rgb GRID = Rgb.parse("#FFFFFF");

    private EditorOverlay() {
    }

    private static Element.Image line(String id, int x, int y, int w, int h, Rgb color, double opacity, int z) {
        return new Element.Image(new Common(PREFIX + id, Anchor.TOP_LEFT, x, y, z, true, Optional.empty(), true),
                ScreenSession.FILL_IMAGE, OptionalInt.of(Math.max(1, w)), OptionalInt.of(Math.max(1, h)), 1, opacity, Optional.of(color),
                Optional.empty());
    }

    public static List<Element> build(Viewport vp, Optional<Placed> selected, boolean grabbed, boolean grid, int gridSize,
                                      String status, boolean dirty) {
        List<Element> out = new ArrayList<>();
        // Rulers along the top and left edges with a tick every grid step (every 4th tick longer).
        out.add(line("ruler_top", 0, 0, vp.width(), 1, RULER, 0.6, 900));
        out.add(line("ruler_left", 0, 0, 1, vp.height(), RULER, 0.6, 900));
        int n = 0;
        for (int x = 0; x < vp.width(); x += gridSize) {
            out.add(line("tx" + x, x, 0, 1, (n++ % 4 == 0) ? 4 : 2, RULER, 0.8, 901));
        }
        n = 0;
        for (int y = 0; y < vp.height(); y += gridSize) {
            out.add(line("ty" + y, 0, y, (n++ % 4 == 0) ? 4 : 2, 1, RULER, 0.8, 901));
        }
        if (grid) {
            for (int x = gridSize; x < vp.width(); x += gridSize) {
                out.add(line("gx" + x, x, 0, 1, vp.height(), GRID, 0.08, 890));
            }
            for (int y = gridSize; y < vp.height(); y += gridSize) {
                out.add(line("gy" + y, 0, y, vp.width(), 1, GRID, 0.08, 890));
            }
        }
        selected.ifPresent(p -> {
            Rgb c = grabbed ? GRAB : SELECTION;
            int x = p.x() - 1;
            int y = p.y() - 1;
            int w = p.width() + 2;
            int h = p.height() + 2;
            out.add(line("sel_t", x, y, w, 1, c, 1, 950));
            out.add(line("sel_b", x, y + h - 1, w, 1, c, 1, 950));
            out.add(line("sel_l", x, y, 1, h, c, 1, 950));
            out.add(line("sel_r", x + w - 1, y, 1, h, c, 1, 950));
        });
        TextStyle style = new TextStyle((dirty ? "* " : "") + status, TextStyle.DEFAULT_FONT, Rgb.WHITE, false, Optional.empty(),
                false, false, TextStyle.Align.CENTER, OptionalInt.empty());
        out.add(line("status_bg", 0, vp.height() - 12, vp.width(), 12, Rgb.BLACK, 0.6, 940));
        out.add(new Element.Text(new Common(PREFIX + "status", Anchor.TOP_CENTER, 0, vp.height() - 10, 960, true, Optional.empty(), true), style));
        return out;
    }
}
