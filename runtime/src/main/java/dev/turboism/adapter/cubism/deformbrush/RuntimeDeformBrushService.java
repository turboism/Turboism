package dev.turboism.adapter.cubism.deformbrush;

import dev.turboism.mapping.verification.DeformBrushAliases;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushService;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsSnapshot;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushSettingsUpdate;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;
import dev.turboism.ui.host.EdtDispatch;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Runtime implementation of {@link DeformBrushService} backed by verified Cubism Editor
 * {@code AppSetting.INSTANCE.getTool()} brush-setting bindings.
 *
 * <p>All host class and member access goes strictly through prebound {@link DeformBrushCallSites}
 * derived from {@link VerifiedMemberResolver} and generated {@link DeformBrushAliases}. Operations
 * are strictly on-demand and EDT-safe without background timers or polling loops.</p>
 */
public final class RuntimeDeformBrushService implements DeformBrushService, AutoCloseable {

    /**
     * Execution strategy for running host brush reads and writes on the Swing EDT.
     */
    @FunctionalInterface
    interface EdtExecutor {
        <T> T run(Supplier<T> action);
    }

    private final DeformBrushCallSites callSites;
    private final EdtExecutor edtExecutor;
    private final DeformBrushCapabilities capabilities;

    /**
     * Creates a runtime deform-brush service bound to the given verified resolver.
     *
     * @param resolver verified resolver for the {@code deform-brush} slice, or {@code null} for
     *     fail-closed unavailable behavior
     */
    public RuntimeDeformBrushService(final VerifiedMemberResolver resolver) {
        this(resolver, RuntimeDeformBrushService::runOnEdt);
    }

    RuntimeDeformBrushService(final VerifiedMemberResolver resolver, final EdtExecutor edtExecutor) {
        this.edtExecutor = Objects.requireNonNull(edtExecutor, "edtExecutor");
        this.callSites = resolver == null ? null : DeformBrushCallSites.bind(resolver);
        this.capabilities =
                this.callSites == null ? DeformBrushCapabilities.unavailable() : this.callSites.capabilities;
    }

    @Override
    public boolean isAvailable() {
        return capabilities.available();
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
        if ((update.shape().isPresent() || update.rotationDegrees().isPresent())
                && !capabilities.shapeAndRotationSupported()) {
            throw new UnsupportedOperationException(
                    "Deform brush shape and rotation are not supported on this Cubism Editor version.");
        }
        return edtExecutor.run(() -> {
            final DeformBrushCallSites.BrushHandles handles = callSites.handlesFor(kind);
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

    @Override
    public DeformBrushSettingsSnapshot setShape(final DeformBrushKind kind, final DeformBrushShape shape) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(shape, "shape");
        return update(kind, DeformBrushSettingsUpdate.builder().shape(shape).build());
    }

    @Override
    public DeformBrushSettingsSnapshot setRotationDegrees(final DeformBrushKind kind, final float rotationDegrees) {
        Objects.requireNonNull(kind, "kind");
        return update(
                kind,
                DeformBrushSettingsUpdate.builder()
                        .rotationDegrees(rotationDegrees)
                        .build());
    }

    @Override
    public void close() {
        if (callSites != null) {
            callSites.close();
        }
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
        final DeformBrushCallSites.BrushHandles handles = callSites.handlesFor(kind);
        final Object setting = resolveBrushSetting(kind, handles);
        return snapshotFromSetting(kind, setting, handles);
    }

    private Object resolveBrushSetting(final DeformBrushKind kind, final DeformBrushCallSites.BrushHandles handles) {
        final Object appSetting = callSites.appSettingInstance.readStatic();
        if (appSetting == null) {
            throw new IllegalStateException("Host AppSetting.INSTANCE is null.");
        }
        final Object toolSetting = callSites.appSettingGetTool.invoke(appSetting);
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
            final DeformBrushKind kind, final Object setting, final DeformBrushCallSites.BrushHandles handles) {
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
        final VerifiedFieldHandle handle = callSites.shapeHandleFor(shape);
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
}
