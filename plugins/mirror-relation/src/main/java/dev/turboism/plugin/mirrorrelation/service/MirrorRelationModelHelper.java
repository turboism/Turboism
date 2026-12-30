package dev.turboism.plugin.mirrorrelation.service;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorRelationTarget;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.mirror.TopologyCheckResult;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuRegistry.ObjectKind;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Pure model, topology, and definition-update helpers shared by the mirror relation plugin. */
public final class MirrorRelationModelHelper {

    private static final char MODEL_SCOPE_SEPARATOR = '@';

    private MirrorRelationModelHelper() {}

    /** Runtime state for one active mirror relation in a model. */
    public static final class ActiveRelation {
        /** Current immutable relation definition. */
        public volatile MirrorRelationDefinition definition;
        /** Active host registration for live synchronization. */
        public Registration liveRegistration;
        /** Latest reported health status. */
        public volatile MirrorRelationHealthStatus health = MirrorRelationHealthStatus.HEALTHY;
        /** Latest localized health message. */
        public volatile String healthMessage = "";

        /**
         * Creates an active relation wrapper.
         *
         * @param definition initial mirror relation definition
         * @param liveRegistration host live-sync registration
         */
        public ActiveRelation(final MirrorRelationDefinition definition, final Registration liveRegistration) {
            this.definition = definition;
            this.liveRegistration = liveRegistration;
            if (!definition.enabled()) {
                this.health = MirrorRelationHealthStatus.PAUSED;
            }
        }
    }

    /**
     * Result of prechecking link topology across candidate axes.
     *
     * @param axis selected or preferred mirror axis
     * @param result topology validation result
     */
    public record TopologyPrecheck(MirrorAxisSpec axis, TopologyCheckResult result) {}

    /**
     * Returns a copy of {@code def} rebound to {@code targetModelGuid}.
     *
     * @param def source relation definition
     * @param targetModelGuid new model GUID
     * @return rebound relation definition
     */
    public static MirrorRelationDefinition rebindDefinitionModelGuid(
            final MirrorRelationDefinition def, final String targetModelGuid) {
        return new MirrorRelationDefinition(
                def.relationId(),
                targetModelGuid,
                def.displayName(),
                def.kind(),
                def.leftGuid(),
                def.rightGuid(),
                def.leftId(),
                def.rightId(),
                def.parentPartId(),
                def.axis(),
                def.vertexMapAtoB(),
                def.parameterRules(),
                def.defaultParamPolicy(),
                def.defaultInvertNewParams(),
                def.channels(),
                def.enabled());
    }

    /**
     * Compares two possibly scoped model GUIDs by their raw GUID prefix.
     *
     * @param first first model GUID
     * @param second second model GUID
     * @return {@code true} if both share the same raw model GUID
     */
    public static boolean sameRawModelGuid(final String first, final String second) {
        return rawModelGuid(first).equals(rawModelGuid(second));
    }

    /**
     * Strips any trailing {@code @scope} suffix from a scoped model GUID.
     *
     * @param scopedModelGuid scoped or raw model GUID
     * @return raw model GUID
     */
    public static String rawModelGuid(final String scopedModelGuid) {
        final int sep = scopedModelGuid.indexOf(MODEL_SCOPE_SEPARATOR);
        return sep < 0 ? scopedModelGuid : scopedModelGuid.substring(0, sep);
    }

    /**
     * Returns a copy of {@code base} with updated editable fields.
     *
     * @param base original relation definition
     * @param displayName updated display name
     * @param axis updated mirror axis
     * @param vertexMapAtoB updated vertex correspondence map
     * @param defaultParamPolicy updated default parameter policy
     * @param channels updated sync channels
     * @param enabled updated enabled flag
     * @return updated relation definition
     */
    public static MirrorRelationDefinition withUpdatedFields(
            final MirrorRelationDefinition base,
            final String displayName,
            final MirrorAxisSpec axis,
            final List<Integer> vertexMapAtoB,
            final MirrorDefaultParamPolicy defaultParamPolicy,
            final MirrorSyncChannels channels,
            final boolean enabled) {
        return new MirrorRelationDefinition(
                base.relationId(),
                base.modelGuid(),
                displayName,
                base.kind(),
                base.leftGuid(),
                base.rightGuid(),
                base.leftId(),
                base.rightId(),
                base.parentPartId(),
                axis,
                vertexMapAtoB,
                base.parameterRules(),
                defaultParamPolicy,
                base.defaultInvertNewParams(),
                channels,
                enabled);
    }

    /**
     * Checks whether {@code def} references {@code objectGuid} as either endpoint.
     *
     * @param def relation definition
     * @param objectGuid candidate endpoint GUID
     * @return {@code true} if {@code objectGuid} is the left or right endpoint
     */
    public static boolean linksEndpoint(final MirrorRelationDefinition def, final String objectGuid) {
        return objectGuid != null && (objectGuid.equals(def.leftGuid()) || objectGuid.equals(def.rightGuid()));
    }

