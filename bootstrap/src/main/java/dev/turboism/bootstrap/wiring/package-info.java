/**
 * Composition root wiring for declarative {@code :bootstrap} native-optimization hooks.
 *
 * <p>This package depends unidirectionally on {@code dev.turboism.bootstrap} (root SPI) and
 * {@code dev.turboism.bootstrap.installer} (concrete installers) and is discovered at startup
 * via {@link java.util.ServiceLoader} so the root package stays acyclic.</p>
 */
package dev.turboism.bootstrap.wiring;
