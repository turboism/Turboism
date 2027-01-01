package dev.turboism.adapter.cubism.deformbrush;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.modeling.DeformBrushLifecycleEvent;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Runtime implementation of {@link DeformBrushService} backed by verified Cubism Editor
 * {@code AppSetting.INSTANCE.getTool()} brush-setting bindings.
 *
 * <p>All host class and member access goes strictly through prebound
 * {@link GeneratedDeformBrushCallSites} derived from {@link VerifiedMemberResolver}. Operations
 * are strictly on-demand and EDT-safe without background timers or polling loops.</p>
 */
public final class RuntimeDeformBrushService
        implements DeformBrushService, AutoCloseable, DeferredSemanticLifecycleScope.ConditionalVetoGuarded {

    /**
     * Optional semantic operation lifecycle runner used when invoked directly outside the Cubism
     * facade's deferred semantic scope.
     */
    @FunctionalInterface
    public interface SemanticLifecycleRunner {
        /**
         * Runs one admitted semantic operation and reports whether it succeeded.
         *
         * @param operation semantic operation identity
         * @param origin operation origin
         * @param subjectId optional subject identifier
         * @param admittedOutcome admitted write returning {@code true} on success
         * @return {@code true} when the operation succeeded
         */
        boolean run(
                CubismOperation operation,
                CubismOperationOrigin origin,
                Optional<String> subjectId,
                BooleanSupplier admittedOutcome);
    }

    /**
     * Execution strategy for running host brush reads and writes on the Swing EDT.
     */
    @FunctionalInterface
    interface EdtExecutor {
        <T> T run(Supplier<T> action);
    }

    private final GeneratedDeformBrushCallSites callSites;
    private final BrushHandles deformHandles;
    private final BrushHandles reshapeWarpHandles;
    private final BrushHandles expansionHandles;
    private final BrushHandles meshEditorHandles;
    private final EdtExecutor edtExecutor;
    private final DeformBrushLifecycleEvents lifecycleEvents;
    private final SemanticLifecycleRunner semanticLifecycle;
    private final DeformBrushCapabilities capabilities;

    /**
     * Creates a runtime deform-brush service bound to the given verified resolver.
     *
     * @param resolver verified resolver for the {@code deform-brush} slice, or {@code null} for
     *     fail-closed unavailable behavior
     */
    public RuntimeDeformBrushService(final VerifiedMemberResolver resolver) {
        this(resolver, DeformBrushLifecycleEvents.disabled(), null, RuntimeDeformBrushService::runOnEdt);
    }

    /**
     * Creates a runtime deform-brush service bound to the given verified resolver and lifecycle
     * event publisher.
     *
     * @param resolver verified resolver for the {@code deform-brush} slice, or {@code null} for
     *     fail-closed unavailable behavior
     * @param lifecycleEvents session-scoped lifecycle event publisher
     */
    public RuntimeDeformBrushService(
            final VerifiedMemberResolver resolver, final DeformBrushLifecycleEvents lifecycleEvents) {
        this(resolver, lifecycleEvents, null, RuntimeDeformBrushService::runOnEdt);
    }

    /**
     * Creates a runtime deform-brush service bound to the given verified resolver, lifecycle event
     * publisher, and optional semantic operation runner.
     *
     * @param resolver verified resolver for the {@code deform-brush} slice, or {@code null} for
     *     fail-closed unavailable behavior
     * @param lifecycleEvents session-scoped lifecycle event publisher
     * @param semanticLifecycle optional semantic operation runner for standalone calls
     */
    public RuntimeDeformBrushService(
            final VerifiedMemberResolver resolver,
            final DeformBrushLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle) {
        this(resolver, lifecycleEvents, semanticLifecycle, RuntimeDeformBrushService::runOnEdt);
    }

    RuntimeDeformBrushService(final VerifiedMemberResolver resolver, final EdtExecutor edtExecutor) {
        this(resolver, DeformBrushLifecycleEvents.disabled(), null, edtExecutor);
    }

    RuntimeDeformBrushService(
            final VerifiedMemberResolver resolver,
            final DeformBrushLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle,
            final EdtExecutor edtExecutor) {
        this.edtExecutor = Objects.requireNonNull(edtExecutor, "edtExecutor");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.semanticLifecycle = semanticLifecycle;
        this.callSites = resolver == null ? null : GeneratedDeformBrushCallSites.bind(resolver);
        if (this.callSites == null) {
            this.deformHandles = null;
            this.reshapeWarpHandles = null;
            this.expansionHandles = null;
            this.meshEditorHandles = null;
            this.capabilities = DeformBrushCapabilities.unavailable();
        } else {
            this.deformHandles = new BrushHandles(
                    callSites.toolSettingDeform(),
                    callSites.deformGetSize(),
                    callSites.deformSetSize(),
                    callSites.deformGetHardness(),
                    callSites.deformSetHardness(),
                    callSites.deformGetLevel(),
                    callSites.deformSetLevel(),
                    callSites.deformIsPressure(),
                    callSites.deformSetPressure(),
                    callSites.deformGetShape(),
                    callSites.deformSetShape(),
                    callSites.deformGetRotate(),
                    callSites.deformSetRotate());
            this.reshapeWarpHandles = new BrushHandles(
                    callSites.toolSettingReshapeWarp(),
                    callSites.reshapeWarpGetSize(),
                    callSites.reshapeWarpSetSize(),
                    callSites.reshapeWarpGetHardness(),
                    callSites.reshapeWarpSetHardness(),
                    callSites.reshapeWarpGetLevel(),
                    callSites.reshapeWarpSetLevel(),
                    callSites.reshapeWarpIsPressure(),
                    callSites.reshapeWarpSetPressure(),
                    callSites.reshapeWarpGetShape(),
                    callSites.reshapeWarpSetShape(),
                    callSites.reshapeWarpGetRotate(),
                    callSites.reshapeWarpSetRotate());
            this.expansionHandles = new BrushHandles(
                    callSites.toolSettingExpansion(),
                    callSites.expansionGetSize(),
                    callSites.expansionSetSize(),
                    callSites.defaultGetHardness(),
                    callSites.defaultSetHardness(),
                    callSites.expansionGetLevel(),
                    callSites.expansionSetLevel(),
                    callSites.defaultIsPressure(),
                    callSites.defaultSetPressure(),
                    callSites.defaultGetShape(),
                    callSites.defaultSetShape(),
                    callSites.defaultGetRotate(),
                    callSites.defaultSetRotate());
            this.meshEditorHandles = new BrushHandles(
                    callSites.toolSettingMeshEditor(),
                    callSites.meshEditorGetSize(),
                    callSites.meshEditorSetSize(),
                    callSites.meshEditorGetHardness(),
                    callSites.meshEditorSetHardness(),
                    callSites.meshEditorGetLevel(),
                    callSites.meshEditorSetLevel(),
                    callSites.defaultIsPressure(),
                    callSites.defaultSetPressure(),
                    callSites.meshEditorGetShape(),
                    callSites.meshEditorSetShape(),
                    callSites.meshEditorGetRotate(),
                    callSites.meshEditorSetRotate());
            this.capabilities = computeCapabilities(resolver.cubismVersion());
        }
    }

    @Override
    public boolean isAvailable() {
        return capabilities.available();
    }

    @Override
    public boolean isVetoGuarded() {
        return isAvailable();
    }

    @Override
    public DeformBrushCapabilities capabilities() {
        return capabilities;
    }

    @Override
    public DeformBrushSettingsSnapshot read(final DeformBrushKind kind) {
        Objects.requireNonNull(kind, "kind");
        requireKindSupported(kind);
        return edtExecutor.run(() -> readOnEdt(kind));
    }

    @Override
    public Map<DeformBrushKind, DeformBrushSettingsSnapshot> readAll() {
        if (!isAvailable()) {
            return Map.of();
        }
        return edtExecutor.run(() -> {
            final EnumMap<DeformBrushKind, DeformBrushSettingsSnapshot> result = new EnumMap<>(DeformBrushKind.class);
            for (final DeformBrushKind kind : DeformBrushKind.values()) {
                if (capabilities.supports(kind)) {
                    result.put(kind, readOnEdt(kind));
                }
            }
            return Collections.unmodifiableMap(result);
        });
    }

    @Override
    public DeformBrushSettingsSnapshot update(final DeformBrushKind kind, final DeformBrushSettingsUpdate update) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(update, "update");
        requireKindSupported(kind);
        requireShapeAndRotationSupported(update);
        return executeVetoGuardedWrite(
                DeformBrushLifecycleEvent.Operation.UPDATE_SETTINGS,
                kind,
                describeUpdate(update),
                () -> applyUpdate(kind, update));
    }

    @Override
    public DeformBrushSettingsSnapshot setShape(final DeformBrushKind kind, final DeformBrushShape shape) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(shape, "shape");
        requireKindSupported(kind);
        final DeformBrushSettingsUpdate update =
                DeformBrushSettingsUpdate.builder().shape(shape).build();
        requireShapeAndRotationSupported(update);
        return executeVetoGuardedWrite(
                DeformBrushLifecycleEvent.Operation.SET_SHAPE,
                kind,
                Optional.of("shape=" + shape.name()),
                () -> applyUpdate(kind, update));
    }

    @Override
    public DeformBrushSettingsSnapshot setRotationDegrees(final DeformBrushKind kind, final float rotationDegrees) {
        Objects.requireNonNull(kind, "kind");
        requireKindSupported(kind);
        final DeformBrushSettingsUpdate update = DeformBrushSettingsUpdate.builder()
                .rotationDegrees(rotationDegrees)
                .build();
        requireShapeAndRotationSupported(update);
        return executeVetoGuardedWrite(
                DeformBrushLifecycleEvent.Operation.SET_ROTATION,
                kind,
                Optional.of("rotationDegrees=" + rotationDegrees),
                () -> applyUpdate(kind, update));
    }

    private void requireShapeAndRotationSupported(final DeformBrushSettingsUpdate update) {
        if ((update.shape().isPresent() || update.rotationDegrees().isPresent())
                && !capabilities.shapeAndRotationSupported()) {
            throw new UnsupportedOperationException(
                    "Deform brush shape and rotation are not supported on this Cubism Editor version.");
        }
    }

    private DeformBrushSettingsSnapshot applyUpdate(
            final DeformBrushKind kind, final DeformBrushSettingsUpdate update) {
        return edtExecutor.run(() -> {
            final BrushHandles handles = handlesFor(kind);
            final Object setting = resolveBrushSetting(kind, handles);
            if (update.size().isPresent()) {
                handles.setSize().invoke(setting, update.size().orElseThrow());
            }
            if (update.hardness().isPresent()) {
                handles.setHardness().invoke(setting, update.hardness().orElseThrow());
            }
            if (update.level().isPresent()) {
                handles.setLevel().invoke(setting, update.level().orElseThrow());
            }
            if (update.pressureAdjustsSize().isPresent()) {
                handles.setPressure()
                        .invoke(setting, update.pressureAdjustsSize().orElseThrow());
            }
            if (update.shape().isPresent()) {
                final Object nativeShape = toNativeShape(update.shape().orElseThrow());
                handles.setShape().invoke(setting, nativeShape);
            }
            if (update.rotationDegrees().isPresent()) {
                handles.setRotate().invoke(setting, update.rotationDegrees().orElseThrow());
            }
            return snapshotFromSetting(kind, setting, handles);
        });
    }

    private DeformBrushSettingsSnapshot executeVetoGuardedWrite(
            final DeformBrushLifecycleEvent.Operation operation,
            final DeformBrushKind kind,
            final Optional<String> detail,
            final Supplier<DeformBrushSettingsSnapshot> hostWrite) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            return hostWrite.get();
        }
        final Supplier<DeformBrushSettingsSnapshot> guardedAction = () -> {
            final Optional<String> vetoReason = lifecycleEvents.veto(operation, kind, detail);
            if (vetoReason.isPresent()) {
                throw new LifecycleOperationVetoedException("deformBrush." + operation.name(), vetoReason.get());
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        lifecycleEvents.before(operation, kind, detail);
                        boolean succeeded = false;
                        try {
                            final DeformBrushSettingsSnapshot result = lifecycleEvents.runWithinActiveScope(hostWrite);
                            succeeded = result != null;
                            if (succeeded) {
                                lifecycleEvents.on(operation, kind, detail);
                            }
                            return result;
                        } finally {
                            lifecycleEvents.after(operation, kind, detail, succeeded);
                        }
                    },
                    Objects::nonNull);
        };
        if (semanticLifecycle != null) {
            return DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> semanticLifecycle.run(
                            CubismOperation.UPDATE_DEFORM_BRUSH_SETTINGS,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.of(kind.name()),
                            admittedOutcome),
                    guardedAction);
        }
        return guardedAction.get();
    }

    private static Optional<String> describeUpdate(final DeformBrushSettingsUpdate update) {
        final StringBuilder sb = new StringBuilder();
        update.size().ifPresent(v -> appendField(sb, "size", v));
        update.hardness().ifPresent(v -> appendField(sb, "hardness", v));
        update.level().ifPresent(v -> appendField(sb, "level", v));
        update.pressureAdjustsSize().ifPresent(v -> appendField(sb, "pressureAdjustsSize", v));
        update.shape().ifPresent(v -> appendField(sb, "shape", v.name()));
        update.rotationDegrees().ifPresent(v -> appendField(sb, "rotationDegrees", v));
        return sb.isEmpty() ? Optional.empty() : Optional.of(sb.toString());
    }

    private static void appendField(final StringBuilder sb, final String key, final Object value) {
        if (!sb.isEmpty()) {
            sb.append(',');
        }
        sb.append(key).append('=').append(value);
    }

    @Override
    public void close() {
        if (callSites != null) {
            callSites.close();
        }
    }

    private DeformBrushCapabilities computeCapabilities(final String cubismVersion) {
        final boolean hasCore = callSites.appSettingInstance() != null
                && callSites.appSettingGetTool() != null
                && deformHandles.hasCore()
                && reshapeWarpHandles.hasCore();
        if (!hasCore) {
            return DeformBrushCapabilities.unavailable();
        }
        final boolean supportsShapeAndRotation = callSites.shapeTypeClass() != null
                && callSites.shapeTypeCircle() != null
                && callSites.shapeTypeSquare() != null
                && callSites.shapeTypeLine() != null
                && deformHandles.hasShapeAndRotation()
                && reshapeWarpHandles.hasShapeAndRotation();
        final boolean supportsExpansion = expansionHandles.hasCore();
        final boolean supportsMeshEditor = meshEditorHandles.hasCore();
        return new DeformBrushCapabilities(
                true, true, true, supportsExpansion, supportsShapeAndRotation, supportsMeshEditor, cubismVersion);
    }

    private BrushHandles handlesFor(final DeformBrushKind kind) {
        return switch (kind) {
            case DEFORM -> deformHandles;
            case RESHAPE_WARP_DEFORMER -> reshapeWarpHandles;
            case EXPANSION -> expansionHandles;
            case MESH_EDITOR_DEFORM -> meshEditorHandles;
        };
    }

    private VerifiedFieldHandle shapeHandleFor(final DeformBrushShape shape) {
        return switch (shape) {
            case CIRCLE -> callSites.shapeTypeCircle();
            case SQUARE -> callSites.shapeTypeSquare();
            case LINE -> callSites.shapeTypeLine();
        };
    }

    private void requireKindSupported(final DeformBrushKind kind) {
        if (!isAvailable()) {
            throw new IllegalStateException("DeformBrushService is unavailable on this host.");
        }
        if (!capabilities.supports(kind)) {
            throw new UnsupportedOperationException(
                    "Deform brush kind " + kind + " is not supported on this Cubism Editor version.");
        }
    }

    private DeformBrushSettingsSnapshot readOnEdt(final DeformBrushKind kind) {
        final BrushHandles handles = handlesFor(kind);
        final Object setting = resolveBrushSetting(kind, handles);
        return snapshotFromSetting(kind, setting, handles);
    }

    private Object resolveBrushSetting(final DeformBrushKind kind, final BrushHandles handles) {
        final Object appSetting = callSites.appSettingInstance().readStatic();
        if (appSetting == null) {
            throw new IllegalStateException("Host AppSetting.INSTANCE is null.");
        }
        final Object toolSetting = callSites.appSettingGetTool().invoke(appSetting);
        if (toolSetting == null) {
            throw new IllegalStateException("Host AppSetting.getTool() returned null.");
        }
        final Object brushSetting = handles.toolAccessor().invoke(toolSetting);
        if (brushSetting == null) {
            throw new IllegalStateException("Host brush setting for " + kind + " is null.");
        }
        return brushSetting;
    }

    private DeformBrushSettingsSnapshot snapshotFromSetting(
            final DeformBrushKind kind, final Object setting, final BrushHandles handles) {
        final float size = ((Number) handles.getSize().invoke(setting)).floatValue();
        final float hardness = ((Number) handles.getHardness().invoke(setting)).floatValue();
        final float level = ((Number) handles.getLevel().invoke(setting)).floatValue();
        final boolean pressure = Boolean.TRUE.equals(handles.isPressure().invoke(setting));
        Optional<DeformBrushShape> shape = Optional.empty();
        Optional<Float> rotationDegrees = Optional.empty();
        if (capabilities.shapeAndRotationSupported()) {
            final Object rawShape = handles.getShape().invoke(setting);
            shape = fromNativeShape(rawShape);
            final Object rawRotate = handles.getRotate().invoke(setting);
            if (rawRotate instanceof Number num) {
                rotationDegrees = Optional.of(num.floatValue());
            }
        }
        return new DeformBrushSettingsSnapshot(
                kind,
                size,
                hardness,
                level,
                pressure,
                shape,
                rotationDegrees,
                capabilities.shapeAndRotationSupported());
    }

    private Object toNativeShape(final DeformBrushShape shape) {
        final VerifiedFieldHandle handle = shapeHandleFor(shape);
        if (handle == null) {
            throw new IllegalStateException("Host BrushShapeType handle for " + shape + " is unavailable.");
        }
        final Object value = handle.readStatic();
        if (value == null) {
            throw new IllegalStateException("Host BrushShapeType constant for " + shape + " is null.");
        }
        return value;
    }

    private static Optional<DeformBrushShape> fromNativeShape(final Object rawShape) {
        if (rawShape == null) {
            return Optional.empty();
        }
        final String name = rawShape instanceof Enum<?> e ? e.name() : rawShape.toString();
        return switch (name) {
            case "CIRCLE" -> Optional.of(DeformBrushShape.CIRCLE);
            case "SQUARE" -> Optional.of(DeformBrushShape.SQUARE);
            case "LINE" -> Optional.of(DeformBrushShape.LINE);
            default -> Optional.empty();
        };
    }

    private static <T> T runOnEdt(final Supplier<T> action) {
        return EdtDispatch.call("deform brush operation", action::get);
    }

    private record BrushHandles(
            VerifiedMethodCallSite toolAccessor,
            VerifiedMethodCallSite getSize,
            VerifiedMethodCallSite setSize,
            VerifiedMethodCallSite getHardness,
            VerifiedMethodCallSite setHardness,
            VerifiedMethodCallSite getLevel,
            VerifiedMethodCallSite setLevel,
            VerifiedMethodCallSite isPressure,
            VerifiedMethodCallSite setPressure,
            VerifiedMethodCallSite getShape,
            VerifiedMethodCallSite setShape,
            VerifiedMethodCallSite getRotate,
            VerifiedMethodCallSite setRotate) {

        boolean hasCore() {
            return toolAccessor != null
                    && getSize != null
                    && setSize != null
                    && getHardness != null
                    && setHardness != null
                    && getLevel != null
                    && setLevel != null
                    && isPressure != null
                    && setPressure != null;
        }

        boolean hasShapeAndRotation() {
            return getShape != null && setShape != null && getRotate != null && setRotate != null;
        }
    }
}
