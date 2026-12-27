package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.ShapeCopyPasteVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Production {@link ShapeCopyPasteHostBridge} backed strictly by {@link VerifiedMemberResolver}
 * and {@link ShapeCopyPasteVerificationManifest}.
 *
 * <p>Contains zero hardcoded obfuscated host class/method/field names, zero bare Cubism version
 * strings, and zero polling loops.</p>
 */
public final class VerifiedShapeCopyPasteHostBridge implements ShapeCopyPasteHostBridge {

    static final String ALIAS_UTIL_INSTANCE = "shape.copypaste.util.instance";
    static final String ALIAS_UTIL_COPY_ONE = "shape.copypaste.util.copy-one";
    static final String ALIAS_CONTROLLABLE_GET_CALCULATED_FORM = "shape.copypaste.controllable.get-calculated-form";
    static final String ALIAS_FORM_GET_ALL_POINT_REF = "shape.copypaste.form.get-all-point-ref";
    static final String ALIAS_COPY_DATA_WEIGHT_LIST = "shape.copypaste.copy-data.weight-list";
    static final String ALIAS_TYPE_ART_MESH = "shape.copypaste.type.art-mesh";
    static final String ALIAS_TYPE_ART_PATH = "shape.copypaste.type.art-path";
    static final String ALIAS_TYPE_WARP_DEFORMER = "shape.copypaste.type.warp-deformer";
    static final String ALIAS_TYPE_ROTATION_DEFORMER = "shape.copypaste.type.rotation-deformer";
    static final String ALIAS_V50_BLEND_PASTE = "shape.copypaste.v50.blend-paste";
    static final String ALIAS_V52_APPLY_MAP = "shape.copypaste.v52.apply-map";
    static final String ALIAS_V53_TYPE_PART = "shape.copypaste.v53.type.part";
    static final String ALIAS_V53_TYPE_ALIAS = "shape.copypaste.v53.type.alias";
    static final String ALIAS_V53_CONSTRAINT_GET_LIST = "shape.copypaste.v53.constraint-set.get-constraints";
    static final String ALIAS_V53_CONSTRAINT_CLEAR = "shape.copypaste.v53.constraint-set.clear";
    static final String ALIAS_V53_CONSTRAINT_TRY_ADD = "shape.copypaste.v53.constraint-set.try-add";
    static final String ALIAS_V53_CONSTRAINT_CREATE_UNDO = "shape.copypaste.v53.constraint-set.create-undo";
    static final String ALIAS_V53_CONSTRAINT_MORPH_PARAM = "shape.copypaste.v53.constraint.get-morph-param";
    static final String ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM = "shape.copypaste.v53.constraint.get-constraint-param";
    static final String ALIAS_V53_CONSTRAINT_VALUE = "shape.copypaste.v53.constraint.get-constraint-value";
    static final String ALIAS_V53_CONSTRAINT_WEIGHT = "shape.copypaste.v53.constraint.get-blend-weight";

    private static final String CAPABILITY_ID = "cubism.shape.copy-paste";
    private static final Set<String> V52_CAPABILITY_ALIASES = Set.of(ALIAS_V52_APPLY_MAP);
    private static final Set<String> V53_CAPABILITY_ALIASES = Set.of(
            ALIAS_V53_TYPE_PART,
            ALIAS_V53_TYPE_ALIAS,
            ALIAS_V53_CONSTRAINT_GET_LIST,
            ALIAS_V53_CONSTRAINT_CLEAR,
            ALIAS_V53_CONSTRAINT_TRY_ADD,
            ALIAS_V53_CONSTRAINT_CREATE_UNDO,
            ALIAS_V53_CONSTRAINT_MORPH_PARAM,
            ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM,
            ALIAS_V53_CONSTRAINT_VALUE,
            ALIAS_V53_CONSTRAINT_WEIGHT);

    /** Callback seam for active-document modeling transactions and object lookup. */
    public interface ModelingSessionAccess {
        /**
         * Returns whether the canvas is currently editing.
         *
         * @return {@code true} if the canvas is currently in an edit state
         */
        boolean isCanvasEditing();

        /**
         * Resolves a host {@code ACParameterControllable} by ID.
         *
         * @param objectId stable model object identifier
         * @return host object instance if found
         */
        Optional<Object> findHostObject(String objectId);

        /**
         * Resolves the {@code MorphTargetBlendWeightConstraintSet} for a host object (5.3+).
         *
         * @param hostObject opaque host model object
         * @return host constraint set if available
         */
        Optional<Object> constraintSetOf(Object hostObject);

        /**
         * Executes {@code body} inside a single atomic host Undo transaction with rollback on error.
         *
         * @param undoLabel undo group label
         * @param body transactional callback receiving the active host undo group
         */
        void runInUndoGroup(String undoLabel, Function<Object, Void> body);

        /**
         * Reads effective host paste-blend settings.
         *
         * @return current paste-blend settings snapshot
         */
        PasteBlendSettingsSnapshot readPasteBlendSettings();

