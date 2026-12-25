package dev.turboism.sdk.event;

/**
 * Marker for a typed event that may be delivered through Turboism's plugin
 * event system.
 *
 * <p>Turboism stratifies concrete SDK event families into two explicit tiers:</p>
 * <ul>
 *   <li><b>Three-phase lifecycle / operation events</b>: state-mutating or
 *       lifecycle operations expose {@code Before}, {@code On}, and {@code After}
 *       phases. {@code Before} phases are dispatched synchronously before the
 *       target operation executes.</li>
 *   <li><b>Single-point fact / telemetry observation events</b>: pure telemetry,
 *       snapshots, and point-in-time notifications remain single-record contracts
 *       without artificial {@code Before}/{@code After} wrappers.</li>
 * </ul>
 */
public interface TurboismEvent extends EventBus.TurboismEvent {}
