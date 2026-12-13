package org.sterl.llmpeon.parts.widget.model;

/** Scroll lock state - while locked, appended chat output must not jump the view to the bottom. */
public record SetScrollLockCommand(boolean locked) implements UiCommand {

    @Override
    public String type() { return "setScrollLock"; }
}