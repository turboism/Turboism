package dev.turboism.internal.core;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Objects;

/**
 * Runtime-owned keyboard shortcut authority consumed by the framework shell.
 *
 * <p>The service intercepts the host's AWT key dispatch for two target families:</p>
 * <ul>
 *   <li>{@link Scope#PLUGIN} rows — one per registered action of every plugin (including the
 *       {@code turboism.core} shell identity); a bound key invokes the action through the
 *       normal action router.</li>
 *   <li>{@link Scope#NATIVE} rows — Cubism menu/tool shortcuts modelled as a native keystroke
 *       the host already understands plus the keystroke the user wants to press instead.
 *       Rebound keys are translated into the native keystroke before the host sees them, and
 *       the replaced native keystroke is consumed so the old binding no longer fires.</li>
 * </ul>
 *
 * <p>Every row carries a tri-state user binding: unset (declared/native default applies),
 * bound to an explicit keystroke, or disabled. Bindings are persisted by the runtime; the
 * shell only reads snapshots and issues mutations through this interface.</p>
 */
public interface KeybindingService {

    /** Maximum accepted byte size (UTF-8) for an imported or persisted keybinding profile. */
    long MAX_PROFILE_BYTES = 256L * 1024L;

    /**
     * Returns every known row in stable display order: plugin rows first (sorted by owner and
     * action id), then native rows (seeded rows followed by custom rows in insertion order).
     * Plugin rows appear and disappear with action registration, so callers re-read the
     * snapshot after refreshing.
     *
     * @return the snapshot
     */
    List<Row> snapshot();

    /**
     * Binds {@code rowId} to {@code keystroke} in canonical text form such as
     * {@code "Ctrl+Shift+S"}. If another row already holds the keystroke it is shadowed, not
     * cleared — {@link Row#conflict()} marks it in the next snapshot.
     *
     * @throws IllegalArgumentException if the row is unknown or the keystroke text is invalid
     * @param rowId the row ID
     * @param keystroke the keystroke
     */
    void bind(String rowId, String keystroke);

    /**
     * Disables {@code rowId}: plugin rows stop invoking, and for native rows the native
     * keystroke itself is consumed so the host shortcut is fully suppressed.
     *
     * @param rowId the row ID
     */
    void disable(String rowId);

    /**
     * Clears the user binding on {@code rowId}: plugin rows fall back to their declared
     * default shortcut, native rows fall back to their native keystroke.
     *
     * @param rowId the row ID
     */
    void reset(String rowId);

    /**
     * Edits the native keystroke a {@link Scope#NATIVE} row translates into — the key the host
     * application already treats as that command's shortcut.
     *
     * @throws IllegalArgumentException if the row is unknown, not native, or the text is invalid
     * @param rowId the row ID
     * @param nativeStroke the native stroke
     */
    void setNativeStroke(String rowId, String nativeStroke);

    /**
     * Adds a custom {@link Scope#NATIVE} row translating a user-named command's existing host
     * keystroke. Returns the new row id.
     *
     * @throws IllegalArgumentException if the label or keystroke text is invalid
     * @param label the label
     * @param nativeStroke the native stroke
     * @return the add native command
     */
    String addNativeCommand(String label, String nativeStroke);

    /**
     * Removes a custom native row. Built-in seeded rows and plugin rows are not removable.
     *
     * @throws IllegalStateException if the row does not exist or is not removable
     * @param rowId the row ID
     */
    void removeRow(String rowId);

    /**
     * Resets every user keybinding customization: clears all plugin binding overrides, resets all
     * built-in native rows to their host defaults, and removes all custom native rows.
     */
    void resetAll();

    /**
     * Serializes the current keybinding profile (user overrides and custom native rows) to a
     * versioned JSON document suitable for export and later import.
     *
     * @return the serialized JSON keybinding profile
     */
    String exportProfileJson();

    /**
     * Replaces the current keybinding customizations with the bindings described by {@code json}.
     * The payload is validated completely before any active binding is modified; malformed,
     * oversized, or unsupported profiles are rejected without side effects.
     *
     * @param json the serialized JSON keybinding profile
     * @throws IllegalArgumentException if {@code json} is null, blank, oversized, malformed,
     *     uses an unsupported version, or contains invalid keystrokes or entries
     */
    void importProfileJson(String json);

    /**
     * Suspends global interception until the returned registration is closed — used by the
     * keybinding capture dialog so the keys being recorded are not themselves intercepted.
     * Suspensions nest; interception resumes when the outermost one closes.
     *
     * @return the suspend interception
     */
    Registration suspendInterception();

    /** The target family a keybinding row addresses. */
    enum Scope {
        /** A keystroke translated into the host's own shortcut. */
        NATIVE,
        /** A keystroke invoking a registered plugin action. */
        PLUGIN
    }

