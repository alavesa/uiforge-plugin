package dev.uiforge.core.model;

import java.util.List;

/** Action lists per trigger. Lists are never null. */
public record Actions(List<Action> click, List<Action> rightClick, List<Action> hover) {
    public static final Actions EMPTY = new Actions(List.of(), List.of(), List.of());

    public Actions {
        click = List.copyOf(click);
        rightClick = List.copyOf(rightClick);
        hover = List.copyOf(hover);
    }

    public boolean isEmpty() {
        return click.isEmpty() && rightClick.isEmpty() && hover.isEmpty();
    }
}
