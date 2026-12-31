package dev.turboism.sdk.cubism.preview;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletionStage;
import java.util.function.BiConsumer;

/**
 * One live preview surface a plugin may read frames from and place a control strip on.
 *
 * <p>A source is bound to exactly one host preview and to the plugin generation that resolved it.
 * Every member fails closed once the source, the preview or that generation is gone, so a plugin
 * never has to track the host's window lifecycle.</p>
 *
 * <p>All members are thread-safe. {@link #capture()} never renders or reads back on the
 * calling thread; implementations read the framebuffer on their own thread and complete
 * the returned stage there.</p>
 */
@CubismEditor
public interface PreviewFrameSource extends AutoCloseable {

    /**
     * Returns the stable identity of the host preview this source reads.
     *
     * @return the surface id, never blank
     */
    String surfaceId();

    /**
     * Returns the width the preview currently renders at.
     *
     * @return the width in pixels, at least 1
     */
    int width();

    /**
     * Returns the height the preview currently renders at.
     *
     * @return the height in pixels, at least 1
     */
    int height();

    /**
     * Reads one frame of the preview.
     *
     * <p>Calls on one source run in order so each stage completes after the earlier call
     * settles. A call after {@link #close()} or after the host preview closes fails the
     * stage with {@link PreviewFrameSourceClosedException} instead of throwing into the host.</p>
     *
     * @return a stage completing with the frame, or failing with
     *     {@link PreviewFrameSourceClosedException} or an implementation-defined capture failure
     */
    CompletionStage<PreviewFrame> capture();

    /**
     * Reads one frame of the preview using the supplied {@code options}.
     *
     * <p>The default implementation validates {@code options} and delegates to {@link #capture()} so
     * existing implementations remain source- and binary-compatible.</p>
     *
     * @param options capture options controlling framebuffer readback, never {@code null}
     * @return a stage completing with the frame, or failing with
     *     {@link PreviewFrameSourceClosedException} or an implementation-defined capture failure
     */
    default CompletionStage<PreviewFrame> capture(final PreviewCaptureOptions options) {
        Objects.requireNonNull(options, "options");
        return capture();
    }

    /**
     * Reads one raw uncompressed frame of the preview without PNG encoding overhead.
     *
     * <p>High-frequency consumers such as video or GIF recorders should prefer this method over
     * {@link #capture()} to avoid per-frame PNG encode/decode round-trips. Implementations that do
     * not override this method fall back to decoding {@link #capture()}.</p>
     *
     * @return a stage completing with the raw pixel frame, or failing with
     *     {@link PreviewFrameSourceClosedException} or an implementation-defined capture failure
     */
    default CompletionStage<PreviewRawFrame> captureRaw() {
        return capture().thenApply(PreviewRawFrame::fromPng);
    }

    /**
     * Places a plugin-owned control strip on this preview, replacing whatever strip is there.
     *
     * <p>The runtime renders {@code content} and reports the action id of a pressed or edited
     * control, along with any emitted value, to {@code actionIds} on the host UI thread.
     * Closing the returned {@link Registration} removes the strip and restores the host preview
     * chrome. Attaching a strip after the source closes throws
     * {@link PreviewFrameSourceClosedException}.</p>
     *
     * @param content the toolkit-neutral strip the runtime renders, never {@code null}
     * @param actionIds sink receiving the action id of a control the plugin attached and, for a
     *     value-carrying control, the value it emitted
     * @return the registration that removes the strip
     */
    Registration attachControls(PanelView content, BiConsumer<String, Optional<UiActionEvent>> actionIds);

    /**
     * Replaces the content of the strip this source is currently showing.
     *
     * <p>Use this method to update labels, progress text, or active controls without
     * rebuilding the strip on every tick. Calls with no attached strip do nothing; calls
     * after the source closes are dropped silently.</p>
     *
     * @param content the new strip content, never {@code null}
     */
    void updateControls(PanelView content);

    /**
     * Releases this source. Idempotent, and terminal: capture and attachment stay refused
     * afterwards, and the runtime keeps the plugin's generation fence authoritative.
     */
    @Override
    void close();
}