    /**
     * One row in the keybinding table.
     *
     * @param id stable row identity accepted by every mutating call
     * @param scope {@link Scope#NATIVE} or {@link Scope#PLUGIN}
     * @param owner display owner: the plugin display name for plugin rows, empty for native rows
     * @param label display label of the command or action
     * @param pluginId owning plugin id for plugin rows, empty otherwise
     * @param actionId action id for plugin rows, empty otherwise
     * @param declaredStroke the plugin-declared default shortcut for plugin rows, empty when none
     * @param nativeStroke the host keystroke a native row translates into, empty for plugin rows
     * @param effectiveStroke the keystroke currently triggering the row, empty when unbound
     * @param disabled whether the user explicitly disabled this row
     * @param conflict whether {@code effectiveStroke} is shadowed by another row's binding
     * @param removable whether {@link #removeRow(String)} accepts this row
     * @param conflictWinner display label of the higher-priority row shadowing this row, empty when not conflicted
     */
    record Row(
            String id,
            Scope scope,
            String owner,
            String label,
            String pluginId,
            String actionId,
            String declaredStroke,
            String nativeStroke,
            String effectiveStroke,
            boolean disabled,
            boolean conflict,
            boolean removable,
            String conflictWinner) {
        /**
         * Creates a new {@code Row} instance.
         *
         * @param id the ID
         * @param scope the scope
         * @param owner the owner
         * @param label the label
         * @param pluginId the plugin ID
         * @param actionId the action ID
         * @param declaredStroke the declared stroke
         * @param nativeStroke the native stroke
         * @param effectiveStroke the effective stroke
         * @param disabled the disabled
         * @param conflict the conflict
         * @param removable the removable
         * @param conflictWinner the conflict winner
         */
        public Row {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(scope, "scope");
            owner = owner == null ? "" : owner;
            label = label == null ? "" : label;
            pluginId = pluginId == null ? "" : pluginId;
            actionId = actionId == null ? "" : actionId;
            declaredStroke = declaredStroke == null ? "" : declaredStroke;
            nativeStroke = nativeStroke == null ? "" : nativeStroke;
            effectiveStroke = effectiveStroke == null ? "" : effectiveStroke;
            conflictWinner = conflictWinner == null ? "" : conflictWinner;
        }

        /**
         * Creates a row with an empty {@link #conflictWinner()} label.
         *
         * @param id stable row identity accepted by every mutating call
         * @param scope {@link Scope#NATIVE} or {@link Scope#PLUGIN}
         * @param owner display owner: the plugin display name for plugin rows, empty for native rows
         * @param label display label of the command or action
         * @param pluginId owning plugin id for plugin rows, empty otherwise
         * @param actionId action id for plugin rows, empty otherwise
         * @param declaredStroke the plugin-declared default shortcut for plugin rows, empty when none
         * @param nativeStroke the host keystroke a native row translates into, empty for plugin rows
         * @param effectiveStroke the keystroke currently triggering the row, empty when unbound
         * @param disabled whether the user explicitly disabled this row
         * @param conflict whether {@code effectiveStroke} is shadowed by another row's binding
         * @param removable whether {@link #removeRow(String)} accepts this row
         */
        public Row(
                final String id,
                final Scope scope,
                final String owner,
                final String label,
                final String pluginId,
                final String actionId,
                final String declaredStroke,
                final String nativeStroke,
                final String effectiveStroke,
                final boolean disabled,
                final boolean conflict,
                final boolean removable) {
            this(
                    id,
                    scope,
                    owner,
                    label,
                    pluginId,
                    actionId,
                    declaredStroke,
                    nativeStroke,
                    effectiveStroke,
                    disabled,
                    conflict,
                    removable,
                    "");
        }

        /**
         * Whether this row currently has a keystroke that fires it.
         *
         * @return {@code true} if the operation succeeded, otherwise {@code false}
         */
        public boolean bound() {
            return !effectiveStroke.isBlank();
        }
    }

    /**
     * Inert singleton for compositions without a keybinding authority: mutations are no-ops,
     * snapshots are empty, and suspending interception is a no-op registration.
     *
     * @return the unavailable
     */
    static KeybindingService unavailable() {
        return new KeybindingService() {
            @Override
            public List<Row> snapshot() {
                return List.of();
            }

            @Override
            public void bind(final String rowId, final String keystroke) {}

            @Override
            public void disable(final String rowId) {}

            @Override
            public void reset(final String rowId) {}

            @Override
            public void setNativeStroke(final String rowId, final String nativeStroke) {}

            @Override
            public String addNativeCommand(final String label, final String nativeStroke) {
                return "";
            }

            @Override
            public void removeRow(final String rowId) {}

            @Override
            public void resetAll() {}

            @Override
            public String exportProfileJson() {
                return "";
            }

            @Override
            public void importProfileJson(final String json) {}

            @Override
            public Registration suspendInterception() {
                return () -> {};
            }
        };
    }
}
