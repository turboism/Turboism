package dev.turboism.plugin.mainviewimelock;

import java.awt.Component;
import java.awt.Frame;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.awt.im.InputContext;
import java.awt.im.InputSubset;
import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/**
 * Observes AWT focus transitions on the EDT and suspends IME according to the active lock policy.
 *
 * <p>All mutating methods must run on the Swing EDT. Tracked components stay weakly referenced so
 * disposed host surfaces remain eligible for garbage collection.
 */
final class MainViewImeLockController {

    private static final String FOCUS_OWNER_PROPERTY = "focusOwner";

    private final Supplier<KeyboardFocusManager> focusManagerSupplier;
    private final PropertyChangeListener focusListener = this::onFocusPropertyChanged;
    private final WeakHashMap<Component, Boolean> disabledComponents = new WeakHashMap<>();
    // Records input contexts switched off so unlock restores the user's previous composition mode.
    private final WeakHashMap<InputContext, Boolean> compositionOverrides = new WeakHashMap<>();

    private KeyboardFocusManager attachedManager;
    private WeakReference<Window> knownMainFrame = new WeakReference<>(null);
    private boolean locked;
    private long focusEpoch;
    private MainViewImePolicy.Scope activeScope = MainViewImePolicy.Scope.MAIN_WINDOW_NON_TEXT;

    MainViewImeLockController() {
        this(KeyboardFocusManager::getCurrentKeyboardFocusManager);
    }

    MainViewImeLockController(final Supplier<KeyboardFocusManager> focusManagerSupplier) {
        this.focusManagerSupplier = Objects.requireNonNull(focusManagerSupplier, "focusManagerSupplier");
    }

    /** Updates the lock state and scope, restoring components before re-evaluating active focus. */
    void applyPolicy(final boolean enabled, final MainViewImePolicy.Scope scope) {
        final MainViewImePolicy.Scope nextScope = Objects.requireNonNull(scope, "scope");
        final boolean scopeChanged = activeScope != nextScope;
        activeScope = nextScope;
        if (enabled) {
            if (scopeChanged) {
                restoreAllComponents();
                restoreCompositionStates();
            }
            locked = true;
            attachIfNeeded();
            applyCurrentFocus();
        } else {
            locked = false;
            detachIfAttached();
            restoreAllComponents();
            restoreCompositionStates();
        }
    }

    /** Detaches the focus listener and restores every component modified by this controller. */
    void close() {
        applyPolicy(false, activeScope);
        knownMainFrame = new WeakReference<>(null);
    }

    /** Returns the number of currently tracked components for verification tests. */
    int trackedComponentCount() {
        return disabledComponents.size();
    }

    private void attachIfNeeded() {
        if (attachedManager != null) {
            return;
        }
        final KeyboardFocusManager manager = focusManagerSupplier.get();
        if (manager == null) {
            return;
        }
        manager.addPropertyChangeListener(FOCUS_OWNER_PROPERTY, focusListener);
        attachedManager = manager;
    }

    private void detachIfAttached() {
        final KeyboardFocusManager manager = attachedManager;
        if (manager == null) {
            return;
        }
        attachedManager = null;
        manager.removePropertyChangeListener(FOCUS_OWNER_PROPERTY, focusListener);
    }

    private void applyCurrentFocus() {
        final KeyboardFocusManager manager = attachedManager;
        if (manager == null) {
            return;
        }
        handleFocusOwner(manager.getFocusedWindow(), manager.getFocusOwner());
    }

    private void onFocusPropertyChanged(final PropertyChangeEvent event) {
        if (!locked) {
            return;
        }
        final Component newFocus = event.getNewValue() instanceof Component component ? component : null;
        final KeyboardFocusManager manager = attachedManager;
        final Window focusedWindow = manager != null ? manager.getFocusedWindow() : null;
        handleFocusOwner(focusedWindow, newFocus);
    }

    private void handleFocusOwner(final Window focusedWindow, final Component focusOwner) {
        focusEpoch++;
        if (focusOwner == null) {
            return;
        }
        if (focusedWindow instanceof Frame && MainViewImePolicy.isOpenGlViewport(focusOwner)) {
            knownMainFrame = new WeakReference<>(focusedWindow);
        }
        if (MainViewImePolicy.shouldDisableInputMethods(activeScope, focusedWindow, focusOwner, knownMainFrame.get())) {
            lockComposition(focusOwner);
            disableInputMethods(focusOwner);
        } else if (MainViewImePolicy.isIdentifierTextField(focusOwner)) {
            if (disabledComponents.remove(focusOwner) != null) {
                focusOwner.enableInputMethods(true);
            }
            lockComposition(focusOwner);
            scheduleEnglishEnforcement(focusOwner);
        } else {
            if (disabledComponents.remove(focusOwner) != null) {
                focusOwner.enableInputMethods(true);
            }
            scheduleCompositionRestore();
        }
    }

