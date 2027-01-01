package dev.turboism.plugin.modeltemplateworkbench.domain;

import dev.turboism.sdk.cubism.template.ModelTemplateService.IdMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.LabelColorMergeSetting;
import dev.turboism.sdk.cubism.template.ModelTemplateService.MergeOptions;
import dev.turboism.sdk.cubism.template.ModelTemplateService.NameMergeMode;
import java.util.Objects;

/**
 * Immutable configuration snapshot pairing {@link IdMergeMode} with Cubism's six fine-grained
 * {@link MergeOptions} controls.
 *
 * @param idMergeMode duplicate parameter/part/deformer ID resolution mode
 * @param physicsNameMergeMode physics setting name merge mode, or {@code null} for host default
 * @param motionSyncNameMergeMode motion-sync setting name merge mode, or {@code null} for host default
 * @param parameterGroupLabelColor parameter-group label-color rule, or {@code null} for host default
 * @param partLabelColor part label-color rule, or {@code null} for host default
 * @param deformerLabelColor deformer label-color rule, or {@code null} for host default
 * @param artMeshLabelColor ArtMesh label-color rule, or {@code null} for host default
 */
public record MergeOptionsConfig(
        IdMergeMode idMergeMode,
        NameMergeMode physicsNameMergeMode,
        NameMergeMode motionSyncNameMergeMode,
        LabelColorMergeSetting parameterGroupLabelColor,
        LabelColorMergeSetting partLabelColor,
        LabelColorMergeSetting deformerLabelColor,
        LabelColorMergeSetting artMeshLabelColor) {

    /**
     * Normalizes a {@code null} {@link IdMergeMode} to {@link IdMergeMode#OVERWRITE}.
     *
     * @param idMergeMode duplicate parameter/part/deformer ID resolution mode
     * @param physicsNameMergeMode physics setting name merge mode, or {@code null} for host default
     * @param motionSyncNameMergeMode motion-sync setting name merge mode, or {@code null} for host default
     * @param parameterGroupLabelColor parameter-group label-color rule, or {@code null} for host default
     * @param partLabelColor part label-color rule, or {@code null} for host default
     * @param deformerLabelColor deformer label-color rule, or {@code null} for host default
     * @param artMeshLabelColor ArtMesh label-color rule, or {@code null} for host default
     */
    public MergeOptionsConfig {
        idMergeMode = idMergeMode == null ? IdMergeMode.OVERWRITE : idMergeMode;
    }

    /**
     * Returns the default configuration matching {@link IdMergeMode#OVERWRITE} and
     * {@link MergeOptions#defaults()}.
     *
     * @return default merge options configuration
     */
    public static MergeOptionsConfig defaults() {
        return new MergeOptionsConfig(IdMergeMode.OVERWRITE, null, null, null, null, null, null);
    }

    /**
     * Converts the six fine-grained rules into an SDK {@link MergeOptions} record.
     *
     * @return corresponding {@link MergeOptions}
     */
    public MergeOptions toMergeOptions() {
        return new MergeOptions(
                physicsNameMergeMode,
                motionSyncNameMergeMode,
                parameterGroupLabelColor,
                partLabelColor,
                deformerLabelColor,
                artMeshLabelColor);
    }

    /**
     * Returns whether all six fine-grained merge options match {@link MergeOptions#defaults()}.
     *
     * @return {@code true} when all six fine-grained rules are host defaults
     */
    public boolean isHostDefaultMergeOptions() {
        return Objects.equals(toMergeOptions(), MergeOptions.defaults());
    }
}
