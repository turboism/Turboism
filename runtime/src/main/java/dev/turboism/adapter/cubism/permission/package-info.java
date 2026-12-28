/**
 * Permission-narrowing wrappers for Cubism model, animation, and core runtime handles.
 *
 * <p>Every wrapper enforces plugin scope and {@code turboism.cubism.*} / {@code turboism.file.*}
 * permissions before forwarding to an underlying host-backed delegate.
 */
package dev.turboism.adapter.cubism.permission;
