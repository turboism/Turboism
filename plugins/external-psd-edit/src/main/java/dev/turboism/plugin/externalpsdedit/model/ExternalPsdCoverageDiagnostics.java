package dev.turboism.plugin.externalpsdedit.model;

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
public final class ExternalPsdCoverageDiagnostics {
    private static final int MAX_REPORTED_MESH_IDS = 5;

    /** Callback sink for emitting localized status notifications. */
    @FunctionalInterface
    public interface StatusNotifier {
        /**
         * Emits a status notification.
         *
         * @param key notification identifier
         * @param severity severity level (e.g. {@code INFO}, {@code WARNING})
         * @param message localized message text
         */
        void notify(String key, String severity, String message);
    }

    /** Callback for formatting localized message templates. */
    @FunctionalInterface
    public interface MessageFormatter {
        /**
         * Formats a localized message key with positional arguments.
         *
         * @param key localization key
         * @param args format arguments
         * @return formatted localized string
         */
        String format(String key, Object... args);
    }

    private ExternalPsdCoverageDiagnostics() {}

    /**
     * Summary of ArtMeshes whose UV coverage dropped below threshold after a PSD replace.
     *
     * @param uncoveredAlertCount total number of alerted ArtMeshes
     * @param formattedMeshIds comma-separated preview of alerted ArtMesh identifiers
     */
    public record Alert(int uncoveredAlertCount, String formattedMeshIds) {}

    /**
     * Emits the applied-reload notification and runs post-replace UV alpha coverage diagnostics.
     *
     * @param context plugin context for logging diagnostic failures
     * @param notifier status notification sink
     * @param formatter localization formatter
     * @param model active Cubism model
     * @param sources current texture source relations
     * @param sessionModelImageIds model image identifiers bound to the edit session
     * @param requestedRaw raw image identifier prior to replacement
     * @param afterRaw raw image identifier after replacement
     * @param result PSD replace result metadata
     */
    public static void notifyAppliedAndReport(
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

    /**
     * Evaluates UV alpha coverage for all ArtMeshes affected by the PSD replacement.
     *
     * @param model active Cubism model
     * @param sources current texture source relations
     * @param sessionModelImageIds model image identifiers bound to the edit session
     * @param requestedRaw raw image identifier prior to replacement
     * @param afterRaw raw image identifier after replacement
     * @param result PSD replace result metadata
     * @return coverage alert when uncovered ArtMeshes are detected, otherwise empty
     */
    public static Optional<Alert> evaluate(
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