        /**
         * Writes host paste-blend settings with readback verification and rollback on failure.
         *
         * @param overwriteKeyform whether paste-blend overwrites existing keyform values
         * @param blendWeight finite blend weight in {@code [0.0, 1.0]}
         * @return readback-verified settings snapshot
         */
        PasteBlendSettingsSnapshot writePasteBlendSettings(boolean overwriteKeyform, float blendWeight);
    }

    private final VerifiedMemberResolver resolver;
    private final ModelingSessionAccess session;
    private final boolean v52Authorized;
    private final boolean v53Authorized;

    /**
     * Creates a verified host bridge bound to a {@link VerifiedMemberResolver} for the active
     * Cubism Editor JAR.
     *
     * @param resolver verified member resolver for the {@code shape-copy-paste} manifest
     * @param session active modeling session access seam
     */
    public VerifiedShapeCopyPasteHostBridge(
            final VerifiedMemberResolver resolver, final ModelingSessionAccess session) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.session = Objects.requireNonNull(session, "session");
        this.v53Authorized = resolver.authorizesFeature(
                ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_3, CAPABILITY_ID, V53_CAPABILITY_ALIASES);
        this.v52Authorized = v53Authorized
                || resolver.authorizesFeature(
                        ShapeCopyPasteVerificationManifest.ADAPTER_SLICE_ID_V5_2,
                        CAPABILITY_ID,
                        V52_CAPABILITY_ALIASES);
    }

    @Override
    public String cubismVersion() {
        return resolver.cubismVersion();
    }

    @Override
    public boolean supportsMappedPaste() {
        return v52Authorized;
    }

    @Override
    public boolean supportsConstraintPaste() {
        return v53Authorized;
    }

    @Override
    public boolean isCanvasEditing() {
        return session.isCanvasEditing();
    }

    @Override
    public Optional<ResolvedObject> findObject(final String objectId) {
        return session.findHostObject(objectId)
                .flatMap(hostObject -> classify(hostObject)
                        .map(kind -> new ResolvedObject(
                                objectId, kind, hostObject, resolveVertexCount(hostObject), 0)));
    }

    @Override
    public CapturedShape captureShape(final ResolvedObject source) {
        final Object util = resolver.readStaticField(ALIAS_UTIL_INSTANCE);
        final Object copyData = resolver.invoke(ALIAS_UTIL_COPY_ONE, util, source.hostObject());
        if (copyData == null) {
            throw new IllegalStateException("Host copy returned null shape data for " + source.objectId());
        }
        final int pointWeightCount = resolvePointWeightCount(copyData);
        final ResolvedObject enrichedSource = new ResolvedObject(
                source.objectId(), source.kind(), source.hostObject(), source.vertexCount(), pointWeightCount);
        return new CapturedShape(enrichedSource, copyData);
    }

    @Override
    public void applyBlendPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel) {
        session.runInUndoGroup(undoLabel, groupUndo -> {
            final Object util = resolver.readStaticField(ALIAS_UTIL_INSTANCE);
            if (v52Authorized) {
                final Map<Object, Object> blendMap = new LinkedHashMap<>(pairs.size());
                for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                    blendMap.put(pair.getValue().hostObject(), pair.getKey().hostCopyData());
                }
                resolver.invoke(ALIAS_V52_APPLY_MAP, util, blendMap, blendWeight, List.of(), overwriteKeyform);
            } else {
                final List<Object> copyDataList = new ArrayList<>(pairs.size());
                final List<Object> targetList = new ArrayList<>(pairs.size());
                for (final Map.Entry<CapturedShape, ResolvedObject> pair : pairs) {
                    copyDataList.add(pair.getKey().hostCopyData());
                    targetList.add(pair.getValue().hostObject());
                }
                resolver.invoke(ALIAS_V50_BLEND_PASTE, util, copyDataList, blendWeight, targetList, List.of());
            }
            return null;
        });
    }

    @Override
    public void applyMappedPaste(
            final List<Map.Entry<CapturedShape, ResolvedObject>> pairs,
            final float blendWeight,
            final boolean overwriteKeyform,
            final String undoLabel) {
        if (!v52Authorized) {
            throw new UnsupportedOperationException("Multi-object mapped paste is not verified for this host");
        }
        applyBlendPaste(pairs, blendWeight, overwriteKeyform, undoLabel);
    }

    @Override
    public void applyConstraintPaste(
            final ResolvedObject source,
            final List<ResolvedObject> targets,
            final boolean overwriteExisting,
            final String undoLabel) {
        if (!v53Authorized) {
            throw new UnsupportedOperationException("Constraint paste is not verified for this host");
        }
        final Object sourceConstraintSet = session.constraintSetOf(source.hostObject())
                .orElseThrow(() -> new IllegalStateException("Constraint set unavailable for " + source.objectId()));
        final List<?> sourceConstraints = (List<?>) resolver.invoke(ALIAS_V53_CONSTRAINT_GET_LIST, sourceConstraintSet);
        if (sourceConstraints == null) {
            throw new IllegalStateException("Host returned null constraint list for " + source.objectId());
        }
        for (final Object constraint : sourceConstraints) {
            if (constraint == null) {
                throw new IllegalStateException("Host returned null constraint entry for " + source.objectId());
            }
        }
        session.runInUndoGroup(undoLabel, groupUndo -> {
            for (final ResolvedObject target : targets) {
                final Object targetConstraintSet = session.constraintSetOf(target.hostObject())
                        .orElseThrow(
                                () -> new IllegalStateException("Constraint set unavailable for " + target.objectId()));
                resolver.invoke(ALIAS_V53_CONSTRAINT_CREATE_UNDO, targetConstraintSet, undoLabel);
                if (overwriteExisting) {
                    resolver.invoke(ALIAS_V53_CONSTRAINT_CLEAR, targetConstraintSet);
                }
                for (final Object constraint : sourceConstraints) {
                    final Object morphParam = resolver.invoke(ALIAS_V53_CONSTRAINT_MORPH_PARAM, constraint);
                    final Object constraintParam =
                            resolver.invoke(ALIAS_V53_CONSTRAINT_CONSTRAINT_PARAM, constraint);
                    final float constraintValue = (Float) resolver.invoke(ALIAS_V53_CONSTRAINT_VALUE, constraint);
                    final float blendWeight = (Float) resolver.invoke(ALIAS_V53_CONSTRAINT_WEIGHT, constraint);
                    final Object added = resolver.invoke(
                            ALIAS_V53_CONSTRAINT_TRY_ADD,
                            targetConstraintSet,
                            morphParam,
                            constraintParam,
                            constraintValue,
                            blendWeight);
                    if (!Boolean.TRUE.equals(added)) {
                        throw new IllegalStateException(
                                "Host rejected constraint addition on target " + target.objectId());
                    }
                }
            }
            return null;
        });
    }

    @Override
    public PasteBlendSettingsSnapshot readPasteBlendSettings() {
        return session.readPasteBlendSettings();
    }

    @Override
    public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwriteKeyform, final float blendWeight) {
        return session.writePasteBlendSettings(overwriteKeyform, blendWeight);
    }

    private int resolveVertexCount(final Object hostObject) {
        final Object form = resolver.invoke(ALIAS_CONTROLLABLE_GET_CALCULATED_FORM, hostObject);
        if (form == null) {
            return 0;
        }
        final Object points = resolver.invoke(ALIAS_FORM_GET_ALL_POINT_REF, form);
        return points instanceof List<?> list ? list.size() : 0;
    }

    private int resolvePointWeightCount(final Object copyData) {
        final Object weights = resolver.invoke(ALIAS_COPY_DATA_WEIGHT_LIST, copyData);
        return weights instanceof float[] array ? array.length : 0;
    }

    private Optional<ShapeObjectKind> classify(final Object hostObject) {
        try {
            if (resolver.isInstance(ALIAS_TYPE_ART_MESH, hostObject)) {
                return Optional.of(ShapeObjectKind.ART_MESH);
            }
            if (resolver.isInstance(ALIAS_TYPE_ART_PATH, hostObject)) {
                return Optional.of(ShapeObjectKind.ART_PATH);
            }
            if (resolver.isInstance(ALIAS_TYPE_WARP_DEFORMER, hostObject)) {
                return Optional.of(ShapeObjectKind.WARP_DEFORMER);
            }
            if (resolver.isInstance(ALIAS_TYPE_ROTATION_DEFORMER, hostObject)) {
                return Optional.of(ShapeObjectKind.ROTATION_DEFORMER);
            }
            if (v53Authorized && resolver.isInstance(ALIAS_V53_TYPE_PART, hostObject)) {
                return Optional.of(ShapeObjectKind.PART);
            }
            if (v53Authorized && resolver.isInstance(ALIAS_V53_TYPE_ALIAS, hostObject)) {
                return Optional.of(ShapeObjectKind.ALIAS);
            }
            return Optional.empty();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Creates a live delegating service backed by a dynamic provider (fails closed when absent).
     *
     * @param provider dynamic supplier of the active host service
     * @param hostPresent supplier indicating whether the Cubism host is currently present
     * @return delegating {@link dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService}
     */
    public static dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService createDelegating(
            final Supplier<Optional<dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService>> provider,
            final BooleanSupplier hostPresent) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(hostPresent, "hostPresent");
        final dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService unavailable =
                dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.unavailable();
        return new dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService() {
            private dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService resolve() {
                if (!hostPresent.getAsBoolean()) {
                    return unavailable;
                }
                return provider.get().orElse(unavailable);
            }

            @Override
            public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
                return resolve().copyShapes(objectIds);
            }

            @Override
            public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
                return resolve().blendPaste(request);
            }

            @Override
            public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
                return resolve().mappedPaste(request);
            }

            @Override
            public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
                return resolve().constraintPaste(request);
            }

            @Override
            public PasteBlendSettingsSnapshot pasteBlendSettings() {
                return resolve().pasteBlendSettings();
            }

            @Override
            public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                    final boolean overwriteKeyform, final float blendWeight) {
                return resolve().updatePasteBlendSettings(overwriteKeyform, blendWeight);
            }

            @Override
            public boolean releaseSession(final String sessionId) {
                return resolve().releaseSession(sessionId);
            }
        };
    }
}
