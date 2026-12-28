package dev.turboism.pluginmanagement.install;

import dev.turboism.internal.core.CorePluginManagement.OperationResult;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** Single-settlement handle tracking an in-flight interactive or batch plugin installation request. */
public final class InstallRequest {
    private final Consumer<OperationResult> completion;
    private final AtomicReference<InstallRequest> activeSlot;
    private final AtomicBoolean settled = new AtomicBoolean();

    /**
     * Creates a new install request bound to an active-slot reference.
     *
     * @param completion terminal callback invoked once when the request settles
     * @param activeSlot reference holding the currently active request
     */
    public InstallRequest(
            final Consumer<OperationResult> completion, final AtomicReference<InstallRequest> activeSlot) {
        this.completion = Objects.requireNonNull(completion, "completion");
        this.activeSlot = Objects.requireNonNull(activeSlot, "activeSlot");
    }

    /**
     * Settles this request with {@code result} if not already settled, releasing the active slot.
     *
     * @param result terminal operation result
     */
    public void settle(final OperationResult result) {
        if (!settled.compareAndSet(false, true)) {
            return;
        }
        activeSlot.compareAndSet(this, null);
        completion.accept(result);
    }
}
