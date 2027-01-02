/**
 * Shared cryptographic verification primitives for detached Ed25519 signature envelopes
 * and X.509 SPKI Ed25519 public key decoding.
 *
 * <p>Trust stores and domain-specific authorization policies remain strictly isolated in
 * their respective callers (framework update vs. plugin directory).</p>
 */
package dev.turboism.delivery.crypto;
