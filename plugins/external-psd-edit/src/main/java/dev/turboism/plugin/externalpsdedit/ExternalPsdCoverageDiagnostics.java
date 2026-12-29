package dev.turboism.plugin.externalpsdedit;

import dev.turboism.plugin.psd.PsdLayerRelationDiff;
import dev.turboism.plugin.psd.UvAlphaCoverageEvaluator;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.model.TextureRelationsSnapshot;
import dev.turboism.sdk.cubism.model.TextureSourcesSnapshot;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import dev.turboism.sdk.plugin.PluginContext;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Evaluates post-replace UV alpha coverage for ArtMeshes affected by an applied external PSD
 * reload.
 */
final class ExternalPsdCoverageDiagnostics {
    private static final int MAX_REPORTED_MESH_IDS = 5;

    @FunctionalInterface
    interface StatusNotifier {
        void notify(String key, String severity, String message);
    }

    @FunctionalInterface
    interface MessageFormatter {
        String format(String key, Object... args);
    }

    private ExternalPsdCoverageDiagnostics() {}

    record Alert(int uncoveredAlertCount, String formattedMeshIds) {}

    static void notifyAppliedAndReport(
            final ExternalPsdEditSessionManager manager,
            final ExternalPsdEditSessionManager.ResolvedTarget target,
            final Set<ModelImageId> sessionModelImageIds,
            final RawImageId requestedRaw,
            final PsdReplaceResult result) {
        notifyAppliedAndReport(
                manager.context,
                manager::notifyStatus,
                manager::format,
                target.model(),
                target.relations(),
                sessionModelImageIds,
                requestedRaw,
                target.rawImageId(),
                result);
    }

    static void notifyAppliedAndReport(
            final PluginContext context,
            final StatusNotifier notifier,
            final MessageFormatter formatter,
            final CubismModel model,
            final TextureSourcesSnapshot sources,
            final Set<ModelImageId> sessionModelImageIds,
            final RawImageId requestedRaw,
            final RawImageId afterRaw,
            final PsdReplaceResult result) {
        notifier.notify(
                "external-psd-edit.status.applied",
                "INFO",
                formatter.format("external-psd-edit.status.applied", afterRaw.value()));
        try {
            evaluate(model, sources, sessionModelImageIds, requestedRaw, afterRaw, result)
                    .ifPresent(alert -> notifier.notify(
                            "external-psd-edit.warn.mesh-coverage",
                            "WARNING",
                            formatter.format(
                                    "external-psd-edit.warn.mesh-coverage",
                                    afterRaw.value(),
                                    alert.uncoveredAlertCount(),
                                    alert.formattedMeshIds())));
        } catch (RuntimeException diagnosticFailure) {
            context.logger()
                    .warn("External PSD post-replace UV alpha coverage check failed for raw image "
                            + afterRaw.value()
                            + ": "
                            + diagnosticFailure.getMessage());
        }
    }

    static Optional<Alert> evaluate(
            final CubismModel model,
            final TextureSourcesSnapshot sources,
            final Set<ModelImageId> sessionModelImageIds,
            final RawImageId requestedRaw,
            final RawImageId afterRaw,
            final PsdReplaceResult result) {
        final List<ArtMeshId> affectedArtMeshes =
                collectAffectedArtMeshes(sources, sessionModelImageIds, requestedRaw, afterRaw, result);
        if (affectedArtMeshes.isEmpty()) {
            return Optional.empty();
        }
        final UvAlphaCoverageEvaluator.BatchReport coverage =
                UvAlphaCoverageEvaluator.analyzeBatch(model, affectedArtMeshes);
        if (coverage.uncoveredAlertCount() <= 0) {
            return Optional.empty();
        }
        final String meshIds = coverage.alertedArtMeshIds().stream()
                .limit(MAX_REPORTED_MESH_IDS)
                .map(ArtMeshId::value)
                .collect(Collectors.joining(", "));
        final String suffix = coverage.uncoveredAlertCount() > MAX_REPORTED_MESH_IDS ? ", ..." : "";
        return Optional.of(new Alert(coverage.uncoveredAlertCount(), meshIds + suffix));
    }

    private static List<ArtMeshId> collectAffectedArtMeshes(
            final TextureSourcesSnapshot sources,
            final Set<ModelImageId> sessionModelImageIds,
            final RawImageId requestedRaw,
            final RawImageId afterRaw,
            final PsdReplaceResult result) {
        final Optional<TextureRelationsSnapshot> relations =
                result.relations().filter(TextureRelationsSnapshot::isAvailable);
        if (relations.isPresent()) {
            final List<ArtMeshId> fromRelations = PsdLayerRelationDiff.diff(
                            Optional.empty(), relations, requestedRaw, afterRaw)
                    .affectedArtMeshIds();
            if (!fromRelations.isEmpty()) {
                return fromRelations;
            }
        }
        final Set<ArtMeshId> fallback = new LinkedHashSet<>();
        for (final ArtMeshTextureInputs meshInputs : sources.artMeshInputs()) {
            for (final TextureInputBinding input : meshInputs.inputs()) {
                if (input.kind() == TextureInputBinding.Kind.MODEL_IMAGE
                        && input.modelImageId()
                                .filter(sessionModelImageIds::contains)
                                .isPresent()) {
                    fallback.add(meshInputs.id());
                    break;
                }
            }
        }
        return List.copyOf(fallback);
    }
}
