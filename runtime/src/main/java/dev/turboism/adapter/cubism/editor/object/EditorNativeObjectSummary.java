package dev.turboism.adapter.cubism.editor.object;

/** Lightweight native object identity and hierarchy reference shared across editor sub-packages. */
public record EditorNativeObjectSummary(
        String id, Object source, Object instance, String kind, String targetDeformerId, boolean locked) {}
