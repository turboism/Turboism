package dev.turboism.adapter.cubism.edit;

import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.InvisibleModal;
import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.StatusDialog;
import dev.turboism.adapter.cubism.edit.EditSessionDialogPrimitives.TimerHandle;
import dev.turboism.core.runtime.Registrations;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The {@link EditSessionUiLock} that ports the official editing UI lock
 * (evidence: {@code host-evidence/edit-api-54alpha2/internal-implementation.md} §5,
 * {@code api-internal-routes.json} {@code EditBegin} ui-lock route — javap-verified against
 * {@code com.live2d.cubism.doc.webSocket.a.e$a} of the 5.4 alpha2 jar):
 *
 * <ul>
 *   <li>the main window is disabled for the session's duration
 *   ({@code a.d.a(CECompletePack,true)}),</li>
 *   <li><b>silent sessions only:</b> an invisible {@code APPLICATION_MODAL} dialog (the official
 *   {@code 300x200} "Invisible Modal Dialog", opacity 0) is shown immediately as a startup input
 *   pulse — a single {@link #SILENT_PULSE_TIMEOUT_MS} deadline callback hides and disposes the
 *   invisible modal once the timeout elapses while the session is still active, then reveals the
 *   visible status dialog; {@link #disengage} cancels the deadline immediately,</li>
 *   <li><b>non-silent sessions:</b> no invisible modal is created; the status dialog shows
 *   immediately ({@code e.a(V)}),</li>
 *   <li>the status dialog carries the log area, progress bar, and cancel control; the silent
 *   pulse timeout is the official {@code 10000ms} ({@code sipush 10000} at the call site).</li>
 * </ul>
 *
 * <p>All behavior runs through {@link EditSessionDialogPrimitives}, so tests exercise this
 * orchestration with fake primitives instead of real Swing dialogs. Deadline callbacks are guarded:
 * a late firing after {@link #disengage} must never resurrect a disposed dialog.</p>
 */
public final class EditSessionDialogLock implements EditSessionUiLock {

    /**
     * Official silent timeout passed to {@code a.e$a.a(Window,int)}: the invisible modal holds
     * the startup input block for at most 10000ms, then the status dialog is revealed.
     */
    public static final int SILENT_PULSE_TIMEOUT_MS = 10_000;

    private final EditSessionDialogPrimitives primitives;
    private final EditSessionUiLockContext context;

    private boolean engaged;
    private InvisibleModal modal;
    private StatusDialog status;
    private TimerHandle pulseDeadline;

    /**
     * Creates a new {@code EditSessionDialogLock} instance.
     *
     * @param primitives the primitives
     * @param context the context
     */
    public EditSessionDialogLock(final EditSessionDialogPrimitives primitives, final EditSessionUiLockContext context) {
        this.primitives = Objects.requireNonNull(primitives, "primitives");
        this.context = Objects.requireNonNull(context, "context");
    }

    @Override
    public synchronized void engage(final boolean silent) {
        if (engaged) {
            return;
        }
        engaged = true;
        context.mainWindow().ifPresent(window -> primitives.setWindowEnabled(window, false));
        status = primitives.createStatusDialog(context);
        if (!silent) {
            status.show();
            return;
        }
        // Silent session — official a.e$a.a(window, 10000): the invisible modal is shown at
        // once and holds the input block for up to the 10s pulse timeout; the status dialog
        // is only revealed when the single deadline fires while the session is still active.
        modal = primitives.createInvisibleModal(context);
        pulseDeadline = primitives.timer(SILENT_PULSE_TIMEOUT_MS, () -> {
            synchronized (this) {
                if (!engaged || modal == null) {
                    return;
                }
                endPulse();
            }
        });
        modal.show();
    }

    @Override
    public synchronized void log(final String message) {
        if (engaged && status != null) {
            status.log(message);
        }
    }

    @Override
    public synchronized void progress(final double value) {
        if (engaged && status != null) {
            status.progress(value);
        }
    }

    @Override
    public synchronized void disengage() {
        if (!engaged) {
            return;
        }
        engaged = false;
        final List<Registration> releases = new ArrayList<>();
        context.mainWindow().ifPresent(window -> releases.add(() -> primitives.setWindowEnabled(window, true)));
        if (modal != null) {
            releases.add(modal::dispose);
            modal = null;
        }
        if (status != null) {
            releases.add(status::dispose);
            status = null;
        }
        if (pulseDeadline != null) {
            releases.add(pulseDeadline::cancel);
            pulseDeadline = null;
        }
        final Throwable failure = Registrations.closeReverseMergingFatal(releases, null);
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    /**
     * Ends the silent input pulse once the 10s deadline fires: hides and disposes the invisible
     * modal, then reveals the status dialog while the session is active.
     */
    private void endPulse() {
        final InvisibleModal pulse = modal;
        modal = null;
        pulseDeadline = null;
        final Throwable failure =
                Registrations.closeReverseMergingFatal(List.of(this::revealStatus, pulse::dispose, pulse::hide), null);
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    private void revealStatus() {
        if (engaged && status != null) {
            status.show();
        }
    }
}
