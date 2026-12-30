package dev.turboism.adapter.cubism.core;

import dev.turboism.adapter.cubism.core.composition.CoreOffscreenRenderingDefinition;
import dev.turboism.internal.Requirements;
import java.util.List;
import java.util.Objects;

/** Immutable, adapter-owned structural snapshot of one leased Cubism Core model generation. */
record CoreStructuralSnapshot(
        long generation,
        String modelIdentity,
        String providerId,
        String artifactProfile,
        CoreCanvasSnapshot canvas,
        List<CoreParameterDefinition> parameters,
        List<CorePartDefinition> parts,
        List<CoreDrawableDefinition> drawables,
        List<CoreDeformerDefinition> deformers,
        List<CoreGlueDefinition> glues,
        List<CoreOffscreenRenderingDefinition> offscreenRenderings) {

    CoreStructuralSnapshot(
            final long generation,
            final String modelIdentity,
            final String providerId,
            final String artifactProfile,
            final CoreCanvasSnapshot canvas,
            final List<CoreParameterDefinition> parameters,
            final List<CorePartDefinition> parts,
            final List<CoreDrawableDefinition> drawables,
            final List<CoreDeformerDefinition> deformers,
            final List<CoreGlueDefinition> glues) {
        this(
                generation,
                modelIdentity,
                providerId,
                artifactProfile,
                canvas,
                parameters,
                parts,
                drawables,
                deformers,
                glues,
                List.of());
    }

    CoreStructuralSnapshot {
        if (generation < 0) {
            throw new IllegalArgumentException("generation must not be negative");
        }
        modelIdentity = Requirements.text(modelIdentity, "modelIdentity");
        providerId = Requirements.text(providerId, "providerId");
        artifactProfile = Requirements.text(artifactProfile, "artifactProfile");
        canvas = Objects.requireNonNull(canvas, "canvas");
        parameters = List.copyOf(Objects.requireNonNull(parameters, "parameters"));
        parts = List.copyOf(Objects.requireNonNull(parts, "parts"));
        drawables = List.copyOf(Objects.requireNonNull(drawables, "drawables"));
        deformers = List.copyOf(Objects.requireNonNull(deformers, "deformers"));
        glues = List.copyOf(Objects.requireNonNull(glues, "glues"));
        offscreenRenderings = List.copyOf(Objects.requireNonNull(offscreenRenderings, "offscreenRenderings"));
    }
}
