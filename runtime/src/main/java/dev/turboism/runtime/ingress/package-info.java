/**
 * Composition-layer host-descriptor ingress owned by {@code :runtime}.
 *
 * <p>Provides {@link dev.turboism.runtime.ingress.HostRuntimeIngress} as the single runtime seam
 * that admits discovered host descriptors into {@link dev.turboism.adapter.host.HostSession}
 * without declaring a split {@code dev.turboism.bootstrap} package in {@code :runtime}.</p>
 */
package dev.turboism.runtime.ingress;
