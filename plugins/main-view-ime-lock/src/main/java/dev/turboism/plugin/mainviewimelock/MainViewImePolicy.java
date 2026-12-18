package dev.turboism.plugin.mainviewimelock;

import java.awt.Component;
import java.awt.Container;
import java.awt.Frame;
import java.awt.TextComponent;
import java.awt.Window;
import java.util.Locale;
import java.util.Objects;
import javax.swing.JLabel;
import javax.swing.text.JTextComponent;

/** Classifies AWT focus targets to decide whether IME composition must be suspended. */
final class MainViewImePolicy {

    /** Scope strategies selectable from Plugin Settings. */
    enum Scope {
        CANVAS_ONLY("canvas-only"),
        MAIN_WINDOW_NON_TEXT("main-window"),
        ALL_CUBISM_WINDOWS("all-cubism-windows");

        private final String configValue;

        Scope(final String configValue) {
            this.configValue = configValue;
        }

        String configValue() {
            return configValue;
        }

        /** Parses a persisted scope identifier, falling back to {@link #MAIN_WINDOW_NON_TEXT}. */
        static Scope fromConfigValue(final String raw) {
            if (raw != null) {
                final String trimmed = raw.strip();
                for (final Scope scope : values()) {
                    if (scope.configValue.equalsIgnoreCase(trimmed)) {
                        return scope;
                    }
                }
            }
            return MAIN_WINDOW_NON_TEXT;
        }
    }

    private static final String JOGL_GL_JPANEL_CLASS = "com.jogamp.opengl.awt.GLJPanel";
    private static final String JOGL_GL_CANVAS_CLASS = "com.jogamp.opengl.awt.GLCanvas";
    private static final String CUBISM_FRAME_TITLE_PREFIX = "Live2D Cubism";
    private static final String IDENTIFIER_LABEL_SUFFIX = "ID";

    private MainViewImePolicy() {}

    /**
     * Returns whether IME composition should be disabled for the given focus pair and scope.
     *
     * @param scope active lock scope selected by the user
     * @param focusedWindow active top-level window owning focus, or null
     * @param focusOwner currently focused AWT component, or null
     * @param knownMainFrame previously identified main Cubism frame, or null
     * @return true when IME must be suspended to protect single-letter shortcuts
     */
    static boolean shouldDisableInputMethods(
            final Scope scope, final Window focusedWindow, final Component focusOwner, final Window knownMainFrame) {
        Objects.requireNonNull(scope, "scope");
        if (focusOwner == null || isEditableTextComponent(focusOwner)) {
            return false;
        }
        return switch (scope) {
            case CANVAS_ONLY -> isOpenGlViewport(focusOwner);
            case MAIN_WINDOW_NON_TEXT -> isMainWindowTarget(focusedWindow, focusOwner, knownMainFrame);
            case ALL_CUBISM_WINDOWS -> focusedWindow != null;
        };
    }

    /** Returns true when the component accepts live user text entry. */
    static boolean isEditableTextComponent(final Component component) {
        if (component instanceof JTextComponent text) {
            return text.isEditable();
        }
        return component instanceof TextComponent text && text.isEditable();
    }

    /** Returns true when the editable field edits an identifier label and accepts ASCII only. */
    static boolean isIdentifierTextField(final Component component) {
        if (!isEditableTextComponent(component)) {
            return false;
        }
        final Container parent = component.getParent();
        if (parent == null) {
            return false;
        }
        for (final Component sibling : parent.getComponents()) {
            if (sibling == component || !(sibling instanceof JLabel label)) {
                continue;
            }
            final String text = label.getText();
            if (text != null && text.strip().toUpperCase(Locale.ROOT).endsWith(IDENTIFIER_LABEL_SUFFIX)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the component or any superclass is a JOGL viewport surface. */
    static boolean isOpenGlViewport(final Component component) {
        for (Class<?> type = component.getClass(); type != null; type = type.getSuperclass()) {
            final String name = type.getName();
            if (JOGL_GL_JPANEL_CLASS.equals(name) || JOGL_GL_CANVAS_CLASS.equals(name)) {
                return true;
            }
        }
        return false;
    }

    /** Returns true when the frame title identifies the main Cubism Editor window. */
    static boolean isCubismMainFrameTitle(final Frame frame) {
        final String title = frame.getTitle();
        return title != null && title.startsWith(CUBISM_FRAME_TITLE_PREFIX);
    }

    private static boolean isMainWindowTarget(
            final Window focusedWindow, final Component focusOwner, final Window knownMainFrame) {
        if (isOpenGlViewport(focusOwner)) {
            return true;
        }
        if (!(focusedWindow instanceof Frame frame)) {
            return false;
        }
        if (knownMainFrame != null && focusedWindow == knownMainFrame) {
            return true;
        }
        return isCubismMainFrameTitle(frame);
    }
}
