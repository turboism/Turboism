/**
 * Leaf ASM bytecode factory primitives for {@code :runtime} adapters.
 *
 * <p>Centralizes {@code ClassReader} and {@code ClassWriter} construction, Java 25 classfile
 * header normalization and version preservation, and loader-aware frame computation without
 * depending on {@code adapter.cubism} or {@code adapter.jdk}.</p>
 */
package dev.turboism.adapter.bytecode;
