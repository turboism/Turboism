package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.CoordinatorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.mapping.verification.DeformerLifecycleSliceLoader;
import dev.turboism.mapping.verification.DeformerLifecycleVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Point2;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Verified native bridge for deformer original-shape snapshot reads and Undo-integrated mutations
 * (Cubism Editor 5.2.00+).
 *
 * <p>All original-shape host calls dispatch through {@link GeneratedDeformerOriginalShapeCallSites}
 * bound via {@link EditorCallSiteScope} and fail closed with {@link UnsupportedOperationException}
 * on Cubism Editor versions before 5.2.00.</p>
 */
final class NativeDeformerOriginalShapeBridge {

    private static final String UNSUPPORTED_MESSAGE = "Deformer original shape requires Cubism Editor 5.2.00 or later.";

    private static final EditorCallSiteScope<GeneratedDeformerOriginalShapeCallSites> CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedDeformerOriginalShapeCallSites::bind,
                    GeneratedDeformerOriginalShapeCallSites::isClosed,
                    GeneratedDeformerOriginalShapeCallSites::close);

    private NativeDeformerOriginalShapeBridge() {}

    record AuthoringTarget(
            VerifiedMemberResolver editorResolver,
            EditorCurrentGuard currentGuard,
            EditorAuthoringTransactionCoordinator coordinator,
            Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            String identity,
            Object modelSource,
            Object model,
            String deformerId,
            Object deformerSource,
            Object deformerInstance) {}

    private static <T> T withCallSites(
            final VerifiedMemberResolver lifecycleResolver,
            final Function<GeneratedDeformerOriginalShapeCallSites, T> action) {
        return CALL_SITES.withHandles(lifecycleResolver, action);
    }

    static boolean hasOriginalShape(
            final VerifiedMemberResolver editorResolver, final Supplier<Object> deformerSourceSupplier) {
        return EditorHostThread.dispatch(
                "Check deformer original shape", () -> hasOriginalShape(editorResolver, deformerSourceSupplier.get()));
    }

    static boolean hasOriginalShape(final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return hasOriginalShapeWithLifecycle(
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null), deformerSource);
    }

    static boolean hasOriginalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        return withCallSites(lifecycleResolver, sites -> {
            final Object helper = sites.helperInstance().readStatic();
            final Object shape = sites.find().invoke(helper, deformerSource);
            return isAvailable(sites, shape);
        });
    }

    static Optional<Deformer.OriginalShape> originalShape(
            final VerifiedMemberResolver editorResolver, final Supplier<Object> deformerSourceSupplier) {
        return EditorHostThread.dispatch(
                "Read deformer original shape", () -> originalShape(editorResolver, deformerSourceSupplier.get()));
    }

    static Optional<Deformer.OriginalShape> originalShape(
            final VerifiedMemberResolver editorResolver, final Object deformerSource) {
        return originalShapeWithLifecycle(
                DeformerLifecycleSliceLoader.resolveFor(editorResolver).orElse(null), deformerSource);
    }

    static Optional<Deformer.OriginalShape> originalShapeWithLifecycle(
            final VerifiedMemberResolver lifecycleResolver, final Object deformerSource) {
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        return withCallSites(lifecycleResolver, sites -> {
            final Object helper = sites.helperInstance().readStatic();
            final Object shape = sites.find().invoke(helper, deformerSource);
            if (shape == null) {
                return Optional.empty();
            }
            return Optional.of(readSnapshot(sites, shape));
        });
    }

    static void setAutoRefresh(final AuthoringTarget target, final boolean autoRefreshAvailable) {
        setAutoRefresh(
                target.editorResolver(),
                DeformerLifecycleSliceLoader.resolveFor(target.editorResolver()).orElse(null),
                target.currentGuard(),
                target.coordinator(),
                target.binding(),
                target.identity(),
                target.modelSource(),
                target.model(),
                target.deformerId(),
                target.deformerSource(),
                autoRefreshAvailable);
    }

    static void setAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource,
            final boolean autoRefreshAvailable) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        NativeDeformerLifecycleBridge.requireCoordinator(
                coordinator, binding, "Set deformer original shape auto-refresh");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch(
                "Set deformer original shape auto-refresh",
                () -> withCallSites(lifecycleResolver, sites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = sites.helperInstance().readStatic();
                    final Object shape = sites.find().invoke(helper, deformerSource);
                    if (!isAvailable(sites, shape)) {
                        throw new IllegalStateException(
                                "Deformer has no available original shape to update auto-refresh: " + deformerId);
                    }
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.original-shape.set-auto-refresh",
                                    "Turboism: Set Deformer Original Shape Auto-Refresh")
                            .subject(subjectId)
                            .refusalLabel("Deformer.setOriginalShapeAutoRefresh")
                            .admit((edit, label) -> {
                                final Object undo = sites.undoInit().construct(deformerSource);
                                if (!NativeDeformerLifecycleBridge.addUndoEdit(editorResolver, edit, undo)) {
                                    throw new IllegalStateException(
                                            "Deformer original shape auto-refresh Undo admission failed.");
                                }
                            })
                            .mutate(() -> {
                                sites.setAutoRefreshAvailable().invoke(shape, Boolean.valueOf(autoRefreshAvailable));
                                NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource);
                            })
                            .verifyApplied(() -> verifyAutoRefresh(sites, helper, deformerSource, autoRefreshAvailable))
                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    static void lockAutoRefresh(final AuthoringTarget target) {
        lockAutoRefresh(
                target.editorResolver(),
                DeformerLifecycleSliceLoader.resolveFor(target.editorResolver()).orElse(null),
                target.currentGuard(),
                target.coordinator(),
                target.binding(),
                target.identity(),
                target.modelSource(),
                target.model(),
                target.deformerId(),
                target.deformerSource());
    }

    static void lockAutoRefresh(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        NativeDeformerLifecycleBridge.requireCoordinator(
                coordinator, binding, "Lock deformer original shape auto-refresh");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch(
                "Lock deformer original shape auto-refresh",
                () -> withCallSites(lifecycleResolver, sites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = sites.helperInstance().readStatic();
                    final Object shape = sites.find().invoke(helper, deformerSource);
                    if (!isAvailable(sites, shape)) {
                        throw new IllegalStateException(
                                "Deformer has no available original shape to lock auto-refresh: " + deformerId);
                    }
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.original-shape.lock-auto-refresh",
                                    "Turboism: Lock Deformer Original Shape Auto-Refresh")
                            .subject(subjectId)
                            .refusalLabel("Deformer.lockOriginalShapeAutoRefresh")
                            .admit((edit, label) -> {
                                final Object undo = sites.undoInit().construct(deformerSource);
                                if (!NativeDeformerLifecycleBridge.addUndoEdit(editorResolver, edit, undo)) {
                                    throw new IllegalStateException(
                                            "Deformer original shape auto-refresh Undo admission failed.");
                                }
                            })
                            .mutate(() -> {
                                sites.lockAutoRefresh().invoke(shape);
                                NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource);
                            })
                            .verifyApplied(() -> verifyAutoRefresh(sites, helper, deformerSource, false))
                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    static void restore(final AuthoringTarget target) {
        restore(
                target.editorResolver(),
                DeformerLifecycleSliceLoader.resolveFor(target.editorResolver()).orElse(null),
                target.currentGuard(),
                target.coordinator(),
                target.binding(),
                target.identity(),
                target.modelSource(),
                target.model(),
                target.deformerId(),
                target.deformerSource());
    }

    static void restore(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        NativeDeformerLifecycleBridge.requireCoordinator(coordinator, binding, "Restore deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch(
                "Restore deformer original shape",
                () -> withCallSites(lifecycleResolver, sites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = sites.helperInstance().readStatic();
                    final Object existing = sites.find().invoke(helper, deformerSource);
                    if (!isAvailable(sites, existing)) {
                        throw new IllegalStateException(
                                "Deformer has no saved original shape to restore: " + deformerId);
                    }
                    final NativeDeformerLifecycleBridge.ModelingContext ctx =
                            NativeDeformerLifecycleBridge.resolveModelingContext(editorResolver);
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.restore-original-shape",
                                    "Turboism: Restore Deformer Original Shape")
                            .subject(subjectId)
                            .refusalLabel("Deformer.restoreOriginalShape")
                            .admit((edit, label) -> {
                                sites.restore().invoke(helper, ctx.editMode(), List.of(deformerSource), edit);
                                NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource);
                            })
                            .mutate(() -> NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource))
                            .verifyApplied(() -> deformerId.equals(
                                            NativeDeformerLifecycleBridge.readSourceId(editorResolver, deformerSource))
                                    && isAvailable(sites, sites.find().invoke(helper, deformerSource)))
                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    static void update(final AuthoringTarget target) {
        update(
                target.editorResolver(),
                DeformerLifecycleSliceLoader.resolveFor(target.editorResolver()).orElse(null),
                target.currentGuard(),
                target.coordinator(),
                target.binding(),
                target.identity(),
                target.modelSource(),
                target.model(),
                target.deformerId(),
                target.deformerInstance());
    }

    static void update(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerInstance) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerInstance, "deformerInstance");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        NativeDeformerLifecycleBridge.requireCoordinator(coordinator, binding, "Update deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch(
                "Update deformer original shape",
                () -> withCallSites(lifecycleResolver, sites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = sites.helperInstance().readStatic();
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.update-original-shape", "Turboism: Update Deformer Original Shape")
                            .subject(subjectId)
                            .refusalLabel("Deformer.updateOriginalShape")
                            .admit((edit, label) -> {
                                sites.update().invoke(helper, deformerInstance, edit, Boolean.TRUE, Boolean.FALSE);
                                NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource);
                            })
                            .mutate(() -> NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource))
                            .verifyApplied(() -> verifyPresent(editorResolver, sites, helper, deformerInstance))
                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    static void delete(final AuthoringTarget target) {
        delete(
                target.editorResolver(),
                DeformerLifecycleSliceLoader.resolveFor(target.editorResolver()).orElse(null),
                target.currentGuard(),
                target.coordinator(),
                target.binding(),
                target.identity(),
                target.modelSource(),
                target.model(),
                target.deformerId(),
                target.deformerSource());
    }

    static void delete(
            final VerifiedMemberResolver editorResolver,
            final VerifiedMemberResolver lifecycleResolver,
            final EditorCurrentGuard currentGuard,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding,
            final String identity,
            final Object modelSource,
            final Object model,
            final String deformerId,
            final Object deformerSource) {
        Objects.requireNonNull(editorResolver, "editorResolver");
        Objects.requireNonNull(deformerSource, "deformerSource");
        NativeDeformerLifecycleBridge.requireLifecycleAliases(
                lifecycleResolver, DeformerLifecycleVerificationManifest.ORIGINAL_SHAPE_ALIASES, UNSUPPORTED_MESSAGE);
        NativeDeformerLifecycleBridge.requireCoordinator(coordinator, binding, "Delete deformer original shape");

        final CoordinatorAuthoringWriter writer = new CoordinatorAuthoringWriter(coordinator, editorResolver, binding);
        EditorHostThread.dispatch(
                "Delete deformer original shape",
                () -> withCallSites(lifecycleResolver, sites -> {
                    currentGuard.requireCurrent(identity, model);
                    final Object helper = sites.helperInstance().readStatic();
                    final String subjectId = identity + ":deformer:" + deformerId;
                    writer.apply(EditorAuthoringWrite.of(
                                    "cubism.deformer.delete-original-shape", "Turboism: Delete Deformer Original Shape")
                            .subject(subjectId)
                            .refusalLabel("Deformer.deleteOriginalShape")
                            .admit((edit, label) -> {
                                sites.delete().invoke(helper, deformerSource, edit);
                                NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource);
                            })
                            .mutate(() -> NativeDeformerLifecycleBridge.refreshModel(editorResolver, modelSource))
                            .verifyApplied(() -> sites.find().invoke(helper, deformerSource) == null)
                            .refresh(NativeDeformerLifecycleBridge.LIFECYCLE_REFRESH)
                            .build());
                    return null;
                }));
    }

    private static boolean verifyPresent(
            final VerifiedMemberResolver editorResolver,
            final GeneratedDeformerOriginalShapeCallSites sites,
            final Object helper,
            final Object deformerInstance) {
        final Object source = NativeDeformerLifecycleBridge.readDeformerSource(editorResolver, deformerInstance);
        if (source == null) {
            return false;
        }
        return isAvailable(sites, sites.find().invoke(helper, source));
    }

    private static boolean isAvailable(final GeneratedDeformerOriginalShapeCallSites sites, final Object shape) {
        return shape != null && Boolean.TRUE.equals(sites.isAvailable().invoke(shape));
    }

    private static boolean verifyAutoRefresh(
            final GeneratedDeformerOriginalShapeCallSites sites,
            final Object helper,
            final Object deformerSource,
            final boolean expected) {
        final Object updated = sites.find().invoke(helper, deformerSource);
        return isAvailable(sites, updated)
                && Boolean.valueOf(expected).equals(sites.autoRefreshAvailable().invoke(updated));
    }

    private static Deformer.OriginalShape readSnapshot(
            final GeneratedDeformerOriginalShapeCallSites sites, final Object shape) {
        final List<Point2> positions = readPositions(sites.positions().invoke(shape));
        final Object rawTime = sites.lastUpdatedTime().invoke(shape);
        final Optional<Instant> lastUpdatedTime = rawTime instanceof ZonedDateTime zdt
                ? Optional.of(zdt.toInstant())
                : rawTime instanceof Instant instant ? Optional.of(instant) : Optional.empty();
        final boolean autoRefreshAvailable =
                Boolean.TRUE.equals(sites.autoRefreshAvailable().invoke(shape));
        final Deformer.OriginalShape.CreationMethod creationMethod =
                readCreationMethod(sites.creationMethod().invoke(shape));
        final boolean available = Boolean.TRUE.equals(sites.isAvailable().invoke(shape));

        if (sites.warpClass().isInstance(shape)) {
            final int col = requireInt(sites.warpCol().invoke(shape), "col");
            final int row = requireInt(sites.warpRow().invoke(shape), "row");
            return new Deformer.OriginalShape.Warp(
                    positions, lastUpdatedTime, autoRefreshAvailable, creationMethod, available, col, row);
        }
        if (sites.rotationClass().isInstance(shape)) {
            final float baseAngle = requireFloat(sites.rotationBaseAngle().invoke(shape), "baseAngle");
            final float globalAngle = requireFloat(sites.rotationGlobalAngle().invoke(shape), "globalAngle");
            final float globalScale = requireFloat(sites.rotationGlobalScale().invoke(shape), "globalScale");
            final float circleRadiusTimesScale =
                    requireFloat(sites.rotationCircleRadiusTimesScale().invoke(shape), "circleRadiusTimesScale");
            final float handleLength = requireFloat(sites.rotationHandleLength().invoke(shape), "handleLength");
            final boolean reflectX =
                    Boolean.TRUE.equals(sites.rotationReflectX().invoke(shape));
            final boolean reflectY =
                    Boolean.TRUE.equals(sites.rotationReflectY().invoke(shape));
            return new Deformer.OriginalShape.Rotation(
                    positions,
                    lastUpdatedTime,
                    autoRefreshAvailable,
                    creationMethod,
                    available,
                    baseAngle,
                    globalAngle,
                    globalScale,
                    circleRadiusTimesScale,
                    handleLength,
                    reflectX,
                    reflectY);
        }
        throw new IllegalStateException("Unsupported native deformer original shape type: "
                + shape.getClass().getName());
    }

    private static List<Point2> readPositions(final Object rawPositions) {
        if (rawPositions == null) {
            return List.of();
        }
        if (!(rawPositions instanceof float[] arr)) {
            throw new IllegalStateException("Unexpected deformer original shape positions type: "
                    + rawPositions.getClass().getName());
        }
        if ((arr.length & 1) != 0) {
            throw new IllegalStateException("Deformer original shape positions length must be even: " + arr.length);
        }
        if (arr.length == 0) {
            return List.of();
        }
        final List<Point2> points = new ArrayList<>(arr.length / 2);
        for (int i = 0; i < arr.length; i += 2) {
            points.add(new Point2(arr[i], arr[i + 1]));
        }
        return List.copyOf(points);
    }

    private static Deformer.OriginalShape.CreationMethod readCreationMethod(final Object rawMethod) {
        if (rawMethod instanceof Enum<?> hostEnum) {
            try {
                return Deformer.OriginalShape.CreationMethod.valueOf(hostEnum.name());
            } catch (IllegalArgumentException ex) {
                throw new IllegalStateException("Unknown native original shape CreationMethod: " + hostEnum.name(), ex);
            }
        }
        throw new IllegalStateException("Missing or invalid native original shape CreationMethod: " + rawMethod);
    }

    private static int requireInt(final Object raw, final String name) {
        if (raw instanceof Number n) {
            return n.intValue();
        }
        throw new IllegalStateException("Missing or invalid integer field " + name + ": " + raw);
    }

    private static float requireFloat(final Object raw, final String name) {
        if (raw instanceof Number n) {
            return n.floatValue();
        }
        throw new IllegalStateException("Missing or invalid float field " + name + ": " + raw);
    }
}