    private void scheduleCompositionRestore() {
        if (compositionOverrides.isEmpty()) {
            return;
        }
        final long epoch = focusEpoch;
        SwingUtilities.invokeLater(() -> {
            if (locked && focusEpoch == epoch) {
                restoreCompositionStates();
            }
        });
    }

    private void scheduleEnglishEnforcement(final Component component) {
        final long epoch = focusEpoch;
        SwingUtilities.invokeLater(() -> {
            if (locked && focusEpoch == epoch) {
                enforceEnglishComposition(component);
            }
        });
    }

    private void enforceEnglishComposition(final Component component) {
        final InputContext inputContext = component.getInputContext();
        if (inputContext == null) {
            return;
        }
        final boolean compositionEnabled;
        try {
            compositionEnabled = inputContext.isCompositionEnabled();
        } catch (final UnsupportedOperationException unsupported) {
            return;
        }
        if (!compositionEnabled && compositionOverrides.containsKey(inputContext)) {
            return;
        }
        applyEnglish(inputContext);
        if (compositionEnabled) {
            compositionOverrides.put(inputContext, Boolean.TRUE);
        }
    }

    /** Switches the target input context to English input mode and remembers the prior active state. */
    private void lockComposition(final Component component) {
        final InputContext inputContext = component.getInputContext();
        if (inputContext == null) {
            return;
        }
        final boolean compositionEnabled;
        try {
            compositionEnabled = inputContext.isCompositionEnabled();
        } catch (final UnsupportedOperationException unsupported) {
            return;
        }
        if (!compositionEnabled && compositionOverrides.containsKey(inputContext)) {
            return;
        }
        applyEnglish(inputContext);
        if (compositionEnabled) {
            compositionOverrides.put(inputContext, Boolean.TRUE);
        }
    }

    private static void applyEnglish(final InputContext inputContext) {
        try {
            inputContext.endComposition();
        } catch (final UnsupportedOperationException unsupported) {
            // Inactive compositions may be unsupported on the host input method.
        }
        try {
            inputContext.setCharacterSubsets(new Character.Subset[] {InputSubset.LATIN_DIGITS});
        } catch (final UnsupportedOperationException unsupported) {
            // Input methods without subset control fall back to composition open status.
        }
        try {
            inputContext.setCompositionEnabled(false);
        } catch (final UnsupportedOperationException unsupported) {
            // Composition control is optional for host input methods.
        }
    }

    /** Restores every remembered input context to the locale's native input mode after the lock ends. */
    private void restoreCompositionStates() {
        if (compositionOverrides.isEmpty()) {
            return;
        }
        final List<InputContext> snapshot = new ArrayList<>(compositionOverrides.keySet());
        compositionOverrides.clear();
        for (final InputContext inputContext : snapshot) {
            if (inputContext == null) {
                continue;
            }
            try {
                inputContext.setCharacterSubsets(nativeSubsets(inputContext));
            } catch (final UnsupportedOperationException unsupported) {
                // Input methods without subset control rely on composition open status only.
            }
            try {
                inputContext.setCompositionEnabled(true);
            } catch (final UnsupportedOperationException unsupported) {
                // Composition control is optional for host input methods.
            }
        }
    }

    private static Character.Subset[] nativeSubsets(final InputContext inputContext) {
        final Locale locale = inputContext.getLocale();
        final String language =
                locale != null ? locale.getLanguage() : Locale.getDefault().getLanguage();
        if (Locale.JAPANESE.getLanguage().equals(language)) {
            return new Character.Subset[] {InputSubset.KANJI};
        }
        if (Locale.KOREAN.getLanguage().equals(language)) {
            return new Character.Subset[] {InputSubset.HANJA};
        }
        return new Character.Subset[] {InputSubset.SIMPLIFIED_HANZI};
    }

    private void disableInputMethods(final Component component) {
        final boolean newlyDisabled = disabledComponents.put(component, Boolean.TRUE) == null;
        component.enableInputMethods(false);
        if (newlyDisabled) {
            final InputContext inputContext = component.getInputContext();
            if (inputContext != null) {
                inputContext.endComposition();
            }
        }
    }

    private void restoreAllComponents() {
        if (disabledComponents.isEmpty()) {
            return;
        }
        final List<Component> snapshot = new ArrayList<>(disabledComponents.keySet());
        disabledComponents.clear();
        for (final Component component : snapshot) {
            if (component != null) {
                component.enableInputMethods(true);
            }
        }
    }
}
