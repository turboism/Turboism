package dev.turboism.plugin.acp.support;

import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.service.read.CubismReadCapabilityService;
import dev.turboism.sdk.plugin.PluginContext;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Immutable snapshot of the active Cubism Editor selection surfaced as an ACP composer context chip.
 *
 * <p>Stores only string identifiers (never host objects or Swing components) and honors honest
 * empty-selection fallback when the host reports no selection or no active modeling document.</p>
 *
 * @param selectedObjectIds deduplicated selected object identifiers in host order
 * @param activeArtMeshId active ArtMesh identifier, if any
 * @param activeDeformerId active Deformer identifier, if any
 * @param activeParameterId active Parameter identifier, if any
 */
public record AcpSelectionContext(
        List<String> selectedObjectIds,
        Optional<String> activeArtMeshId,
        Optional<String> activeDeformerId,
        Optional<String> activeParameterId) {

    /** Canonical empty selection context representing no selection or no active model document. */
    public static final AcpSelectionContext EMPTY =
            new AcpSelectionContext(List.of(), Optional.empty(), Optional.empty(), Optional.empty());

    /**
     * Normalizes and defensively copies all selection identifiers.
     *
     * @param selectedObjectIds selected object identifiers
     * @param activeArtMeshId active ArtMesh identifier
     * @param activeDeformerId active Deformer identifier
     * @param activeParameterId active Parameter identifier
     */
    public AcpSelectionContext {
        selectedObjectIds = normalizeIds(selectedObjectIds);
        activeArtMeshId = normalizeOptional(activeArtMeshId);
        activeDeformerId = normalizeOptional(activeDeformerId);
        activeParameterId = normalizeOptional(activeParameterId);
    }

    /**
     * Reports whether any selected object or active ArtMesh/Deformer/Parameter is present.
     *
     * @return {@code true} when at least one selection identifier is present
     */
    public boolean hasSelection() {
        return !selectedObjectIds.isEmpty()
                || activeArtMeshId.isPresent()
                || activeDeformerId.isPresent()
                || activeParameterId.isPresent();
    }

    /**
     * Converts a {@link SelectionSnapshot} from {@link CubismReadCapabilityService#selection()}.
     *
     * @param snapshot selection snapshot, may be {@code null}
     * @return immutable selection context
     */
    public static AcpSelectionContext fromSelectionSnapshot(final SelectionSnapshot snapshot) {
        if (snapshot == null) {
            return EMPTY;
        }
        final AcpSelectionContext context = new AcpSelectionContext(
                snapshot.selectedObjectIds(),
                snapshot.activeArtMeshId(),
                snapshot.activeDeformerId(),
                snapshot.activeParameterId());
        return context.hasSelection() ? context : EMPTY;
    }

    /**
     * Converts a {@link SelectionSummary} from {@code SelectionChangedEvent}.
     *
     * @param summary selection summary, may be {@code null}
     * @return immutable selection context
     */
    public static AcpSelectionContext fromSelectionSummary(final SelectionSummary summary) {
        if (summary == null) {
            return EMPTY;
        }
        final Set<String> objects = new LinkedHashSet<>();
        for (final ModelObjectId id : summary.selectedModelObjectIds()) {
            if (id != null && !id.value().isBlank()) objects.add(id.value().strip());
        }
        for (final ArtMeshId id : summary.selectedArtMeshIds()) {
            if (id != null && !id.value().isBlank()) objects.add(id.value().strip());
        }
        for (final DeformerId id : summary.selectedDeformerIds()) {
            if (id != null && !id.value().isBlank()) objects.add(id.value().strip());
        }
        final Optional<String> activeArtMesh = summary.selectedArtMeshIds().stream()
                .filter(Objects::nonNull)
                .map(id -> id.value().strip())
                .filter(value -> !value.isEmpty())
                .findFirst();
        final Optional<String> activeDeformer = summary.selectedDeformerIds().stream()
                .filter(Objects::nonNull)
                .map(id -> id.value().strip())
                .filter(value -> !value.isEmpty())
                .findFirst();
        final Optional<String> activeParameter = summary.selectedParameterIds().stream()
                .filter(Objects::nonNull)
                .map(id -> id.value().strip())
                .filter(value -> !value.isEmpty())
                .findFirst();
        final AcpSelectionContext context =
                new AcpSelectionContext(List.copyOf(objects), activeArtMesh, activeDeformer, activeParameter);
        return context.hasSelection() ? context : EMPTY;
    }

    /**
     * Safely reads the current selection from {@link CubismReadCapabilityService#selection()},
     * failing closed to {@link #EMPTY} when no active modeling document exists or the service is
     * unavailable.
     *
     * @param context plugin context
     * @return immutable selection context, or {@link #EMPTY}
     */
    public static AcpSelectionContext readSafely(final PluginContext context) {
        if (context == null) {
            return EMPTY;
        }
        try {
            final var cubism = context.cubism();
            if (cubism != null && cubism.activeModelDocument().isEmpty()) {
                return EMPTY;
            }
        } catch (RuntimeException ignored) {
            // Continue to capability read if facade is unavailable in tests.
        }
        final CubismReadCapabilityService readService;
        try {
            readService = context.services()
                    .find(CubismReadCapabilityService.class)
                    .filter(CubismReadCapabilityService::isAvailable)
                    .orElse(null);
        } catch (RuntimeException ignored) {
            return EMPTY;
        }
        if (readService == null) {
            return EMPTY;
        }
        try {
            return fromSelectionSnapshot(readService.selection());
        } catch (RuntimeException ignored) {
            return EMPTY;
        }
    }

    private static List<String> normalizeIds(final List<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return List.of();
        }
        final Set<String> unique = new LinkedHashSet<>(raw.size());
        for (final String id : raw) {
            if (id != null && !id.isBlank()) {
                unique.add(id.strip());
            }
        }
        return List.copyOf(unique);
    }

    private static Optional<String> normalizeOptional(final Optional<String> raw) {
        if (raw == null || raw.isEmpty()) {
            return Optional.empty();
        }
        final String value = raw.get();
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value.strip());
    }
}
