package dev.turboism.sdk.cubism.export;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Alias;
import dev.turboism.sdk.cubism.model.ArtPath;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.CubismMocFormat;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Part;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Package-private collaborator that evaluates cross-version MOC3 target capabilities and collects
 * deterministic per-object fidelity losses for {@link RuntimeExportPreflightEngine}.
 */
final class RuntimeExportFidelityScanner {

    private static final float COLOR_EPSILON = 1.0e-4F;

    private RuntimeExportFidelityScanner() {}

    static RuntimeExportFidelityReport scanFidelity(
            final CubismModel model, final CubismMocFormat targetFormat, final BooleanSupplier cancelled) {
        Objects.requireNonNull(model, "model");
        Objects.requireNonNull(targetFormat, "targetFormat");
        final BooleanSupplier checkCancelled = cancelled == null ? () -> false : cancelled;
        throwIfCancelled(checkCancelled);
        try (CubismModel.ReadScope ignored = model.openReadScope()) {
            final List<Parameter> parameters = safeList(() -> model.parameters().all());
            throwIfCancelled(checkCancelled);
            final List<Part> parts = safeList(() -> model.parts().all());
            throwIfCancelled(checkCancelled);
            final List<Drawable> drawables = safeList(() -> model.drawables().all());
            throwIfCancelled(checkCancelled);
            final List<Deformer> deformers = safeList(() -> model.deformers().all());
            throwIfCancelled(checkCancelled);
            final FidelityCollector fidelityCollector = new FidelityCollector(Integer.MAX_VALUE);
            scanMoc3Capabilities(
                    model,
                    parts,
                    parameters,
                    drawables,
                    deformers,
                    targetFormat,
                    null,
                    fidelityCollector,
                    checkCancelled);
            return new RuntimeExportFidelityReport(
                    targetFormat, fidelityCollector.summary(), fidelityCollector.losses());
        }
    }

