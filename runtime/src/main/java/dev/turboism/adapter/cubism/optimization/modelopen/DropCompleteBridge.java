package dev.turboism.adapter.cubism.optimization.modelopen;

import java.awt.dnd.DropTargetDropEvent;

/**
 * Releases native OS drag-and-drop sessions immediately after Cubism reads dropped payloads.
 *
 * <p>Cubism's drop helpers call {@code acceptDrop} and {@code getTransferData} without calling
 * {@code dropComplete(true)}. When the drop handler subsequently opens a large project inside a
 * modal progress dialog, Windows OLE {@code DoDragDrop} stays blocked until the handler returns,
 * freezing Explorer, the taskbar, and {@code Win+D}.</p>
 */
public final class DropCompleteBridge {

    private DropCompleteBridge() {}

    /**
     * Signals drop completion to the native drag source while tolerating already-completed events.
     *
     * @param event active drop event whose transfer data has been copied into Java memory
     */
    public static void completeDrop(final DropTargetDropEvent event) {
        if (event == null) {
            return;
        }
        try {
            event.dropComplete(true);
        } catch (RuntimeException ignored) {
            // Ignore InvalidDnDOperationException when the host already completed or rejected the drop.
        }
    }
}
