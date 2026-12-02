package dev.uiforge.core.model;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

/** A screen or HUD element. */
public sealed interface Element {

    Common common();

    default String id() {
        return common().id();
    }

    record Image(Common common, String image, OptionalInt width, OptionalInt height, double scale, double opacity,
                 Optional<Rgb> tint, Optional<Animation> animation) implements Element { }

    record Text(Common common, TextStyle style) implements Element { }

    record Button(Common common, Optional<String> image, int width, int height, double scale, double opacity,
                  Optional<Rgb> tint, Optional<TextStyle> label, Map<ButtonState.Kind, ButtonState> states,
                  Optional<String> enabledIf, Optional<String> permission, Actions actions) implements Element {
        public Button {
            states = Map.copyOf(states);
        }

        public ButtonState state(ButtonState.Kind kind) {
            return states.getOrDefault(kind, ButtonState.NONE);
        }
    }

    record Slot(Common common, int slot, Optional<SlotItem> item, Actions actions) implements Element { }

    record Group(Common common, List<Element> children) implements Element {
        public Group {
            children = List.copyOf(children);
        }
    }

    /** Item shown in a slot element. */
    record SlotItem(String material, Optional<String> name, List<String> lore, Optional<String> itemModel, int amount) {
        public SlotItem {
            lore = List.copyOf(lore);
        }
    }
}