    static void scanMoc3Capabilities(
            final CubismModel model,
            final List<Part> parts,
            final List<Parameter> parameters,
            final List<Drawable> drawables,
            final List<Deformer> deformers,
            final CubismMocFormat targetFormat,
            final Consumer<RuntimeExportPreflightIssue> blockingIssueSink,
            final FidelityCollector fidelityCollector,
            final BooleanSupplier cancelled) {
        final MocTargetCapabilityMatrix matrix = MocTargetCapabilityMatrix.standard();

        // 1. Model Aliases (V5_03_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_MODEL_ALIAS)) {
            final MocTargetCapabilityMatrix.FeatureRule rule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_MODEL_ALIAS);
            final List<Alias> aliases = safeList(() -> model.aliases().all());
            for (final Alias alias : aliases) {
                throwIfCancelled(cancelled);
                final String aliasId = alias.id().value();
                final String aliasName = alias.name() == null || alias.name().isBlank() ? aliasId : alias.name();
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3, aliasId, "alias", aliasName, rule, targetFormat, rule.note());
                if (blockingIssueSink != null) {
                    blockingIssueSink.accept(new RuntimeExportPreflightIssue(
                            RuntimeExportPreflightStage.MOC3,
                            aliasId,
                            "alias",
                            alias.name(),
                            "MOC3_FEATURE_REQUIRES_V5_03_00",
                            RuntimeExportPreflightSeverity.ERROR,
                            "Model Alias '" + aliasId + "' requires target format V5_03_00, but target is "
                                    + targetFormat.name() + ".",
                            "Switch targetFormat to V5_03_00 or remove Model Aliases before exporting to "
                                    + targetFormat.name() + ".",
                            List.of(aliasId)));
                }
            }
        }

        // 2. Part Clipping Masks (V5_03_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_PART_CLIPPING_MASK)) {
            final MocTargetCapabilityMatrix.FeatureRule rule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_PART_CLIPPING_MASK);
            for (final Part part : parts) {
                throwIfCancelled(cancelled);
                final List<ArtMeshId> masks = safeList(part::maskIds);
                if (!masks.isEmpty()) {
                    final String partId = part.id().value();
                    final String partName = part.name() == null || part.name().isBlank() ? partId : part.name();
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            partId,
                            "part",
                            partName,
                            rule,
                            targetFormat,
                            rule.note());
                    if (blockingIssueSink != null) {
                        blockingIssueSink.accept(new RuntimeExportPreflightIssue(
                                RuntimeExportPreflightStage.MOC3,
                                partId,
                                "part",
                                part.name(),
                                "MOC3_FEATURE_REQUIRES_V5_03_00",
                                RuntimeExportPreflightSeverity.ERROR,
                                "Part '" + partId + "' uses Part Clipping Masks which require V5_03_00, but target is "
                                        + targetFormat.name() + ".",
                                "Switch targetFormat to V5_03_00 or move clipping masks to individual ArtMeshes.",
                                List.of(partId)));
                    }
                }
            }
        }

        // 3. Parameters: BlendShape (V5_00_00) and Repeat (V4_00_00)
        final boolean supportsBlendShape = matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_BLEND_SHAPE);
        final boolean supportsRepeat =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_PARAMETER_REPEAT);
        if (!supportsBlendShape || !supportsRepeat) {
            final MocTargetCapabilityMatrix.FeatureRule blendShapeRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_BLEND_SHAPE);
            final MocTargetCapabilityMatrix.FeatureRule repeatRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_PARAMETER_REPEAT);
            for (final Parameter param : parameters) {
                throwIfCancelled(cancelled);
                final String paramId = param.id().value();
                final String paramName = param.name().orElse(paramId);
                if (!supportsBlendShape) {
                    final ParameterType type = safeCall(param::type, ParameterType.UNKNOWN);
                    if (type == ParameterType.BLEND_SHAPE) {
                        fidelityCollector.add(
                                RuntimeExportPreflightStage.MOC3,
                                paramId,
                                "parameter",
                                paramName,
                                blendShapeRule,
                                targetFormat,
                                blendShapeRule.note());
                    }
                }
                if (!supportsRepeat) {
                    final Optional<Boolean> repeat = safeCall(param::repeat, Optional.empty());
                    if (repeat != null && repeat.orElse(false)) {
                        fidelityCollector.add(
                                RuntimeExportPreflightStage.MOC3,
                                paramId,
                                "parameter",
                                paramName,
                                repeatRule,
                                targetFormat,
                                repeatRule.note());
                    }
                }
            }
        }

        // 4. ArtPaths (V5_00_00)
        if (!matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_ART_PATH)) {
            final MocTargetCapabilityMatrix.FeatureRule artPathRule =
                    matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_ART_PATH);
            final List<ArtPath> artPaths = safeList(() -> model.artPaths().all());
            for (final ArtPath artPath : artPaths) {
                throwIfCancelled(cancelled);
                final String artPathId = artPath.id().value();
                final String artPathName = safeName(artPath);
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        artPathId,
                        "art_path",
                        artPathName,
                        artPathRule,
                        targetFormat,
                        artPathRule.note());
            }
        }

        // 5. Drawables: BlendMode.ADVANCED (V5_03_00), MultiplyColor/ScreenColor (V4_02_00),
        //    InvertedMask (V4_00_00), Excess parameter bindings (V3_03_00)
        final boolean supportsAdvancedBlend =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_ADVANCED_BLEND_MODE);
        final boolean supportsMultiplyColor =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR);
        final boolean supportsScreenColor =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR);
        final boolean supportsInvertedMask =
                matrix.supports(targetFormat, MocTargetCapabilityMatrix.FEATURE_INVERTED_MASK);
        final int maxBindings = matrix.maxParameterBindingsPerObject(targetFormat);
        final MocTargetCapabilityMatrix.FeatureRule advancedBlendRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_ADVANCED_BLEND_MODE);
        final MocTargetCapabilityMatrix.FeatureRule multiplyColorRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_MULTIPLY_COLOR);
        final MocTargetCapabilityMatrix.FeatureRule screenColorRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_SCREEN_COLOR);
        final MocTargetCapabilityMatrix.FeatureRule invertedMaskRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_INVERTED_MASK);
        final MocTargetCapabilityMatrix.FeatureRule excessBindingsRule =
                matrix.requireFeature(MocTargetCapabilityMatrix.FEATURE_EXCESS_PARAMETER_BINDINGS);

        for (final Drawable drawable : drawables) {
            throwIfCancelled(cancelled);
            final String id = drawable.id().value();
            final String name = safeName(drawable);
            if (!supportsAdvancedBlend) {
                final BlendMode mode = safeCall(drawable::blendMode, BlendMode.UNKNOWN);
                if (mode == BlendMode.ADVANCED) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            advancedBlendRule,
                            targetFormat,
                            advancedBlendRule.note());
                }
            }
            if (!supportsMultiplyColor) {
                final Color multiply = safeCall(drawable::multiplyColor, null);
                if (multiply != null && !isDefaultMultiplyColor(multiply)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            multiplyColorRule,
                            targetFormat,
                            multiplyColorRule.note());
                }
            }
            if (!supportsScreenColor) {
                final Color screen = safeCall(drawable::screenColor, null);
                if (screen != null && !isDefaultScreenColor(screen)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "art_mesh",
                            name,
                            screenColorRule,
                            targetFormat,
                            screenColorRule.note());
                }
            }
            if (!supportsInvertedMask && safeBoolean(drawable::invertedMask)) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "art_mesh",
                        name,
                        invertedMaskRule,
                        targetFormat,
                        invertedMaskRule.note());
            }
            final List<ParameterId> bound = safeList(drawable::parameterIds);
            if (bound.size() > maxBindings) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "art_mesh",
                        name,
                        excessBindingsRule,
                        targetFormat,
                        "ArtMesh '" + id + "' binds " + bound.size() + " parameters, exceeding " + targetFormat.name()
                                + " limit of " + maxBindings + ". " + excessBindingsRule.note());
            }
        }

        // 6. Deformers: MultiplyColor/ScreenColor (V4_02_00), Excess parameter bindings (V3_03_00)
        for (final Deformer deformer : deformers) {
            throwIfCancelled(cancelled);
            final String id = deformer.id().value();
            final String name = safeName(deformer);
            if (!supportsMultiplyColor) {
                final Color multiply = safeCall(deformer::multiplyColor, null);
                if (multiply != null && !isDefaultMultiplyColor(multiply)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "deformer",
                            name,
                            multiplyColorRule,
                            targetFormat,
                            multiplyColorRule.note());
                }
            }
            if (!supportsScreenColor) {
                final Color screen = safeCall(deformer::screenColor, null);
                if (screen != null && !isDefaultScreenColor(screen)) {
                    fidelityCollector.add(
                            RuntimeExportPreflightStage.MOC3,
                            id,
                            "deformer",
                            name,
                            screenColorRule,
                            targetFormat,
                            screenColorRule.note());
                }
            }
            final List<ParameterId> bound = safeList(deformer::parameterIds);
            if (bound.size() > maxBindings) {
                fidelityCollector.add(
                        RuntimeExportPreflightStage.MOC3,
                        id,
                        "deformer",
                        name,
                        excessBindingsRule,
                        targetFormat,
                        "Deformer '" + id + "' binds " + bound.size() + " parameters, exceeding " + targetFormat.name()
                                + " limit of " + maxBindings + ". " + excessBindingsRule.note());
            }
        }
    }

    private static void throwIfCancelled(final BooleanSupplier cancelled) {
        if (cancelled != null && cancelled.getAsBoolean()) {
            throw new CancellationException("Runtime export preflight cancelled.");
        }
    }

    private static boolean isDefaultMultiplyColor(final Color color) {
        return Math.abs(color.red() - 1.0F) <= COLOR_EPSILON
                && Math.abs(color.green() - 1.0F) <= COLOR_EPSILON
                && Math.abs(color.blue() - 1.0F) <= COLOR_EPSILON;
    }

    private static boolean isDefaultScreenColor(final Color color) {
        return Math.abs(color.red()) <= COLOR_EPSILON
                && Math.abs(color.green()) <= COLOR_EPSILON
                && Math.abs(color.blue()) <= COLOR_EPSILON;
    }

    private static <T> List<T> safeList(final Supplier<List<T>> supplier) {
        try {
            final List<T> list = supplier.get();
            return list == null ? List.of() : list;
        } catch (UnsupportedOperationException ignored) {
            return List.of();
        }
    }

    private static <T> T safeCall(final Supplier<T> supplier, final T fallback) {
        try {
            final T value = supplier.get();
            return value == null ? fallback : value;
        } catch (UnsupportedOperationException ignored) {
            return fallback;
        }
    }

    private static boolean safeBoolean(final BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (UnsupportedOperationException ignored) {
            return false;
        }
    }

    private static String safeName(final ArtPath artPath) {
        try {
            final String name = artPath.name();
            return name == null || name.isBlank() ? artPath.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return artPath.id().value();
        }
    }

    private static String safeName(final Drawable drawable) {
        try {
            final String name = drawable.name();
            return name == null || name.isBlank() ? drawable.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return drawable.id().value();
        }
    }

    private static String safeName(final Deformer deformer) {
        try {
            final String name = deformer.name();
            return name == null || name.isBlank() ? deformer.id().value() : name;
        } catch (UnsupportedOperationException ignored) {
            return deformer.id().value();
        }
    }

    static final class FidelityCollector {
        private final int maxFindings;
        private final List<RuntimeExportFidelityLoss> all = new ArrayList<>();
        private int bakedCount;
        private int approximatedCount;
        private int droppedCount;

        FidelityCollector(final int maxFindings) {
            this.maxFindings = maxFindings;
        }

        void add(
                final RuntimeExportPreflightStage stage,
                final String objectId,
                final String objectKind,
                final String objectName,
                final MocTargetCapabilityMatrix.FeatureRule rule,
                final CubismMocFormat targetFormat,
                final String note) {
            final RuntimeExportFidelityLoss loss = new RuntimeExportFidelityLoss(
                    stage,
                    objectId,
                    objectKind,
                    objectName,
                    rule.id(),
                    rule.requiredFormat(),
                    targetFormat,
                    rule.handling(),
                    note,
                    rule.suggestion());
            all.add(loss);
            switch (rule.handling()) {
                case BAKED -> bakedCount++;
                case APPROXIMATED -> approximatedCount++;
                case DROPPED -> droppedCount++;
            }
        }

        List<RuntimeExportFidelityLoss> losses() {
            if (all.isEmpty()) {
                return List.of();
            }
            final List<RuntimeExportFidelityLoss> sorted = new ArrayList<>(all);
            sorted.sort(RuntimeExportFidelityLoss.CANONICAL_ORDER);
            if (sorted.size() <= maxFindings) {
                return List.copyOf(sorted);
            }
            return List.copyOf(sorted.subList(0, maxFindings));
        }

        RuntimeExportFidelitySummary summary() {
            return RuntimeExportFidelitySummary.fromCounts(
                    bakedCount, approximatedCount, droppedCount, all.size() > maxFindings);
        }
    }
}
