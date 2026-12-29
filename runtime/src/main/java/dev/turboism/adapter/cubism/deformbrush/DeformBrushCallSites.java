package dev.turboism.adapter.cubism.deformbrush;

import dev.turboism.mapping.verification.DeformBrushAliases;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushCapabilities;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushKind;
import dev.turboism.sdk.cubism.deformbrush.DeformBrushShape;

/**
 * Prebound host call sites, field handles, and class checks for {@link RuntimeDeformBrushService}.
 */
final class DeformBrushCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    final VerifiedFieldHandle appSettingInstance;
    final VerifiedMethodCallSite appSettingGetTool;
    final VerifiedClassCheck shapeTypeClass;
    final VerifiedFieldHandle shapeTypeCircle;
    final VerifiedFieldHandle shapeTypeSquare;
    final VerifiedFieldHandle shapeTypeLine;
    final BrushHandles deform;
    final BrushHandles reshapeWarp;
    final BrushHandles expansion;
    final BrushHandles meshEditor;
    final DeformBrushCapabilities capabilities;

    private DeformBrushCallSites(final VerifiedMemberResolver resolver, final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.appSettingInstance = bundle.bindStaticFieldOptional(DeformBrushAliases.APP_SETTING_INSTANCE);
        this.appSettingGetTool = bundle.bindOptional(DeformBrushAliases.APP_SETTING_GET_TOOL);
        this.shapeTypeClass = bundle.bindClassOptional(DeformBrushAliases.SHAPE_TYPE_CLASS);
        this.shapeTypeCircle = bundle.bindStaticFieldOptional(DeformBrushAliases.SHAPE_TYPE_CIRCLE);
        this.shapeTypeSquare = bundle.bindStaticFieldOptional(DeformBrushAliases.SHAPE_TYPE_SQUARE);
        this.shapeTypeLine = bundle.bindStaticFieldOptional(DeformBrushAliases.SHAPE_TYPE_LINE);

        final VerifiedMethodCallSite defaultGetHardness = bundle.bindOptional(DeformBrushAliases.DEFAULT_GET_HARDNESS);
        final VerifiedMethodCallSite defaultSetHardness = bundle.bindOptional(DeformBrushAliases.DEFAULT_SET_HARDNESS);
        final VerifiedMethodCallSite defaultIsPressure = bundle.bindOptional(DeformBrushAliases.DEFAULT_IS_PRESSURE);
        final VerifiedMethodCallSite defaultSetPressure = bundle.bindOptional(DeformBrushAliases.DEFAULT_SET_PRESSURE);
        final VerifiedMethodCallSite defaultGetShape = bundle.bindOptional(DeformBrushAliases.DEFAULT_GET_SHAPE);
        final VerifiedMethodCallSite defaultSetShape = bundle.bindOptional(DeformBrushAliases.DEFAULT_SET_SHAPE);
        final VerifiedMethodCallSite defaultGetRotate = bundle.bindOptional(DeformBrushAliases.DEFAULT_GET_ROTATE);
        final VerifiedMethodCallSite defaultSetRotate = bundle.bindOptional(DeformBrushAliases.DEFAULT_SET_ROTATE);

        this.deform = new BrushHandles(
                bundle.bindOptional(DeformBrushAliases.TOOL_SETTING_DEFORM),
                bundle.bindOptional(DeformBrushAliases.DEFORM_GET_SIZE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_SIZE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_GET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.DEFORM_GET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.DEFORM_IS_PRESSURE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_PRESSURE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_GET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_GET_ROTATE),
                bundle.bindOptional(DeformBrushAliases.DEFORM_SET_ROTATE));

        this.reshapeWarp = new BrushHandles(
                bundle.bindOptional(DeformBrushAliases.TOOL_SETTING_RESHAPE_WARP),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_GET_SIZE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_SIZE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_GET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_GET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_IS_PRESSURE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_PRESSURE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_GET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_GET_ROTATE),
                bundle.bindOptional(DeformBrushAliases.RESHAPE_WARP_SET_ROTATE));

        this.expansion = new BrushHandles(
                bundle.bindOptional(DeformBrushAliases.TOOL_SETTING_EXPANSION),
                bundle.bindOptional(DeformBrushAliases.EXPANSION_GET_SIZE),
                bundle.bindOptional(DeformBrushAliases.EXPANSION_SET_SIZE),
                defaultGetHardness,
                defaultSetHardness,
                bundle.bindOptional(DeformBrushAliases.EXPANSION_GET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.EXPANSION_SET_LEVEL),
                defaultIsPressure,
                defaultSetPressure,
                defaultGetShape,
                defaultSetShape,
                defaultGetRotate,
                defaultSetRotate);

        this.meshEditor = new BrushHandles(
                bundle.bindOptional(DeformBrushAliases.TOOL_SETTING_MESH_EDITOR),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_GET_SIZE),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_SET_SIZE),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_GET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_SET_HARDNESS),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_GET_LEVEL),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_SET_LEVEL),
                defaultIsPressure,
                defaultSetPressure,
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_GET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_SET_SHAPE),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_GET_ROTATE),
                bundle.bindOptional(DeformBrushAliases.MESH_EDITOR_SET_ROTATE));

        this.capabilities = computeCapabilities(resolver.cubismVersion());
    }

    static DeformBrushCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, bundle -> new DeformBrushCallSites(resolver, bundle));
    }

    BrushHandles handlesFor(final DeformBrushKind kind) {
        return switch (kind) {
            case DEFORM -> deform;
            case RESHAPE_WARP_DEFORMER -> reshapeWarp;
            case EXPANSION -> expansion;
            case MESH_EDITOR_DEFORM -> meshEditor;
        };
    }

    VerifiedFieldHandle shapeHandleFor(final DeformBrushShape shape) {
        return switch (shape) {
            case CIRCLE -> shapeTypeCircle;
            case SQUARE -> shapeTypeSquare;
            case LINE -> shapeTypeLine;
        };
    }

    private DeformBrushCapabilities computeCapabilities(final String cubismVersion) {
        final boolean hasCore =
                appSettingInstance != null && appSettingGetTool != null && deform.hasCore() && reshapeWarp.hasCore();
        if (!hasCore) {
            return DeformBrushCapabilities.unavailable();
        }
        final boolean supportsShapeAndRotation = shapeTypeClass != null
                && shapeTypeCircle != null
                && shapeTypeSquare != null
                && shapeTypeLine != null
                && deform.hasShapeAndRotation()
                && reshapeWarp.hasShapeAndRotation();
        final boolean supportsExpansion = expansion.hasCore();
        final boolean supportsMeshEditor = meshEditor.hasCore();
        return new DeformBrushCapabilities(
                true, true, true, supportsExpansion, supportsShapeAndRotation, supportsMeshEditor, cubismVersion);
    }

    @Override
    public void close() {
        bundle.close();
    }

    record BrushHandles(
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