    /**
     * Checks whether two relations link the same pair of endpoints in either order.
     *
     * @param first first relation definition
     * @param second second relation definition
     * @return {@code true} if both link the same endpoint pair
     */
    public static boolean sameEndpointPair(
            final MirrorRelationDefinition first, final MirrorRelationDefinition second) {
        final String a1 = first.leftGuid();
        final String b1 = first.rightGuid();
        final String a2 = second.leftGuid();
        final String b2 = second.rightGuid();
        return (a1.equals(a2) && b1.equals(b2)) || (a1.equals(b2) && b1.equals(a2));
    }

    /**
     * Validates topology before opening the link dialog, prioritizing last axis then midpoint axes.
     *
     * @param mirrorService host mirror relation service
     * @param lastPreferredAxis user's last preferred mirror axis
     * @param modelGuid active model GUID
     * @param left left endpoint target
     * @param right right endpoint target
     * @return precheck outcome with chosen axis and topology result
     */
    public static TopologyPrecheck precheckLinkTopology(
            final ObjectMirrorRelationService mirrorService,
            final MirrorAxisSpec lastPreferredAxis,
            final String modelGuid,
            final MirrorRelationTarget left,
            final MirrorRelationTarget right) {
        final MirrorAxisSpec preferred = normalizeLinkAxis(lastPreferredAxis);
        final boolean mirrorPos = preferred.mirrorPosition();
        final List<MirrorAxisSpec> candidates = new ArrayList<>();
        addUniqueAxis(candidates, preferred);
        addUniqueAxis(candidates, MirrorAxisSpec.midpointVertical().withMirrorPosition(mirrorPos));
        addUniqueAxis(candidates, MirrorAxisSpec.midpointHorizontal().withMirrorPosition(mirrorPos));

        TopologyCheckResult firstFailure = null;
        for (final MirrorAxisSpec candidate : candidates) {
            final TopologyCheckResult check = mirrorService.validateTopology(modelGuid, left, right, candidate);
            if (check != null && check.compatible()) {
                return new TopologyPrecheck(candidate, check);
            }
            if (firstFailure == null && check != null) {
                firstFailure = check;
            }
        }
        final TopologyCheckResult failure = firstFailure != null
                ? firstFailure
                : TopologyCheckResult.incompatible("Topology check failed.", "", 0, 0, 0, 0, 0, 0, 0, 0);
        return new TopologyPrecheck(preferred, failure);
    }

    /**
     * Normalizes canvas-zero axes to object-midpoint axes for linking existing objects.
     *
     * @param axis candidate mirror axis, or {@code null}
     * @return normalized mirror axis specification
     */
    public static MirrorAxisSpec normalizeLinkAxis(final MirrorAxisSpec axis) {
        if (axis == null) {
            return MirrorAxisSpec.midpointVertical();
        }
        return switch (axis.mode()) {
            case CANVAS_X_ZERO -> MirrorAxisSpec.midpointVertical().withMirrorPosition(axis.mirrorPosition());
            case CANVAS_Y_ZERO -> MirrorAxisSpec.midpointHorizontal().withMirrorPosition(axis.mirrorPosition());
            case OBJECT_MIDPOINT_X, OBJECT_MIDPOINT_Y, CUSTOM -> axis;
        };
    }

    private static void addUniqueAxis(final List<MirrorAxisSpec> axes, final MirrorAxisSpec candidate) {
        if (candidate != null && !axes.contains(candidate)) {
            axes.add(candidate);
        }
    }

    /**
     * Resolves a live target from the mirror service, or builds a placeholder target if missing.
     *
     * @param mirrorService host mirror relation service
     * @param modelGuid active model GUID
     * @param kind mirror object kind
     * @param guid endpoint object GUID
     * @param id fallback object ID
     * @return resolved or placeholder target
     */
    public static MirrorRelationTarget resolveTargetOrPlaceholder(
            final ObjectMirrorRelationService mirrorService,
            final String modelGuid,
            final MirrorObjectKind kind,
            final String guid,
            final String id) {
        final MirrorRelationTarget live = mirrorService.resolveTarget(modelGuid, kind, guid);
        return live != null ? live : new MirrorRelationTarget(kind, guid, id, id.isBlank() ? guid : id);
    }

