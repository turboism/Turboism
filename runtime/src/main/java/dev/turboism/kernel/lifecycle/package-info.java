/**
 * Plugin generation admission, bounded lifecycle lane execution, fencing, lease tracking, and
 * retention primitives for the runtime kernel.
 *
 * <p>Classes in this package depend only on {@code dev.turboism.kernel.logging} and
 * {@code dev.turboism.kernel.context} within {@code dev.turboism.kernel.*}; they must never
 * import the kernel composition root or {@code dev.turboism.kernel.wiring}.
 */
package dev.turboism.kernel.lifecycle;
