package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.physics.NativePhysicsBridge;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.editor.timeline.AnimationParameterGroupLifecycleEvents;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceLifecycleEvents;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYureBinding;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.PhysicsSettings;
import dev.turboism.sdk.cubism.model.PhysicsSettingsSource;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Verified read-only projections of Editor document families: physics settings,
 * animation file contents, and auto-Yure evaluations.
 *
 * <p>Every projection is generation-bound through the shared model guard and
 * fails closed unless the exact verified capability is authorized. Reads never
 * mutate host state.</p>
 */
/** Shared read and coercion helpers for {@link EditorDocumentReadAccess}. */
abstract class EditorDocumentReadSupport {

    VerifiedMemberResolver resolver;
    EditorModelGuard modelGuard;
    dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator authoringCoordinator;
    PhysicsAuthoringRuntime physicsAuthoringRuntime;
    volatile dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents physicsSettingsLifecycleEvents =
            new dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents();
    volatile AnimationResourceLifecycleEvents animationResourceLifecycleEvents = new AnimationResourceLifecycleEvents();
    volatile AnimationParameterGroupLifecycleEvents animationParameterGroupLifecycleEvents =
            new AnimationParameterGroupLifecycleEvents();

    Map<String, ParameterId> safeParametersByGuid(final Object model) {
        try {
            return parametersByGuid(model);
        } catch (RuntimeException unavailable) {
            return Map.of();
        }
    }

