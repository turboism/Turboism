package dev.turboism.plugin.modeltemplateworkbench.domain;

import dev.turboism.sdk.cubism.template.ModelTemplateService.ApplyRequest;
import dev.turboism.sdk.cubism.template.ModelTemplateService.ArtMeshMapping;
import dev.turboism.sdk.cubism.template.ModelTemplateService.IdMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.MergeOptions;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplatePreview;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Mutable domain state for inspecting, filtering, and editing dry-run ArtMesh mappings produced
 * by {@link TemplatePreview}.
 */
public final class ArtMeshMappingState {

    /** Row filter options for the ArtMesh mapping preview table. */
    public enum MappingFilter {
        /** Display all template ArtMesh rows. */
        ALL,
        /** Display only rows that currently have a target ArtMesh assigned. */
        MATCHED,
        /** Display only rows that currently have no target ArtMesh assigned. */
        UNMATCHED
    }

    /** Provenance of a mapping row's current target assignment. */
    public enum MatchOrigin {
        /** Target assignment matches the native auto-pairing from {@link TemplatePreview}. */
        AUTO,
        /** Target assignment was explicitly overridden by the user. */
        MANUAL,
        /** No target ArtMesh is currently assigned. */
        UNMATCHED
    }

    /**
     * One displayable row in the ArtMesh mapping table.
     *
     * @param templateArtMeshId template ArtMesh identifier
     * @param targetArtMeshId assigned target model ArtMesh identifier, or {@code null} when unmapped
     * @param origin provenance of the current assignment
     */
    public record MappingRow(String templateArtMeshId, String targetArtMeshId, MatchOrigin origin) {
        /**
         * Validates the mapping row fields.
         *
         * @param templateArtMeshId template ArtMesh identifier
         * @param targetArtMeshId assigned target model ArtMesh identifier, or {@code null}
         * @param origin provenance of the current assignment
         */
        public MappingRow {
            Objects.requireNonNull(templateArtMeshId, "templateArtMeshId");
            Objects.requireNonNull(origin, "origin");
            if (targetArtMeshId != null && targetArtMeshId.isBlank()) {
                targetArtMeshId = null;
            }
        }

        /**
         * Returns whether this row currently has a target ArtMesh assigned.
         *
         * @return {@code true} when mapped
         */
        public boolean isMatched() {
            return targetArtMeshId != null;
        }
    }

    private final TemplatePreview preview;
    private final Map<String, String> autoMappingByTemplateId = new LinkedHashMap<>();
    private final Map<String, String> currentMappingByTemplateId = new LinkedHashMap<>();
    private boolean unappliedManualEdits;

    /**
     * Creates a mapping state initialized from a native dry-run preview.
     *
     * @param preview native template preview snapshot
     */
    public ArtMeshMappingState(final TemplatePreview preview) {
        this.preview = Objects.requireNonNull(preview, "preview");
        for (final ArtMeshMapping mapping : preview.autoMappings()) {
            if (mapping != null) {
                autoMappingByTemplateId.put(mapping.templateArtMeshId(), mapping.targetArtMeshId());
            }
        }
        resetToAutoMappings();
    }

    /**
     * Returns the underlying native template preview.
     *
     * @return the template preview
     */
    public TemplatePreview preview() {
        return preview;
    }

    /**
     * Returns the ordered list of target model ArtMesh IDs available for mapping.
     *
     * @return immutable list of target ArtMesh IDs
     */
    public List<String> targetArtMeshIds() {
        return preview.targetArtMeshIds();
    }

    /**
     * Resets every row back to the native auto-pairings reported by {@link TemplatePreview}.
     */
    public void resetToAutoMappings() {
        currentMappingByTemplateId.clear();
        for (final String templateMeshId : preview.templateArtMeshIds()) {
            currentMappingByTemplateId.put(templateMeshId, autoMappingByTemplateId.get(templateMeshId));
        }
        for (final Map.Entry<String, String> entry : autoMappingByTemplateId.entrySet()) {
            currentMappingByTemplateId.putIfAbsent(entry.getKey(), entry.getValue());
        }
        unappliedManualEdits = false;
    }

    /**
     * Assigns or clears the target ArtMesh ID for a single template ArtMesh row.
     *
     * @param templateArtMeshId template ArtMesh identifier
     * @param targetArtMeshId target ArtMesh identifier, or {@code null}/blank to clear
     */
    public void setMapping(final String templateArtMeshId, final String targetArtMeshId) {
        Objects.requireNonNull(templateArtMeshId, "templateArtMeshId");
        if (!currentMappingByTemplateId.containsKey(templateArtMeshId)) {
            throw new IllegalArgumentException("Unknown template ArtMesh ID: " + templateArtMeshId);
        }
        final String normalized =
                (targetArtMeshId == null || targetArtMeshId.isBlank()) ? null : targetArtMeshId.trim();
        final String previous = currentMappingByTemplateId.put(templateArtMeshId, normalized);
        if (!Objects.equals(previous, normalized)) {
            unappliedManualEdits = hasManualEdits();
        }
    }

    /**
     * Clears any target ArtMesh mapping for the specified template ArtMesh ID.
     *
     * @param templateArtMeshId template ArtMesh identifier
     */
    public void clearMapping(final String templateArtMeshId) {
        setMapping(templateArtMeshId, null);
    }

