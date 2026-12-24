package dev.turboism.sdk.cubism.mirror;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Request to duplicate one native Cubism object into a mirrored partner with configured parameters.
 *
 * @param modelGuid owning Cubism model GUID string
 * @param kind object category of the source object
 * @param sourceGuid native GUID of source object A
 * @param mirroredName display name assigned to newly created object B
 * @param targetPartId optional Part receiving created object B (empty keeps A's parent Part)
 * @param axis reflection axis used to mirror geometry and keyforms
 * @param parameterRules parameter mapping rules applied during duplication
 * @param channels property channels mirrored onto created object B
 */
@CubismEditor
public record DuplicateMirroredRequest(
        String modelGuid,
        MirrorObjectKind kind,
        String sourceGuid,
        String mirroredName,
        Optional<PartId> targetPartId,
        MirrorAxisSpec axis,
        List<MirrorParameterRule> parameterRules,
        MirrorSyncChannels channels) {
    /**
     * Validates request fields and defensively copies parameter rules.
     *
     * @param modelGuid the model guid
     * @param kind the kind
     * @param sourceGuid the source guid
     * @param mirroredName the mirrored name
     * @param targetPartId the target part ID
     * @param axis the axis
     * @param parameterRules the parameter rules
     * @param channels the channels
     */
    public DuplicateMirroredRequest {
        modelGuid = MirrorContracts.requireText(modelGuid, "modelGuid");
        kind = Objects.requireNonNull(kind, "kind");
        sourceGuid = MirrorContracts.requireText(sourceGuid, "sourceGuid");
        mirroredName = MirrorContracts.requireText(mirroredName, "mirroredName");
        targetPartId = Objects.requireNonNull(targetPartId, "targetPartId");
        axis = Objects.requireNonNull(axis, "axis");
        parameterRules = List.copyOf(Objects.requireNonNull(parameterRules, "parameterRules"));
        channels = Objects.requireNonNull(channels, "channels");
    }
}
