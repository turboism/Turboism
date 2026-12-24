package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Complete definition of one bidirectional Mirror Relation linking two native Cubism objects.
 *
 * @param relationId stable unique relation identifier
 * @param modelGuid owning Cubism model GUID string
 * @param displayName human-readable label displayed in the Parts tree
 * @param kind kind shared by both linked objects
 * @param leftGuid native GUID of object A
 * @param rightGuid native GUID of object B
 * @param leftId object ID of object A
 * @param rightId object ID of object B
 * @param parentPartId optional Part under which the relation appears in the Parts tree
 * @param axis reflection axis specification
 * @param vertexMapAtoB bijective index map from A's vertices/grid points to B's (empty for RotationDeformer)
 * @param parameterRules explicit parameter mapping rules between A and B
 * @param defaultParamPolicy policy applied when a newly bound parameter has no explicit rule
 * @param defaultInvertNewParams whether future newly bound parameters invert values by default
 * @param channels synchronized property channels
 * @param enabled whether live real-time synchronization is currently active
 */
@CubismEditor
public record MirrorRelationDefinition(
        String relationId,
        String modelGuid,
        String displayName,
        MirrorObjectKind kind,
        String leftGuid,
        String rightGuid,
        String leftId,
        String rightId,
        Optional<PartId> parentPartId,
        MirrorAxisSpec axis,
        List<Integer> vertexMapAtoB,
        List<MirrorParameterRule> parameterRules,
        MirrorDefaultParamPolicy defaultParamPolicy,
        boolean defaultInvertNewParams,
        MirrorSyncChannels channels,
        boolean enabled) {
    /**
     * Validates required identifiers, endpoints, and collections.
     *
     * @param relationId the relation ID
     * @param modelGuid the model guid
     * @param displayName the display name
     * @param kind the kind
     * @param leftGuid the left guid
     * @param rightGuid the right guid
     * @param leftId the left ID
     * @param rightId the right ID
     * @param parentPartId the parent part ID
     * @param axis the axis
     * @param vertexMapAtoB the vertex map ato b
     * @param parameterRules the parameter rules
     * @param defaultParamPolicy the default param policy
     * @param defaultInvertNewParams the default invert new params
     * @param channels the channels
     * @param enabled the enabled
     */
    public MirrorRelationDefinition {
        relationId = MirrorContracts.requireText(relationId, "relationId");
        modelGuid = MirrorContracts.requireText(modelGuid, "modelGuid");
        displayName = MirrorContracts.requireText(displayName, "displayName");
        kind = Objects.requireNonNull(kind, "kind");
        leftGuid = MirrorContracts.requireText(leftGuid, "leftGuid");
        rightGuid = MirrorContracts.requireText(rightGuid, "rightGuid");
        if (leftGuid.equals(rightGuid)) {
            throw new IllegalArgumentException("Mirror relation endpoints must be distinct objects.");
        }
        leftId = leftId == null ? "" : leftId.trim();
        rightId = rightId == null ? "" : rightId.trim();
        parentPartId = Objects.requireNonNull(parentPartId, "parentPartId");
        axis = Objects.requireNonNull(axis, "axis");
        vertexMapAtoB = List.copyOf(Objects.requireNonNull(vertexMapAtoB, "vertexMapAtoB"));
        parameterRules = List.copyOf(Objects.requireNonNull(parameterRules, "parameterRules"));
        defaultParamPolicy = Objects.requireNonNull(defaultParamPolicy, "defaultParamPolicy");
        channels = Objects.requireNonNull(channels, "channels");
    }

    /**
     * Returns a copy with updated enabled flag.
     *
     * @param nextEnabled the next enabled
     * @return the resulting {@code MirrorRelationDefinition}
     */
    public MirrorRelationDefinition withEnabled(final boolean nextEnabled) {
        return new MirrorRelationDefinition(
                relationId,
                modelGuid,
                displayName,
                kind,
                leftGuid,
                rightGuid,
                leftId,
                rightId,
                parentPartId,
                axis,
                vertexMapAtoB,
                parameterRules,
                defaultParamPolicy,
                defaultInvertNewParams,
                channels,
                nextEnabled);
    }

    /**
     * Returns a copy with updated Parts tree parent Part.
     *
     * @param nextParentPartId the next parent part ID
     * @return the resulting {@code MirrorRelationDefinition}
     */
    public MirrorRelationDefinition withParentPartId(final Optional<PartId> nextParentPartId) {
        return new MirrorRelationDefinition(
                relationId,
                modelGuid,
                displayName,
                kind,
                leftGuid,
                rightGuid,
                leftId,
                rightId,
                Objects.requireNonNull(nextParentPartId, "nextParentPartId"),
                axis,
                vertexMapAtoB,
                parameterRules,
                defaultParamPolicy,
                defaultInvertNewParams,
                channels,
                enabled);
    }

    /**
     * Returns a copy with updated parameter mapping rules.
     *
     * @param nextRules the next rules
     * @return the resulting {@code MirrorRelationDefinition}
     */
    public MirrorRelationDefinition withParameterRules(final List<MirrorParameterRule> nextRules) {
        return new MirrorRelationDefinition(
                relationId,
                modelGuid,
                displayName,
                kind,
                leftGuid,
                rightGuid,
                leftId,
                rightId,
                parentPartId,
                axis,
                vertexMapAtoB,
                nextRules,
                defaultParamPolicy,
                defaultInvertNewParams,
                channels,
                enabled);
    }
}
