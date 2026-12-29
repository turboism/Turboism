package dev.turboism.adapter.cubism.deformbrush;

import dev.turboism.mapping.verification.DeformBrushAliases;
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
 * <p>All host class and member access goes strictly through {@link VerifiedMemberResolver} and
 * generated {@link DeformBrushAliases}. Operations are strictly on-demand and EDT-safe without
 * background timers or polling loops.</p>
 */
public final class RuntimeDeformBrushService implements DeformBrushService {

    /**
     * Execution strategy for running host brush reads and writes on the Swing EDT.
     */
    @FunctionalInterface
    interface EdtExecutor {
        <T> T run(Supplier<T> action);
    }

    private final VerifiedMemberResolver resolver;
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
        this.resolver = resolver;
        this.edtExecutor = Objects.requireNonNull(edtExecutor, "edtExecutor");
        this.capabilities = computeCapabilities(resolver);
    }

    private static DeformBrushCapabilities computeCapabilities(final VerifiedMemberResolver resolver) {
        if (resolver == null) {
            return DeformBrushCapabilities.unavailable();
        }
        final boolean hasCore = resolver.hasAlias(DeformBrushAliases.APP_SETTING_INSTANCE)
                && resolver.hasAlias(DeformBrushAliases.APP_SETTING_GET_TOOL)
                && resolver.hasAlias(DeformBrushAliases.TOOL_SETTING_DEFORM)
                && resolver.hasAlias(DeformBrushAliases.TOOL_SETTING_RESHAPE_WARP)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_GET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_SET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.RESHAPE_WARP_GET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.RESHAPE_WARP_SET_SIZE);
        if (!hasCore) {
            return DeformBrushCapabilities.unavailable();
        }
        final boolean supportsShapeAndRotation = resolver.hasAlias(DeformBrushAliases.SHAPE_TYPE_CLASS)
                && resolver.hasAlias(DeformBrushAliases.SHAPE_TYPE_CIRCLE)
                && resolver.hasAlias(DeformBrushAliases.SHAPE_TYPE_SQUARE)
                && resolver.hasAlias(DeformBrushAliases.SHAPE_TYPE_LINE)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_GET_SHAPE)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_SET_SHAPE)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_GET_ROTATE)
                && resolver.hasAlias(DeformBrushAliases.DEFORM_SET_ROTATE);
        final boolean supportsExpansion = resolver.hasAlias(DeformBrushAliases.TOOL_SETTING_EXPANSION)
                && resolver.hasAlias(DeformBrushAliases.EXPANSION_GET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.EXPANSION_SET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.DEFAULT_GET_HARDNESS);
        final boolean supportsMeshEditor = resolver.hasAlias(DeformBrushAliases.TOOL_SETTING_MESH_EDITOR)
                && resolver.hasAlias(DeformBrushAliases.MESH_EDITOR_GET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.MESH_EDITOR_SET_SIZE)
                && resolver.hasAlias(DeformBrushAliases.DEFAULT_IS_PRESSURE);
        return new DeformBrushCapabilities(
                true,
                true,
                true,
                supportsExpansion,
                supportsShapeAndRotation,
                supportsMeshEditor,
                resolver.cubismVersion());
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
            final Object setting = resolveBrushSetting(kind);
            final BrushAliases aliases = aliasesFor(kind);
            if (update.size().isPresent()) {
                resolver.invoke(aliases.setSize, setting, update.size().orElseThrow());
            }
            if (update.hardness().isPresent()) {
                resolver.invoke(aliases.setHardness, setting, update.hardness().orElseThrow());
            }
            if (update.level().isPresent()) {
                resolver.invoke(aliases.setLevel, setting, update.level().orElseThrow());
            }
            if (update.pressureAdjustsSize().isPresent()) {
                resolver.invoke(
                        aliases.setPressure,
                        setting,
                        update.pressureAdjustsSize().orElseThrow());
            }
            if (update.shape().isPresent()) {
                final Object nativeShape = toNativeShape(update.shape().orElseThrow());
                resolver.invoke(aliases.setShape, setting, nativeShape);
            }
            if (update.rotationDegrees().isPresent()) {
                resolver.invoke(
                        aliases.setRotate, setting, update.rotationDegrees().orElseThrow());
            }
            return snapshotFromSetting(kind, setting, aliases);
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
        final Object setting = resolveBrushSetting(kind);
        return snapshotFromSetting(kind, setting, aliasesFor(kind));
    }

    private Object resolveBrushSetting(final DeformBrushKind kind) {
        final Object appSetting = resolver.readStaticField(DeformBrushAliases.APP_SETTING_INSTANCE);
        if (appSetting == null) {
            throw new IllegalStateException("Host AppSetting.INSTANCE is null.");
        }
        final Object toolSetting = resolver.invoke(DeformBrushAliases.APP_SETTING_GET_TOOL, appSetting);
        if (toolSetting == null) {
            throw new IllegalStateException("Host AppSetting.getTool() returned null.");
        }
        final Object brushSetting = resolver.invoke(aliasesFor(kind).toolAccessor, toolSetting);
        if (brushSetting == null) {
            throw new IllegalStateException("Host brush setting for " + kind + " is null.");
        }
        return brushSetting;
    }

    private DeformBrushSettingsSnapshot snapshotFromSetting(
            final DeformBrushKind kind, final Object setting, final BrushAliases aliases) {
        final float size = ((Number) resolver.invoke(aliases.getSize, setting)).floatValue();
        final float hardness = ((Number) resolver.invoke(aliases.getHardness, setting)).floatValue();
        final float level = ((Number) resolver.invoke(aliases.getLevel, setting)).floatValue();
        final boolean pressure = Boolean.TRUE.equals(resolver.invoke(aliases.isPressure, setting));
        Optional<DeformBrushShape> shape = Optional.empty();
        Optional<Float> rotationDegrees = Optional.empty();
        if (capabilities.shapeAndRotationSupported()) {
            final Object rawShape = resolver.invoke(aliases.getShape, setting);
            shape = fromNativeShape(rawShape);
            final Object rawRotate = resolver.invoke(aliases.getRotate, setting);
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
        final String alias =
                switch (shape) {
                    case CIRCLE -> DeformBrushAliases.SHAPE_TYPE_CIRCLE;
                    case SQUARE -> DeformBrushAliases.SHAPE_TYPE_SQUARE;
                    case LINE -> DeformBrushAliases.SHAPE_TYPE_LINE;
                };
        final Object value = resolver.readStaticField(alias);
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

    private static BrushAliases aliasesFor(final DeformBrushKind kind) {
        return switch (kind) {
            case DEFORM -> BrushAliases.DEFORM;
            case RESHAPE_WARP_DEFORMER -> BrushAliases.RESHAPE_WARP;
            case EXPANSION -> BrushAliases.EXPANSION;
            case MESH_EDITOR_DEFORM -> BrushAliases.MESH_EDITOR;
        };
    }

    private static <T> T runOnEdt(final Supplier<T> action) {
        return EdtDispatch.call("deform brush operation", action::get);
    }

    private record BrushAliases(
            String toolAccessor,
            String getSize,
            String setSize,
            String getHardness,
            String setHardness,
            String getLevel,
            String setLevel,
            String isPressure,
            String setPressure,
            String getShape,
            String setShape,
            String getRotate,
            String setRotate) {

        private static final BrushAliases DEFORM = new BrushAliases(
                DeformBrushAliases.TOOL_SETTING_DEFORM,
                DeformBrushAliases.DEFORM_GET_SIZE,
                DeformBrushAliases.DEFORM_SET_SIZE,
                DeformBrushAliases.DEFORM_GET_HARDNESS,
                DeformBrushAliases.DEFORM_SET_HARDNESS,
                DeformBrushAliases.DEFORM_GET_LEVEL,
                DeformBrushAliases.DEFORM_SET_LEVEL,
                DeformBrushAliases.DEFORM_IS_PRESSURE,
                DeformBrushAliases.DEFORM_SET_PRESSURE,
                DeformBrushAliases.DEFORM_GET_SHAPE,
                DeformBrushAliases.DEFORM_SET_SHAPE,
                DeformBrushAliases.DEFORM_GET_ROTATE,
                DeformBrushAliases.DEFORM_SET_ROTATE);

        private static final BrushAliases RESHAPE_WARP = new BrushAliases(
                DeformBrushAliases.TOOL_SETTING_RESHAPE_WARP,
                DeformBrushAliases.RESHAPE_WARP_GET_SIZE,
                DeformBrushAliases.RESHAPE_WARP_SET_SIZE,
                DeformBrushAliases.RESHAPE_WARP_GET_HARDNESS,
                DeformBrushAliases.RESHAPE_WARP_SET_HARDNESS,
                DeformBrushAliases.RESHAPE_WARP_GET_LEVEL,
                DeformBrushAliases.RESHAPE_WARP_SET_LEVEL,
                DeformBrushAliases.RESHAPE_WARP_IS_PRESSURE,
                DeformBrushAliases.RESHAPE_WARP_SET_PRESSURE,
                DeformBrushAliases.RESHAPE_WARP_GET_SHAPE,
                DeformBrushAliases.RESHAPE_WARP_SET_SHAPE,
                DeformBrushAliases.RESHAPE_WARP_GET_ROTATE,
                DeformBrushAliases.RESHAPE_WARP_SET_ROTATE);

        private static final BrushAliases EXPANSION = new BrushAliases(
                DeformBrushAliases.TOOL_SETTING_EXPANSION,
                DeformBrushAliases.EXPANSION_GET_SIZE,
                DeformBrushAliases.EXPANSION_SET_SIZE,
                DeformBrushAliases.DEFAULT_GET_HARDNESS,
                DeformBrushAliases.DEFAULT_SET_HARDNESS,
                DeformBrushAliases.EXPANSION_GET_LEVEL,
                DeformBrushAliases.EXPANSION_SET_LEVEL,
                DeformBrushAliases.DEFAULT_IS_PRESSURE,
                DeformBrushAliases.DEFAULT_SET_PRESSURE,
                DeformBrushAliases.DEFAULT_GET_SHAPE,
                DeformBrushAliases.DEFAULT_SET_SHAPE,
                DeformBrushAliases.DEFAULT_GET_ROTATE,
                DeformBrushAliases.DEFAULT_SET_ROTATE);

        private static final BrushAliases MESH_EDITOR = new BrushAliases(
                DeformBrushAliases.TOOL_SETTING_MESH_EDITOR,
                DeformBrushAliases.MESH_EDITOR_GET_SIZE,
                DeformBrushAliases.MESH_EDITOR_SET_SIZE,
                DeformBrushAliases.MESH_EDITOR_GET_HARDNESS,
                DeformBrushAliases.MESH_EDITOR_SET_HARDNESS,
                DeformBrushAliases.MESH_EDITOR_GET_LEVEL,
                DeformBrushAliases.MESH_EDITOR_SET_LEVEL,
                DeformBrushAliases.DEFAULT_IS_PRESSURE,
                DeformBrushAliases.DEFAULT_SET_PRESSURE,
                DeformBrushAliases.MESH_EDITOR_GET_SHAPE,
                DeformBrushAliases.MESH_EDITOR_SET_SHAPE,
                DeformBrushAliases.MESH_EDITOR_GET_ROTATE,
                DeformBrushAliases.MESH_EDITOR_SET_ROTATE);
    }
}
