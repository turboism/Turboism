package dev.turboism.adapter.cubism.editor.object;

/**
 * Lightweight native object identity and hierarchy reference shared across editor sub-packages.
 *
 * @param id the id
 * @param source the source
 * @param instance the instance
 * @param kind the kind
 * @param targetDeformerId the target deformer id
 * @param locked whether locked is enabled
 */
public record EditorNativeObjectSummary(
        String id, Object source, Object instance, String kind, String targetDeformerId, boolean locked) {}
