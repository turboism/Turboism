package dev.turboism.adapter.cubism.mirror;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Loader-neutral system-property bridge connecting woven Cubism edit/update hooks to the
 * runtime real-time mirror synchronization engine.
 */
final class MirrorSyncBridge implements AutoCloseable {

    static final String AFTER_BEGIN_EDIT_PROPERTY = "turboism.mirror-relation.after-begin-edit";
    static final String BEFORE_UPDATE_PROPERTY = "turboism.mirror-relation.before-update";
    static final String BEFORE_END_EDIT_PROPERTY = "turboism.mirror-relation.before-end-edit";
    static final String AFTER_END_EDIT_PROPERTY = "turboism.mirror-relation.after-end-edit";
    static final String UNDO_REDO_SCOPE_PROPERTY = "turboism.mirror-relation.undo-redo-scope";

    private static final String[] PROPERTY_KEYS = {
        AFTER_BEGIN_EDIT_PROPERTY,
        BEFORE_UPDATE_PROPERTY,
        BEFORE_END_EDIT_PROPERTY,
        AFTER_END_EDIT_PROPERTY,
        UNDO_REDO_SCOPE_PROPERTY
    };

    private final NativeMirrorSyncEngine engine;
    private final AtomicBoolean active = new AtomicBoolean();
    private final BiConsumer<Object, Object> afterBeginEdit = this::handleAfterBeginEdit;
    private final Consumer<Object> beforeUpdate = this::handleBeforeUpdate;
    private final BiPredicate<Object, Boolean> beforeEndEdit = this::handleBeforeEndEdit;
    private final Consumer<Object> afterEndEdit = this::handleAfterEndEdit;
    private final BiConsumer<Object, Boolean> undoRedoScope = this::handleUndoRedoScope;
    private Properties installedProperties;

    MirrorSyncBridge(final NativeMirrorSyncEngine engine) {
        this.engine = Objects.requireNonNull(engine, "engine");
    }

    /** Publishes callback slots into {@link System#getProperties()}. */
    synchronized void install() {
        if (active.get()) {
            throw new IllegalStateException("Mirror sync bridge is already installed.");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (final String key : PROPERTY_KEYS) {
                if (properties.containsKey(key)) {
                    throw new IllegalStateException("Mirror sync bridge slot already occupied: " + key);
                }
            }
            try {
                HostSlotRegistry.put(properties, AFTER_BEGIN_EDIT_PROPERTY, afterBeginEdit);
                HostSlotRegistry.put(properties, BEFORE_UPDATE_PROPERTY, beforeUpdate);
                HostSlotRegistry.put(properties, BEFORE_END_EDIT_PROPERTY, beforeEndEdit);
                HostSlotRegistry.put(properties, AFTER_END_EDIT_PROPERTY, afterEndEdit);
                HostSlotRegistry.put(properties, UNDO_REDO_SCOPE_PROPERTY, undoRedoScope);
                installedProperties = properties;
                active.set(true);
            } catch (final RuntimeException | Error failure) {
                removeSlots(properties);
                throw failure;
            }
        }
    }

    private void handleAfterBeginEdit(final Object editMode, final Object groupUndo) {
        if (!active.get()) {
            return;
        }
        try {
            engine.onAfterBeginEdit(editMode, groupUndo);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void handleBeforeUpdate(final Object modelSource) {
        if (!active.get()) {
            return;
        }
        try {
            engine.onBeforeUpdate(modelSource);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private boolean handleBeforeEndEdit(final Object editMode, final Boolean cancel) {
        if (!active.get()) {
            return false;
        }
        try {
            return engine.onBeforeEndEdit(editMode, Boolean.TRUE.equals(cancel));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return false;
        }
    }

    private void handleAfterEndEdit(final Object editMode) {
        if (!active.get()) {
            return;
        }
        try {
            engine.onAfterEndEdit(editMode);
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void handleUndoRedoScope(final Object undoManager, final Boolean entering) {
        if (!active.get()) {
            return;
        }
        try {
            engine.onUndoRedoScope(undoManager, Boolean.TRUE.equals(entering));
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    @Override
    public synchronized void close() {
        active.set(false);
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null) {
            synchronized (properties) {
                removeSlots(properties);
            }
        }
    }

    private void removeSlots(final Properties properties) {
        HostSlotRegistry.remove(properties, AFTER_BEGIN_EDIT_PROPERTY, afterBeginEdit);
        HostSlotRegistry.remove(properties, BEFORE_UPDATE_PROPERTY, beforeUpdate);
        HostSlotRegistry.remove(properties, BEFORE_END_EDIT_PROPERTY, beforeEndEdit);
        HostSlotRegistry.remove(properties, AFTER_END_EDIT_PROPERTY, afterEndEdit);
        HostSlotRegistry.remove(properties, UNDO_REDO_SCOPE_PROPERTY, undoRedoScope);
    }
}
