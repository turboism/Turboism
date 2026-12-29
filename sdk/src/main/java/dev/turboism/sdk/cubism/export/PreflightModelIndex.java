package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.Part;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Snapshot index of model entities and runtime IDs captured once per preflight evaluation.
 */
final class PreflightModelIndex {

    record IdName(String id, String name) {}

    final List<Parameter> parameters;
    final List<Part> parts;
    final List<Drawable> drawables;
    final List<Deformer> deformers;
    final List<Glue> glues;
    final Set<String> parameterIds;
    final Set<String> partIds;
    final Set<String> drawableIds;
    final List<IdName> parameterEntries;
    final List<IdName> partEntries;
    final List<IdName> drawableEntries;
    final List<IdName> deformerEntries;
    final List<IdName> glueEntries;

    private PreflightModelIndex(
            final List<Parameter> parameters,
            final List<Part> parts,
            final List<Drawable> drawables,
            final List<Deformer> deformers,
            final List<Glue> glues) {
        this.parameters = parameters;
        this.parts = parts;
        this.drawables = drawables;
        this.deformers = deformers;
        this.glues = glues;
        this.parameterIds = new LinkedHashSet<>();
        this.partIds = new LinkedHashSet<>();
        this.drawableIds = new LinkedHashSet<>();
        this.parameterEntries = new ArrayList<>(parameters.size());
        this.partEntries = new ArrayList<>(parts.size());
        this.drawableEntries = new ArrayList<>(drawables.size());
        this.deformerEntries = new ArrayList<>(deformers.size());
        this.glueEntries = new ArrayList<>(glues.size());

        for (final Parameter p : parameters) {
            final String id = p.id().value();
            parameterIds.add(id);
            parameterEntries.add(new IdName(id, p.name().orElse(id)));
        }
        for (final Part p : parts) {
            final String id = p.id().value();
            partIds.add(id);
            partEntries.add(new IdName(id, p.name()));
        }
        for (final Drawable d : drawables) {
            final String id = d.id().value();
            drawableIds.add(id);
            drawableEntries.add(new IdName(id, RuntimeExportPreflightEngine.safeName(d)));
        }
        for (final Deformer d : deformers) {
            final String id = d.id().value();
            deformerEntries.add(new IdName(id, RuntimeExportPreflightEngine.safeName(d)));
        }
        for (final Glue g : glues) {
            final String id = g.id().value();
            String gName = id;
            try {
                if (g.name() != null && !g.name().isBlank()) {
                    gName = g.name();
                }
            } catch (UnsupportedOperationException ignored) {
                // Use ID fallback.
            }
            glueEntries.add(new IdName(id, gName));
        }
    }

    static PreflightModelIndex capture(final CubismModel model, final BooleanSupplier cancelled) {
        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
        final List<Parameter> params =
                RuntimeExportPreflightEngine.safeList(() -> model.parameters().all());
        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
        final List<Part> parts =
                RuntimeExportPreflightEngine.safeList(() -> model.parts().all());
        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
        final List<Drawable> drawables =
                RuntimeExportPreflightEngine.safeList(() -> model.drawables().all());
        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
        final List<Deformer> deformers =
                RuntimeExportPreflightEngine.safeList(() -> model.deformers().all());
        RuntimeExportPreflightEngine.throwIfCancelled(cancelled);
        final List<Glue> glues =
                RuntimeExportPreflightEngine.safeList(() -> model.glues().all());
        return new PreflightModelIndex(params, parts, drawables, deformers, glues);
    }
}
