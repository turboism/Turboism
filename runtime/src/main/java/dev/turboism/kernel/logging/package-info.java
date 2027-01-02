/**
 * Leaf logging, formatting, native log bridging, and crash-fault registry primitives for the
 * runtime kernel.
 *
 * <p>Classes in this package form an acyclic leaf layer below {@code dev.turboism.kernel} and
 * {@code dev.turboism.kernel.wiring}; they must never import the kernel composition root or
 * other kernel sub-packages.
 */
package dev.turboism.kernel.logging;
