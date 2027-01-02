/**
 * Shared event-driven periodic update scheduling (15s startup delay / 24h recurring interval)
 * and {@link dev.turboism.core.event.RuntimeEventBroker} snapshot fan-out primitives.
 *
 * <p>All scheduling is strictly single-shot and event-driven via
 * {@link dev.turboism.core.runtime.RuntimeScheduler}; polling loops and legacy timer threads
 * are prohibited.</p>
 */
package dev.turboism.delivery.schedule;
