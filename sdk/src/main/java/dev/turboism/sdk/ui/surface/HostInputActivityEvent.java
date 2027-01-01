package dev.turboism.sdk.ui.surface;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.event.TurboismEvent;

/**
 * Runtime-owned transition of the host Editor's interactive input state.
 *
 * <p>Published asynchronously when the user starts or finishes an interactive mouse or keyboard
 * gesture in the host Editor (including focus loss clearing held inputs). Plugins can subscribe to
 * defer background work such as preview capture while {@link #active()} is {@code true} and resume
 * once {@link #active()} transitions to {@code false}, without registering raw global AWT
 * listeners.</p>
 *
 * @param active {@code true} while any mouse button or key is actively held in the host Editor,
 *     {@code false} once all held inputs are released or window focus is lost
 */
@CubismEditor
@TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
public record HostInputActivityEvent(boolean active) implements TurboismEvent {}