    /**
     * Resolves the display name of an endpoint, falling back to {@code fallbackId} or {@code guid}.
     *
     * @param mirrorService host mirror relation service
     * @param modelGuid active model GUID
     * @param kind mirror object kind
     * @param guid endpoint object GUID
     * @param fallbackId fallback object ID
     * @return endpoint display name
     */
    public static String resolveEndpointName(
            final ObjectMirrorRelationService mirrorService,
            final String modelGuid,
            final MirrorObjectKind kind,
            final String guid,
            final String fallbackId) {
        if (mirrorService != null && mirrorService.isAvailable()) {
            final MirrorRelationTarget target = mirrorService.resolveTarget(modelGuid, kind, guid);
            if (target != null && !target.displayName().isBlank()) {
                return target.displayName();
            }
        }
        return fallbackId == null || fallbackId.isBlank() ? guid : fallbackId;
    }

    /**
     * Picks the nearest non-root owning Part of object A, falling back to object B, then root.
     *
     * @param partA parent Part of endpoint A
     * @param partB parent Part of endpoint B
     * @param validPartIds set of valid Part IDs in the model
     * @return selected parent Part ID, or empty for root
     */
    public static Optional<PartId> selectNearestParentPart(
            final Optional<PartId> partA, final Optional<PartId> partB, final Set<PartId> validPartIds) {
        if (partA != null && partA.isPresent() && validPartIds.contains(partA.get())) {
            return partA;
        }
        if (partB != null && partB.isPresent() && validPartIds.contains(partB.get())) {
            return partB;
        }
        return Optional.empty();
    }

    /**
     * Resolves the owning Part ID of a mirror target in {@code model}.
     *
     * @param model active Cubism model
     * @param kind mirror object kind
     * @param target mirror endpoint target
     * @return parent Part ID, or empty if unavailable
     */
    public static Optional<PartId> resolveObjectParentPartId(
            final CubismModel model, final MirrorObjectKind kind, final MirrorRelationTarget target) {
        if (model == null || target == null || target.objectId().isBlank()) {
            return Optional.empty();
        }
        try {
            return switch (kind) {
                case ART_MESH ->
                    model.drawables().find(new ArtMeshId(target.objectId())).parentPartId();
                case WARP_DEFORMER, ROTATION_DEFORMER ->
                    model.deformers().find(new DeformerId(target.objectId())).parentPartId();
            };
        } catch (final RuntimeException ignored) {
            return Optional.empty();
        }
    }

    /**
     * Maps a context-menu {@link ObjectKind} to a {@link MirrorObjectKind}.
     *
     * @param kind context-menu object kind
     * @return matching mirror object kind, or {@code null} if unsupported
     */
    public static MirrorObjectKind toMirrorKind(final ObjectKind kind) {
        return switch (kind) {
            case ART_MESH -> MirrorObjectKind.ART_MESH;
            case WARP_DEFORMER -> MirrorObjectKind.WARP_DEFORMER;
            case ROTATION_DEFORMER -> MirrorObjectKind.ROTATION_DEFORMER;
            default -> null;
        };
    }

    /**
     * Extracts a text payload from an optional UI action event.
     *
     * @param event optional UI action event
     * @return text payload, or empty string if absent
     */
    public static String textPayload(final Optional<UiActionEvent> event) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.TextValue text) {
            return text.value();
        }
        return "";
    }

    /**
     * Extracts a selection payload from an optional UI action event.
     *
     * @param event optional UI action event
     * @return selection payload, or empty string if absent
     */
    public static String selectionPayload(final Optional<UiActionEvent> event) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.SelectionValue sel) {
            return sel.value();
        }
        return "";
    }

    /**
     * Extracts a boolean toggle payload from an optional UI action event.
     *
     * @param event optional UI action event
     * @param fallback fallback value if event has no toggle payload
     * @return toggle state
     */
    public static boolean togglePayload(final Optional<UiActionEvent> event, final boolean fallback) {
        if (event != null && event.isPresent() && event.get().value() instanceof UiActionEvent.ToggleValue toggle) {
            return toggle.value();
        }
        return fallback;
    }

    /**
     * Parses a {@link MirrorAxisMode} enum name, returning {@code null} if invalid.
     *
     * @param raw enum name string
     * @return parsed axis mode, or {@code null}
     */
    public static MirrorAxisMode parseAxisMode(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MirrorAxisMode.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Parses a {@link MirrorDefaultParamPolicy} enum name, returning {@code null} if invalid.
     *
     * @param raw enum name string
     * @return parsed default policy, or {@code null}
     */
    public static MirrorDefaultParamPolicy parseDefaultPolicy(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return MirrorDefaultParamPolicy.valueOf(raw);
        } catch (final IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Parses a finite float from text, returning {@code null} if blank, malformed, or non-finite.
     *
     * @param raw numeric string
     * @return parsed finite float, or {@code null}
     */
    public static Float parseFiniteFloat(final String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            final float value = Float.parseFloat(raw.trim());
            return Float.isFinite(value) ? value : null;
        } catch (final NumberFormatException ignored) {
            return null;
        }
    }
}