    PhysicsSettingsSource physicsSource(final Object rawSource, final Map<String, ParameterId> paramByGuid) {
        requireInstance(
                "cubism.editor-model.physics-settings-source.class",
                rawSource,
                "Editor physics settings source is invalid.");
        final Object rawId = resolver.invoke("cubism.editor-model.physics-settings-source.id", rawSource);
        final String id =
                text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor physics settings source id");
        final String name = text(
                resolver.invoke("cubism.editor-model.physics-settings-source.name", rawSource),
                "Editor physics settings source name");
        final float totalAngle = number(
                resolver.invoke("cubism.editor-model.physics-settings-source.total-angle", rawSource),
                "Editor physics settings total angle");
        final int inputCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.inputs", rawSource),
                        "Editor physics inputs")
                .size();
        final int outputCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.outputs", rawSource),
                        "Editor physics outputs")
                .size();
        final int vertexCount = list(
                        resolver.invoke("cubism.editor-model.physics-settings-source.vertices", rawSource),
                        "Editor physics vertices")
                .size();
        NativePhysicsBridge.PhysicsGroupDetails details;
        try {
            details = NativePhysicsBridge.readDetails(resolver, rawSource, paramByGuid);
        } catch (RuntimeException fallback) {
            details = null;
        }
        final NativePhysicsBridge.PhysicsGroupDetails resolved = details;
        return new PhysicsSettingsSource() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String name() {
                return name;
            }

            @Override
            public boolean enabled() {
                return resolved == null || resolved.enabled();
            }

            @Override
            public float totalAngle() {
                return totalAngle;
            }

            @Override
            public int inputCount() {
                return inputCount;
            }

            @Override
            public int outputCount() {
                return outputCount;
            }

            @Override
            public int vertexCount() {
                return vertexCount;
            }

            @Override
            public float normalizationPositionMin() {
                return resolved == null ? -10.0F : resolved.normPosMin();
            }

            @Override
            public float normalizationPositionDefault() {
                return resolved == null ? 0.0F : resolved.normPosDefault();
            }

            @Override
            public float normalizationPositionMax() {
                return resolved == null ? 10.0F : resolved.normPosMax();
            }

            @Override
            public float normalizationAngleMin() {
                return resolved == null ? -10.0F : resolved.normAngleMin();
            }

            @Override
            public float normalizationAngleDefault() {
                return resolved == null ? 0.0F : resolved.normAngleDefault();
            }

            @Override
            public float normalizationAngleMax() {
                return resolved == null ? 10.0F : resolved.normAngleMax();
            }

            @Override
            public List<PhysicsSettings.InputBinding> inputs() {
                return resolved == null ? List.of() : resolved.inputs();
            }

            @Override
            public List<PhysicsSettings.OutputBinding> outputs() {
                return resolved == null ? List.of() : resolved.outputs();
            }

            @Override
            public List<PhysicsSettings.PendulumVertex> vertices() {
                return resolved == null ? List.of() : resolved.vertices();
            }
        };
    }

    Object extension(final Object deformerSource) {
        for (Object extension : list(
                resolver.invoke("cubism.editor-model.parameter-controllable-source.extensions", deformerSource),
                "Editor deformer extensions")) {
            if (resolver.isInstance("cubism.editor-model.auto-yure-config-extension.class", extension)) {
                return extension;
            }
        }
        return null;
    }

    String deformerId(final Object deformerSource) {
        final Object rawId = resolver.invoke("cubism.editor-model.parameter-controllable-source.id", deformerSource);
        if (rawId == null) {
            throw unavailable("Editor auto-Yure deformer id is unavailable.");
        }
        return text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor auto-Yure deformer id");
    }

    Map<String, ParameterId> parametersByGuid(final Object model) {
        final Map<String, ParameterId> byGuid = new LinkedHashMap<>();
        final Object parameterSet = resolver.invoke("cubism.editor-model.model.parameter-set", model);
        if (parameterSet == null) {
            throw unavailable("Editor parameter set is unavailable.");
        }
        for (Object parameter : list(
                resolver.invoke("cubism.editor-model.parameter-set.parameters", parameterSet), "Editor parameters")) {
            requireInstance("cubism.editor-model.parameter.class", parameter, "Editor parameter is invalid.");
            final Object parameterSource = resolver.invoke("cubism.editor-model.parameter.source", parameter);
            if (parameterSource == null) {
                throw unavailable("Editor parameter source is unavailable.");
            }
            final String guid = guidValue(
                    resolver.invoke("cubism.editor-model.parameter-source.guid", parameterSource),
                    "Editor parameter GUID");
            final Object rawId = resolver.invoke("cubism.editor-model.parameter.id", parameter);
            final String id = text(resolver.invoke("cubism.editor-model.id.value", rawId), "Editor parameter id");
            if (byGuid.put(guid, new ParameterId(id)) != null) {
                throw unavailable("Editor parameter GUIDs are not unique: " + guid);
            }
        }
        return Map.copyOf(byGuid);
    }

    AutoYureConfig yureConfig(final Object rawConfig) {
        final Object left = resolver.invoke("cubism.editor-model.auto-yure-config.left", rawConfig);
        final Object right = resolver.invoke("cubism.editor-model.auto-yure-config.right", rawConfig);
        final boolean sync = flag(
                resolver.invoke("cubism.editor-model.auto-yure-config.sync-left-right", rawConfig),
                "Editor auto-Yure sync flag");
        final YureRootDirection root =
                rootDirection(resolver.invoke("cubism.editor-model.auto-yure-config.root-direction", rawConfig));
        final boolean flip = flag(
                resolver.invoke("cubism.editor-model.auto-yure-config.flip", rawConfig), "Editor auto-Yure flip flag");
        final YureDeformConfig leftConfig = yureDeform(left);
        final YureDeformConfig rightConfig = yureDeform(right);
        return new AutoYureConfig() {
            @Override
            public YureDeformConfig left() {
                return leftConfig;
            }

            @Override
            public YureDeformConfig right() {
                return rightConfig;
            }

            @Override
            public boolean syncLeftRight() {
                return sync;
            }

            @Override
            public YureRootDirection rootDirection() {
                return root;
            }

            @Override
            public boolean isFlip() {
                return flip;
            }
        };
    }

    YureDeformConfig yureDeform(final Object rawConfig) {
        requireInstance(
                "cubism.editor-model.yure-deform-config.class",
                rawConfig,
                "Editor auto-Yure deformation config is invalid.");
        final float scalePercentX = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.scale-percent-x", rawConfig),
                "Editor auto-Yure scale percent X");
        final float scalePercentY = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.scale-percent-y", rawConfig),
                "Editor auto-Yure scale percent Y");
        final float expandScale = number(
                resolver.invoke("cubism.editor-model.yure-deform-config.expand-scale", rawConfig),
                "Editor auto-Yure expand scale");
        final double decayLevel = doubleValue(
                resolver.invoke("cubism.editor-model.yure-deform-config.decay-level", rawConfig),
                "Editor auto-Yure decay level");
        return new YureDeformConfig() {
            @Override
            public float scalePercentX() {
                return scalePercentX;
            }

            @Override
            public float scalePercentY() {
                return scalePercentY;
            }

            @Override
            public float expandScale() {
                return expandScale;
            }

            @Override
            public double decayLevel() {
                return decayLevel;
            }
        };
    }

    YureRootDirection rootDirection(final Object rawDirection) {
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.top")) {
            return YureRootDirection.TOP;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.right")) {
            return YureRootDirection.RIGHT;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.bottom")) {
            return YureRootDirection.BOTTOM;
        }
        if (sameInstance(rawDirection, "cubism.editor-model.auto-yure-config-root-direction.left")) {
            return YureRootDirection.LEFT;
        }
        throw unavailable("Editor auto-Yure root direction is invalid.");
    }

    boolean sameInstance(final Object value, final String fieldAlias) {
        return value != null && value == resolver.readStaticField(fieldAlias);
    }

    String sceneName(final Object sceneSource) {
        requireInstance("cubism.editor-model.scene-source.class", sceneSource, "Editor animation scene is invalid.");
        return text(
                resolver.invoke("cubism.editor-model.scene-source.scene-name", sceneSource),
                "Editor animation scene name");
    }

    /**
     * Returns true when the animation contains at least one Live2D-model track
     * whose linked model source is {@code source} (identity, or guid equality as
     * a fallback for separately resolved instances of the same file).
     */
    boolean linksModel(
            final Object animation, final Object source, final String modelGuid, final java.io.File modelFile) {
        for (Object sceneSource :
                list(resolver.invoke("cubism.editor-model.animation.scenes", animation), "Editor animation scenes")) {
            final Object rootTrack = resolver.invoke("cubism.editor-model.scene-source.root-track", sceneSource);
            if (rootTrack != null && trackTreeLinksModel(rootTrack, source, modelGuid, modelFile, 0)) {
                return true;
            }
        }
        return false;
    }

    boolean trackTreeLinksModel(
            final Object trackSource,
            final Object source,
            final String modelGuid,
            final java.io.File modelFile,
            final int depth) {
        if (depth > 64 || trackSource == null) {
            return false;
        }
        if (resolver.isInstance("cubism.editor-model.track-model.class", trackSource)) {
            final Object linked = resolver.invoke("cubism.editor-model.track-model.model", trackSource);
            if (linked == source) {
                return true;
            }
            // A track's resource resolves its CModelSource lazily through the
            // linked .cmo3 file, so a live editor holds a different source
            // instance (and instance guid) than the open modeling document.
            // The durable link is the resource's source file path.
            final Object resourceRef = resolver.invoke("cubism.editor-model.track-model.resource-ref", trackSource);
            final java.io.File linkedFile = resourceRef == null
                    ? null
                    : normalizedFile(resolver.invoke("cubism.editor-model.resource-file.src-file", resourceRef));
            if (linkedFile != null && linkedFile.equals(modelFile)) {
                return true;
            }
            if (linked != null
                    && modelGuid != null
                    && resolver.isInstance("cubism.editor-model.model-source.class", linked)) {
                final Object linkedGuid = resolver.invoke("cubism.editor-model.model-source.guid", linked);
                if (linkedGuid != null
                        && modelGuid.equals(resolver.invoke("cubism.editor-model.guid.value", linkedGuid))) {
                    return true;
                }
            }
        }
        if (!resolver.isInstance("cubism.editor-model.track-group.class", trackSource)) {
            return false;
        }
        for (Object child : list(
                resolver.invoke("cubism.editor-model.track-group.children", trackSource),
                "Editor animation track children")) {
            if (trackTreeLinksModel(child, source, modelGuid, modelFile, depth + 1)) {
                return true;
            }
        }
        return false;
    }

    static java.io.File normalizedFile(final Object file) {
        if (!(file instanceof java.io.File candidate)) {
            return null;
        }
        try {
            return candidate.getCanonicalFile();
        } catch (java.io.IOException failure) {
            return candidate.getAbsoluteFile().toPath().normalize().toFile();
        }
    }

    float vectorComponent(final Object vector, final String alias, final String label) {
        requireInstance("cubism.editor-model.vector2.class", vector, "Editor vector is invalid.");
        return number(resolver.invoke(alias, vector), label);
    }

    String guidValue(final Object rawGuid, final String label) {
        if (rawGuid == null) {
            throw unavailable(label + " is unavailable.");
        }
        return text(resolver.invoke("cubism.editor-model.guid.value", rawGuid), label);
    }

    static List<?> list(final Object value, final String label) {
        return EditorAuthoringCoercions.copyList(value, () -> unavailable(label + " is unavailable."));
    }

    void requireInstance(final String classAlias, final Object value, final String message) {
        if (!resolver.isInstance(classAlias, value)) {
            throw unavailable(message);
        }
    }

    void requireAuthorization(
            final String sliceId, final String capabilityId, final java.util.Set<String> aliases, final String label) {
        if (!resolver.authorizesFeature(sliceId, capabilityId, aliases)) {
            throw new UnsupportedOperationException(label + " is unavailable without exact verified host evidence.");
        }
    }

    static String text(final Object value, final String label) {
        return EditorAuthoringCoercions.requireText(value, () -> unavailable(label + " is invalid."));
    }

    static boolean flag(final Object value, final String label) {
        if (!(value instanceof Boolean result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    static float number(final Object value, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(value, () -> unavailable(label + " is invalid."));
    }

    static double doubleValue(final Object value, final String label) {
        if (!(value instanceof Double result) || !Double.isFinite(result)) {
            throw unavailable(label + " is invalid.");
        }
        return result;
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    record SimpleAutoYureBinding(DeformerId deformerId, ParameterId parameterId, AutoYureConfig config)
            implements AutoYureBinding {}
}
