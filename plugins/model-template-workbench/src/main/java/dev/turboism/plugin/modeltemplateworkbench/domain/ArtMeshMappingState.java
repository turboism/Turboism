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
        currentMappingByTemplateId.put(templateArtMeshId, normalized);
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
     * Builds a validated {@link ApplyRequest} from this mapping state and the selected merge
     * configuration.
     *
     * @param replaceAutoMappings whether to clear native auto-pairings before applying explicit pairings
     * @param idMergeMode duplicate ID resolution mode
     * @param mergeOptions optional fine-grained native merge controls
     * @return constructed apply request
     */
    public ApplyRequest buildApplyRequest(
            final boolean replaceAutoMappings, final IdMergeMode idMergeMode, final MergeOptions mergeOptions) {
        return new ApplyRequest(
                preview.templateId(),
                preview.targetArtMeshIds(),
                buildExplicitMappings(),
                replaceAutoMappings,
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
