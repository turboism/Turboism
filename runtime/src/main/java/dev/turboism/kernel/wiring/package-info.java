/**
 * Kernel composition, startup wiring, host admission, and plugin service factories.
 *
 * <p>This subpackage owns the acyclic wiring layer underneath {@code dev.turboism.kernel}:
 * assembling per-plugin service graphs and contexts, admitting Cubism host artifacts, wiring
 * optional host feature services (file-chooser history, export settings, protected export,
 * auto-mesh guard, keybindings, archive lifecycle, startup appearance), and publishing startup
 * diagnostics.</p>
 *
 * <p>Classes in this package may depend on {@code dev.turboism.kernel.logging},
 * {@code dev.turboism.kernel.context}, {@code dev.turboism.kernel.context.capability},
 * {@code dev.turboism.kernel.lifecycle}, and {@code dev.turboism.kernel.report}, and never
 * import from {@code dev.turboism.kernel} itself.</p>
 */
package dev.turboism.kernel.wiring;