    /**
     * Returns all rows matching the specified filter in deterministic order.
     *
     * @param filter filter mode; {@code null} defaults to {@link MappingFilter#ALL}
     * @return immutable list of filtered mapping rows
     */
    public List<MappingRow> filteredRows(final MappingFilter filter) {
        final MappingFilter effective = filter == null ? MappingFilter.ALL : filter;
        final List<MappingRow> rows = new ArrayList<>(currentMappingByTemplateId.size());
        for (final Map.Entry<String, String> entry : currentMappingByTemplateId.entrySet()) {
            final String templateId = entry.getKey();
            final String targetId = entry.getValue();
            final MatchOrigin origin = resolveOrigin(templateId, targetId);
            final MappingRow row = new MappingRow(templateId, targetId, origin);
            final boolean include =
                    switch (effective) {
                        case ALL -> true;
                        case MATCHED -> row.isMatched();
                        case UNMATCHED -> !row.isMatched();
                    };
            if (include) {
                rows.add(row);
            }
        }
        return List.copyOf(rows);
    }

    /**
     * Returns the total number of template ArtMesh rows.
     *
     * @return total row count
     */
    public int totalCount() {
        return currentMappingByTemplateId.size();
    }

    /**
     * Returns the number of currently matched rows.
     *
     * @return matched row count
     */
    public int matchedCount() {
        int count = 0;
        for (final String targetId : currentMappingByTemplateId.values()) {
            if (targetId != null) {
                count++;
            }
        }
        return count;
    }

    /**
     * Returns the number of currently unmatched rows.
     *
     * @return unmatched row count
     */
    public int unmatchedCount() {
        return totalCount() - matchedCount();
    }

    /**
     * Returns whether the current mapping table diverges from the initial native auto-pairings
     * (any row added, cleared, or rebound).
     *
     * @return {@code true} if the current state differs from native auto-pairings
     */
    public boolean hasManualEdits() {
        for (final Map.Entry<String, String> entry : currentMappingByTemplateId.entrySet()) {
            final String autoTargetId = autoMappingByTemplateId.get(entry.getKey());
            if (!Objects.equals(autoTargetId, entry.getValue())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether any native auto-pairing reported by {@link TemplatePreview} has been cleared
     * or rebound to a different target ArtMesh.
     *
     * @return {@code true} if at least one native auto-mapping was cleared or rebound
     */
    public boolean hasClearedOrReboundAutoMappings() {
        for (final Map.Entry<String, String> entry : autoMappingByTemplateId.entrySet()) {
            final String autoTargetId = entry.getValue();
            if (autoTargetId != null && !Objects.equals(autoTargetId, currentMappingByTemplateId.get(entry.getKey()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns whether there are manual mapping edits that have not yet been applied.
     *
     * @return {@code true} when manual edits exist and have not been marked applied
     */
    public boolean hasUnappliedManualEdits() {
        return unappliedManualEdits && hasManualEdits();
    }

    /**
     * Marks the current manual mapping edits as applied.
     */
    public void markApplied() {
        unappliedManualEdits = false;
    }

    /**
     * Builds the list of explicit ArtMesh mappings from the current edited state.
     *
     * @return immutable list of non-empty template-to-target ArtMesh mappings
     */
    public List<ArtMeshMapping> buildExplicitMappings() {
        final List<ArtMeshMapping> mappings = new ArrayList<>();
        for (final Map.Entry<String, String> entry : currentMappingByTemplateId.entrySet()) {
            if (entry.getValue() != null) {
                mappings.add(new ArtMeshMapping(entry.getKey(), entry.getValue()));
            }
        }
        return List.copyOf(mappings);
    }

    /**
     * Builds a validated {@link ApplyRequest} using table-as-source-of-truth semantics
     * ({@code replaceAutoMappings = true}) and the selected merge configuration.
     *
     * @param idMergeMode duplicate ID resolution mode
     * @param mergeOptions optional fine-grained native merge controls
     * @return constructed apply request
     */
    public ApplyRequest buildApplyRequest(final IdMergeMode idMergeMode, final MergeOptions mergeOptions) {
        return buildApplyRequest(true, idMergeMode, mergeOptions);
    }

    /**
     * Builds a validated {@link ApplyRequest} from this mapping state and the selected merge
     * configuration.
     *
     * <p>When any native auto-pairing has been cleared or rebound, {@code replaceAutoMappings} is
     * forced to {@code true} so removed or rebound entries are never silently restored by native
     * auto-pairing.
     *
     * @param replaceAutoMappings whether to clear native auto-pairings before applying explicit pairings
     * @param idMergeMode duplicate ID resolution mode
     * @param mergeOptions optional fine-grained native merge controls
     * @return constructed apply request
     */
    public ApplyRequest buildApplyRequest(
            final boolean replaceAutoMappings, final IdMergeMode idMergeMode, final MergeOptions mergeOptions) {
        final boolean effectiveReplaceAuto = replaceAutoMappings || hasClearedOrReboundAutoMappings();
        return new ApplyRequest(
                preview.templateId(),
                preview.targetArtMeshIds(),
                buildExplicitMappings(),
                effectiveReplaceAuto,
                idMergeMode == null ? IdMergeMode.OVERWRITE : idMergeMode,
                mergeOptions == null ? MergeOptions.defaults() : mergeOptions);
    }

    private MatchOrigin resolveOrigin(final String templateId, final String currentTargetId) {
        if (currentTargetId == null) {
            return MatchOrigin.UNMATCHED;
        }
        final String autoTargetId = autoMappingByTemplateId.get(templateId);
        return Objects.equals(autoTargetId, currentTargetId) ? MatchOrigin.AUTO : MatchOrigin.MANUAL;
    }
}
