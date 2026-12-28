package dev.turboism.adapter.cubism.edit;

import java.util.Objects;

/**
 * Production {@link EditSessionUiLockFactory}: builds {@link EditSessionDialogLock} over the real
 * Swing dialog primitives.
 */
public final class SwingEditSessionUiLockFactory implements EditSessionUiLockFactory {

    private final EditSessionDialogPrimitives primitives;

    /** Creates a new {@code SwingEditSessionUiLockFactory} instance. */
    public SwingEditSessionUiLockFactory() {
        this(new SwingEditSessionDialogPrimitives());
    }

    /**
     * Creates a new {@code SwingEditSessionUiLockFactory} instance.
     *
     * @param primitives the primitives
     */
    public SwingEditSessionUiLockFactory(final EditSessionDialogPrimitives primitives) {
        this.primitives = Objects.requireNonNull(primitives, "primitives");
    }

    @Override
    public EditSessionUiLock create(final EditSessionUiLockContext context) {
        return new EditSessionDialogLock(primitives, context);
    }
}
