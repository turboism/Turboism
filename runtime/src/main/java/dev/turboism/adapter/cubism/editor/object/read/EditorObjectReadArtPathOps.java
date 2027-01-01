package dev.turboism.adapter.cubism.editor.object.read;

import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.ALPHA;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.BLUE;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.GREEN;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.RED;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.list;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.number;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.string;
import static dev.turboism.adapter.cubism.editor.object.read.EditorObjectReadProjectionOps.unavailable;

import dev.turboism.mapping.verification.selector.EditorArtPathBrushCatalogSelectorContract;
import dev.turboism.sdk.cubism.model.ArtPathBrushPreset;
import dev.turboism.sdk.cubism.model.ArtPathDefaultBrushSetting;
import dev.turboism.sdk.cubism.model.ArtPathLineAlignment;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickParam;
import dev.turboism.sdk.cubism.model.ArtPathLineInfoPickResult;
import dev.turboism.sdk.cubism.model.ArtPathPoint;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Point2;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** ArtPath form, brush catalog, default brush, and line-info pick read collaborator. */
public final class EditorObjectReadArtPathOps {

    private final EditorObjectReadSessionContext context;
    private final EditorObjectReadProjectionOps projectionOps;

    /**
     * Creates a new ArtPath read collaborator.
     *
     * @param context shared read session context
     * @param projectionOps shared projection helper
     */
    public EditorObjectReadArtPathOps(
            final EditorObjectReadSessionContext context, final EditorObjectReadProjectionOps projectionOps) {
        this.context = Objects.requireNonNull(context, "context");
        this.projectionOps = Objects.requireNonNull(projectionOps, "projectionOps");
    }

    /**
     * Resolves the active or default keyform of an ArtPath source.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return validated ArtPath form
     */
    public Object artPathForm(final Object model, final Object artPathSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object idObject = handles.parameterControllableSourceId().invoke(artPathSource);
        final Object instance = handles.modelGetObject().invoke(model, idObject);
        Object form = null;
        if (instance != null) {
            if (!handles.artPathClass().isInstance(instance)) {
                throw unavailable("Editor ArtPath instance type is invalid.");
            }
            form = handles.artPathCurrentKeyform().invoke(instance);
        }
        if (form == null) {
            form = handles.artPathSourceDefaultKeyForm().invoke(artPathSource);
        }
        if (form == null || !handles.artPathFormClass().isInstance(form)) {
            throw unavailable("Editor ArtPath form is unavailable.");
        }
        return form;
    }

    /**
     * Reads the brush preset GUID referenced by an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return brush GUID if present
     */
    public Optional<String> artPathBrushGuid(final Object artPathSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object guid = handles.artPathSourceBrushGuid().invoke(artPathSource);
        if (guid == null) {
            return Optional.empty();
        }
        final Object raw = handles.guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(value);
    }

    /**
     * Reads the curve algorithm type name of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return curve type name if present
     */
    public Optional<String> artPathCurveType(final Object artPathSource) {
        final Object algorithm = context.handles().artPathSourceLineAlgorithm().invoke(artPathSource);
        if (algorithm == null) {
            return Optional.empty();
        }
        final String name = algorithm instanceof Enum<?> enumValue ? enumValue.name() : algorithm.toString();
        return name == null || name.isBlank() ? Optional.empty() : Optional.of(name);
    }

    /**
     * Counts the control points on an ArtPath's active or default form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return control point count
     */
    public int artPathControlPointCount(final Object model, final Object artPathSource) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(handles.artPathFormPositions().invoke(form), "Editor ArtPath control points");
        for (Object point : points) {
            if (!handles.artPathPointClass().isInstance(point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
        }
        return points.size();
    }

    /**
     * Reads all control points of an ArtPath's active or default form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return immutable list of ArtPath control points
     */
    public List<ArtPathPoint> artPathControlPoints(final Object model, final Object artPathSource) {
        context.requireArtPathAuthoringAuthorized();
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object form = artPathForm(model, artPathSource);
        final List<?> points = list(handles.artPathFormPositions().invoke(form), "Editor ArtPath control points");
        final ArrayList<ArtPathPoint> result = new ArrayList<>(points.size());
        for (Object point : points) {
            if (!handles.artPathPointClass().isInstance(point)) {
                throw unavailable("Editor ArtPath control point type is invalid.");
            }
            final Object rawPointId = handles.artPathPointId().invoke(point);
            final Optional<String> pointId = (rawPointId instanceof String text && !text.isBlank())
                    ? Optional.of(text.trim())
                    : Optional.empty();
            final Object curvePos = handles.artPathPointCurvePosition().invoke(point);
            final Object vec = handles.splineCurvePointPoint().invoke(curvePos);
            final float x = number(handles.vectorX().invoke(vec), "ArtPath point x");
            final float y = number(handles.vectorY().invoke(vec), "ArtPath point y");
            final float width = number(handles.artPathPointWidth().invoke(point), "ArtPath point width");
            final float opacity = number(handles.artPathPointOpacity().invoke(point), "ArtPath point opacity");
            final Object nativeColor = handles.artPathPointColor().invoke(point);
            final Color color = new Color(
                    number(handles.floatColorRed().invoke(nativeColor), RED),
                    number(handles.floatColorGreen().invoke(nativeColor), GREEN),
                    number(handles.floatColorBlue().invoke(nativeColor), BLUE),
                    number(handles.floatColorAlpha().invoke(nativeColor), ALPHA));
            final boolean corner =
                    Boolean.TRUE.equals(handles.artPathPointCorner().invoke(point));
            result.add(new ArtPathPoint(pointId, new Point2(x, y), width, opacity, color, corner));
        }
        return List.copyOf(result);
    }

    /**
     * Reads the ArtPath brush preset catalog from the model source.
     *
     * @param modelSource host model source
     * @return immutable list of brush presets
     */
    public List<ArtPathBrushPreset> artPathBrushes(final Object modelSource) {
        context.requireArtPathBrushCatalogAuthorized();
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object setting = handles.modelSourceArtPathBrushesSetting().invoke(modelSource);
        if (setting == null) {
            return List.of();
        }
        if (!handles.artPathBrushSettingClass().isInstance(setting)) {
            throw unavailable("Editor ArtPath brush setting type is invalid.");
        }
        final Object rawBrushes = handles.artPathBrushSettingBrushes().invoke(setting);
        if (rawBrushes == null) {
            return List.of();
        }
        final List<?> brushes = list(rawBrushes, "Editor ArtPath brush catalog");
        final boolean detailsAuthorized = context.resolver()
                .authorizesFeature(
                        EditorArtPathBrushCatalogSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtPathBrushCatalogSelectorContract.CAPABILITY_ID,
                        EditorArtPathBrushCatalogSelectorContract.DETAIL_READ_ALIASES);
        final ArrayList<ArtPathBrushPreset> result = new ArrayList<>(brushes.size());
        for (final Object brush : brushes) {
            result.add(readArtPathBrushPreset(brush, detailsAuthorized));
        }
        return List.copyOf(result);
    }

    /**
     * Decodes a single host ArtPath brush entry into an SDK {@link ArtPathBrushPreset}.
     *
     * @param brush host brush object
     * @param detailsAuthorized whether detail fields are authorized
     * @return decoded brush preset
     */
    public ArtPathBrushPreset readArtPathBrushPreset(final Object brush, final boolean detailsAuthorized) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        if (!handles.artPathBrushClass().isInstance(brush)) {
            throw unavailable("Editor ArtPath brush entry type is invalid.");
        }
        final Object guidObj = handles.artPathBrushGuid().invoke(brush);
        if (guidObj == null) {
            throw unavailable("Editor ArtPath brush GUID is missing.");
        }
        final String guid = string(handles.guidValue().invoke(guidObj), "Editor ArtPath brush GUID");
        final Object rawIdObj = handles.artPathBrushId().invoke(brush);
        Optional<String> id = Optional.empty();
        if (rawIdObj != null) {
            final Object rawId = handles.idValue().invoke(rawIdObj);
            if (rawId instanceof String text && !text.isBlank()) {
                id = Optional.of(text.trim());
            }
        }
        final Object rawName = handles.artPathBrushName().invoke(brush);
        final String name = (rawName instanceof String text && !text.isBlank()) ? text : id.orElse(guid);
        final Object rawCurveType = handles.artPathBrushDrawingCurveType().invoke(brush);
        Optional<String> curveType = Optional.empty();
        if (rawCurveType != null) {
            final String curveName =
                    rawCurveType instanceof Enum<?> enumValue ? enumValue.name() : rawCurveType.toString();
            if (curveName != null && !curveName.isBlank()) {
                curveType = Optional.of(curveName);
            }
        }
        final float widthCoefficient =
                number(handles.artPathBrushWidthCoefficient().invoke(brush), "Editor ArtPath brush width coefficient");
        if (!detailsAuthorized) {
            return new ArtPathBrushPreset(guid, name, id, curveType, widthCoefficient);
        }
        final Optional<ArtPathBrushPreset.TextureUvData> textureUvData = readBrushTextureUvData(brush);
        final Optional<ArtPathBrushPreset.FixWidthData> fixWidthData = readBrushFixWidthData(brush);
        final Optional<ArtPathBrushPreset.TextureInput> textureInput = readBrushTextureInput(brush);
        final Optional<ArtPathBrushPreset.SpriteData> spriteData = readBrushSpriteData(brush);
        return new ArtPathBrushPreset(
                guid, name, id, curveType, widthCoefficient, textureUvData, fixWidthData, textureInput, spriteData);
    }

    private Optional<ArtPathBrushPreset.TextureUvData> readBrushTextureUvData(final Object brush) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object uv = handles.artPathBrushTextureUvData().invoke(brush);
        if (uv == null) {
            return Optional.empty();
        }
        if (!handles.artPathTextureUvDataClass().isInstance(uv)) {
            throw unavailable("Editor ArtPath brush TextureUvData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.TextureUvData(
                number(handles.artPathTextureUvDataUp().invoke(uv), "TextureUvData.up"),
                number(handles.artPathTextureUvDataUpInter().invoke(uv), "TextureUvData.upInter"),
                number(handles.artPathTextureUvDataCenter().invoke(uv), "TextureUvData.center"),
                number(handles.artPathTextureUvDataDownInter().invoke(uv), "TextureUvData.downInter"),
                number(handles.artPathTextureUvDataDown().invoke(uv), "TextureUvData.down"),
                number(handles.artPathTextureUvDataInStart().invoke(uv), "TextureUvData.inStart"),
                number(handles.artPathTextureUvDataRepeatStart().invoke(uv), "TextureUvData.repeatStart"),
                number(handles.artPathTextureUvDataRepeatEnd().invoke(uv), "TextureUvData.repeatEnd"),
                number(handles.artPathTextureUvDataOutEnd().invoke(uv), "TextureUvData.outEnd")));
    }

    private Optional<ArtPathBrushPreset.FixWidthData> readBrushFixWidthData(final Object brush) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object fixWidth = handles.artPathBrushFixWidthData().invoke(brush);
        if (fixWidth == null) {
            return Optional.empty();
        }
        if (!handles.artPathFixWidthDataClass().isInstance(fixWidth)) {
            throw unavailable("Editor ArtPath brush FixWidthData type is invalid.");
        }
        return Optional.of(new ArtPathBrushPreset.FixWidthData(
                number(handles.artPathFixWidthDataUpFixedWidth().invoke(fixWidth), "FixWidthData.upFixedWidth"),
                number(handles.artPathFixWidthDataDownFixedWidth().invoke(fixWidth), "FixWidthData.downFixedWidth")));
    }

    private Optional<ArtPathBrushPreset.TextureInput> readBrushTextureInput(final Object brush) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object currentInput = handles.artPathBrushCurrentTextureInput().invoke(brush);
        if (currentInput == null) {
            return Optional.empty();
        }
        if (handles.textureInputModelImageClass().isInstance(currentInput)) {
            final Object guidObj =
                    handles.textureInputModelImageModelImageGuid().invoke(currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(handles.guidValue().invoke(guidObj), "ModelImage GUID");
            return Optional.of(
                    new ArtPathBrushPreset.TextureInput(ArtPathBrushPreset.TextureInput.KIND_MODEL_IMAGE, guid));
        }
        if (handles.textureInputTextureAtlasRegionClass().isInstance(currentInput)) {
            final Object guidObj =
                    handles.textureInputTextureAtlasRegionTextureAtlasGuid().invoke(currentInput);
            if (guidObj == null) {
                return Optional.empty();
            }
            final String guid = string(handles.guidValue().invoke(guidObj), "TextureAtlas GUID");
            return Optional.of(new ArtPathBrushPreset.TextureInput(
                    ArtPathBrushPreset.TextureInput.KIND_TEXTURE_ATLAS_REGION, guid));
        }
        return Optional.empty();
    }

    /**
     * Reads optional sprite data from a host ArtPath brush entry.
     *
     * @param brush host brush object
     * @return sprite data if present
     */
    public Optional<ArtPathBrushPreset.SpriteData> readBrushSpriteData(final Object brush) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object spriteData = handles.artPathBrushSpriteData().invoke(brush);
        if (spriteData == null) {
            return Optional.empty();
        }
        if (!handles.artPathSpriteDataClass().isInstance(spriteData)) {
            throw unavailable("Editor ArtPath brush SpriteData type is invalid.");
        }
        final float density = number(handles.artPathSpriteDataDensity().invoke(spriteData), "SpriteData.density");
        final Object rawAtlasSize = handles.artPathSpriteDataAtlasSizeInfo().invoke(spriteData);
        final List<Integer> atlasSizeInfo;
        if (rawAtlasSize == null) {
            atlasSizeInfo = List.of();
        } else if (rawAtlasSize instanceof int[] sizes) {
            final ArrayList<Integer> copy = new ArrayList<>(sizes.length);
            for (final int v : sizes) {
                copy.add(Integer.valueOf(v));
            }
            atlasSizeInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasSizeInfo is invalid.");
        }
        final Object rawAtlasUv = handles.artPathSpriteDataAtlasUvInfo().invoke(spriteData);
        final List<Float> atlasUvInfo;
        if (rawAtlasUv == null) {
            atlasUvInfo = List.of();
        } else if (rawAtlasUv instanceof float[] uvs) {
            final ArrayList<Float> copy = new ArrayList<>(uvs.length);
            for (final float v : uvs) {
                copy.add(Float.valueOf(v));
            }
            atlasUvInfo = List.copyOf(copy);
        } else {
            throw unavailable("Editor ArtPath brush SpriteData atlasUvInfo is invalid.");
        }
        final float useTextureMagnification = number(
                handles.artPathSpriteDataUseTextureMagnification().invoke(spriteData),
                "SpriteData.useTextureMagnification");
        return Optional.of(
                new ArtPathBrushPreset.SpriteData(density, atlasSizeInfo, atlasUvInfo, useTextureMagnification));
    }

    /**
     * Reads the multiply color of an ArtPath form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return multiply color
     */
    public Color artPathMultiplyColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return projectionOps.readColor(
                context.handles().drawableFormMultiplyColor().invoke(form));
    }

    /**
     * Reads the screen color of an ArtPath form.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return screen color
     */
    public Color artPathScreenColor(final Object model, final Object artPathSource) {
        final Object form = artPathForm(model, artPathSource);
        return projectionOps.readColor(
                context.handles().drawableFormScreenColor().invoke(form));
    }

    /**
     * Reads the user data text of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return user data text, or empty string
     */
    public String artPathUserData(final Object artPathSource) {
        final Object value = context.handles().artPathSourceUserData().invoke(artPathSource);
        return value instanceof String text ? text : "";
    }

    /**
     * Reads whether an ArtPath source is closed.
     *
     * @param model live host model
     * @param artPathSource host ArtPath source
     * @return {@code true} if closed
     */
    public boolean artPathClosed(final Object model, final Object artPathSource) {
        context.requireArtPathAuthoringAuthorized();
        return Boolean.TRUE.equals(context.handles().artPathSourceClosed().invoke(artPathSource));
    }

    /**
     * Reads the curve subdivision count ({@code divNum}) of the given ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return curve subdivision count
     */
    public int artPathDivNum(final Object artPathSource) {
        context.requireArtPathAuthoringAuthorized();
        final Object raw = context.handles().artPathSourceDivNum().invoke(artPathSource);
        if (!(raw instanceof Number number)) {
            throw unavailable("Editor ArtPath divNum is invalid.");
        }
        return number.intValue();
    }

    /**
     * Reads the optional line alignment of an ArtPath source.
     *
     * @param artPathSource host ArtPath source
     * @return line alignment if present
     */
    public Optional<ArtPathLineAlignment> artPathLineAlignment(final Object artPathSource) {
        context.requireArtPathAuthoringAuthorized();
        final Object raw = context.handles().artPathSourceLineAlignment().invoke(artPathSource);
        if (raw == null) {
            return Optional.empty();
        }
        final String name = raw instanceof Enum<?> e ? e.name() : raw.toString();
        if (name == null || name.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(ArtPathLineAlignment.valueOf(name.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException exception) {
            throw unavailable("Unsupported Editor ArtPath LineAlignment: " + name);
        }
    }

    /**
     * Resolves an SDK {@link ArtPathLineAlignment} to the host enum constant.
     *
     * @param alignment SDK line alignment
     * @return host line alignment enum constant
     */
    public Object resolveNativeLineAlignment(final ArtPathLineAlignment alignment) {
        Objects.requireNonNull(alignment, "alignment");
        try {
            return context.handles().artPathLineAlignmentValueOf().invokeStatic(alignment.name());
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath lineAlignment: " + alignment.name());
        }
    }

    /**
     * Resolves the host default brush setting object.
     *
     * @return host default brush setting object
     */
    public Object resolveDefaultBrushSettingNative() {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object holder = handles.artPathDefaultBrushHolderInstance().readStatic();
        if (holder == null || !handles.artPathDefaultBrushHolderClass().isInstance(holder)) {
            throw unavailable("Editor ArtPath default brush holder is unavailable.");
        }
        final Object setting = handles.artPathDefaultBrushHolderSetting().invoke(holder);
        if (setting == null || !handles.artPathDefaultBrushSettingClass().isInstance(setting)) {
            throw unavailable("Editor ArtPath default brush setting is unavailable.");
        }
        return setting;
    }

    /**
     * Decodes a host default brush setting object into an SDK {@link ArtPathDefaultBrushSetting}.
     *
     * @param setting host default brush setting
     * @return decoded default brush setting
     */
    public ArtPathDefaultBrushSetting readDefaultBrushSettingNative(final Object setting) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final float width =
                number(handles.artPathDefaultBrushSettingWidth().invoke(setting), "ArtPathDefaultBrushSetting.width");
        final float opacity = number(
                handles.artPathDefaultBrushSettingOpacity().invoke(setting), "ArtPathDefaultBrushSetting.opacity");
        final Object nativeColor = handles.artPathDefaultBrushSettingColor().invoke(setting);
        if (nativeColor == null) {
            throw unavailable("Editor ArtPath default brush color is missing.");
        }
        final Color color = new Color(
                number(handles.colorRed().invoke(nativeColor), RED),
                number(handles.colorGreen().invoke(nativeColor), GREEN),
                number(handles.colorBlue().invoke(nativeColor), BLUE),
                number(handles.colorAlpha().invoke(nativeColor), ALPHA));
        final Object nativeGuid = handles.artPathDefaultBrushSettingBrushGuid().invoke(setting);
        final Optional<String> brushGuid;
        if (nativeGuid == null) {
            brushGuid = Optional.empty();
        } else {
            final Object rawGuid = handles.guidValue().invoke(nativeGuid);
            brushGuid =
                    (rawGuid instanceof String text && !text.isBlank()) ? Optional.of(text.trim()) : Optional.empty();
        }
        return new ArtPathDefaultBrushSetting(width, opacity, color, brushGuid);
    }

    /**
     * Reads the active host ArtPath default brush setting.
     *
     * @return default brush setting
     */
    public ArtPathDefaultBrushSetting artPathDefaultBrushSetting() {
        context.requireArtPathDefaultBrushReadAuthorized();
        return readDefaultBrushSettingNative(resolveDefaultBrushSettingNative());
    }

    /**
     * Picks ArtPath line width and center on an already-resolved ArtMesh source.
     *
     * @param artMeshSource resolved host ArtMesh source
     * @param startPoint stroke start point
     * @param endPoint stroke end point
     * @param param line info pick parameters
     * @return line info pick result
     */
    public ArtPathLineInfoPickResult pickArtPathLineInfoForSource(
            final Object artMeshSource,
            final Point2 startPoint,
            final Point2 endPoint,
            final ArtPathLineInfoPickParam param) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object app = handles.appControllerInstance().invokeStatic();
        final Object completePack =
                app == null ? null : handles.appControllerCompletePack().invoke(app);
        final Object viewContext = completePack == null
                ? null
                : handles.completePackCurrentViewContext().invoke(completePack);
        final Object actionPack =
                viewContext == null ? null : handles.viewContextLastActionPack().invoke(viewContext);
        if (actionPack == null || !handles.modelingActionPackClass().isInstance(actionPack)) {
            throw new IllegalStateException(
                    "Active Cubism modeling view context is unavailable for ArtPath line info picking.");
        }
        final Object handler = handles.artMeshSourceHandler().invoke(artMeshSource);
        if (handler == null || !handles.artMeshHandlerClass().isInstance(handler)) {
            throw unavailable("Editor ArtMesh handler is unavailable.");
        }
        final Object startVec =
                handles.newVectorCreate().construct(Float.valueOf(startPoint.x()), Float.valueOf(startPoint.y()));
        final Object endVec =
                handles.newVectorCreate().construct(Float.valueOf(endPoint.x()), Float.valueOf(endPoint.y()));
        final Object nativeParam = handles.newLineInfoPickParamCreate().construct();
        if (nativeParam == null || !handles.lineInfoPickParamClass().isInstance(nativeParam)) {
            throw unavailable("Editor LineInfoPickParam construction is invalid.");
        }
        handles.lineInfoPickParamSetColorDiffThreshold().invoke(nativeParam, Float.valueOf(param.colorDiffThreshold()));
        handles.lineInfoPickParamSetMaxLineWidth().invoke(nativeParam, Float.valueOf(param.maxLineWidth()));
        handles.lineInfoPickParamSetLineStep().invoke(nativeParam, Float.valueOf(param.lineStep()));
        handles.lineInfoPickParamSetAlphaThreshold().invoke(nativeParam, Float.valueOf(param.alphaThreshold()));
        handles.lineInfoPickParamSetSearchRange().invoke(nativeParam, Float.valueOf(param.searchRange()));
        handles.lineInfoPickParamSetIgnoreInvisiblePoint()
                .invoke(nativeParam, Boolean.valueOf(param.ignoreInvisiblePoint()));
        final Object rawWidth =
                handles.artMeshHandlerPickLineWidth().invoke(handler, actionPack, startVec, endVec, nativeParam);
        final Object rawCenter =
                handles.artMeshHandlerPickLineCenter().invoke(handler, actionPack, startVec, endVec, nativeParam);
        final Optional<Float> lineWidth;
        if (rawWidth instanceof Number w && Float.isFinite(w.floatValue())) {
            lineWidth = Optional.of(w.floatValue());
        } else {
            lineWidth = Optional.empty();
        }
        final Optional<Point2> lineCenter;
        if (rawCenter != null) {
            final float cx = number(handles.vectorX().invoke(rawCenter), "lineCenter.x");
            final float cy = number(handles.vectorY().invoke(rawCenter), "lineCenter.y");
            lineCenter = Optional.of(new Point2(cx, cy));
        } else {
            lineCenter = Optional.empty();
        }
        return new ArtPathLineInfoPickResult(lineWidth, lineCenter);
    }

    /**
     * Reads whether an ArtPath source inverts its clipping mask.
     *
     * @param artPathSource host ArtPath source
     * @return {@code true} if clipping mask is inverted
     */
    public boolean artPathInvertClippingMask(final Object artPathSource) {
        return projectionOps.sourceFlag(
                "cubism.editor-model.art-mesh-source.inverted-mask", artPathSource, "ArtPath inverted-mask state");
    }

    /**
     * Builds a native host ArtPath point object from an SDK {@link ArtPathPoint}.
     *
     * @param drawableGuid drawable GUID object
     * @param point SDK ArtPath point
     * @return constructed native point
     */
    public Object buildNativeArtPathPoint(final Object drawableGuid, final ArtPathPoint point) {
        final GeneratedEditorObjectReadSessionCallSites handles = context.handles();
        final Object nativePoint = handles.newArtPathPointCreate().construct(drawableGuid);
        final Object curvePos = handles.artPathPointCurvePosition().invoke(nativePoint);
        final Object vec = handles.newVectorCreate()
                .construct(
                        Float.valueOf(point.position().x()),
                        Float.valueOf(point.position().y()));
        handles.splineCurvePointSetPoint().invoke(curvePos, vec);
        handles.artPathPointSetWidth().invoke(nativePoint, Float.valueOf(point.width()));
        handles.artPathPointSetOpacity().invoke(nativePoint, Float.valueOf(point.opacity()));
        final Object color = handles.artPathPointColor().invoke(nativePoint);
        handles.floatColorSetRed().invoke(color, Float.valueOf(point.color().red()));
        handles.floatColorSetGreen().invoke(color, Float.valueOf(point.color().green()));
        handles.floatColorSetBlue().invoke(color, Float.valueOf(point.color().blue()));
        handles.floatColorSetAlpha().invoke(color, Float.valueOf(point.color().alpha()));
        handles.artPathPointSetCorner().invoke(nativePoint, Boolean.valueOf(point.corner()));
        return nativePoint;
    }

    /**
     * Resolves a curve type string to the host line algorithm enum constant.
     *
     * @param curveType curve type name
     * @return host line algorithm enum constant
     */
    public Object resolveNativeLineAlgorithm(final String curveType) {
        final String requested = curveType == null ? "" : curveType.trim();
        if (requested.isEmpty()) {
            throw new IllegalArgumentException("curveType must not be blank");
        }
        final String normalized = requested.toUpperCase(Locale.ROOT);
        try {
            return context.handles().artPathLineAlgorithmValueOf().invokeStatic(normalized);
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException("Unsupported ArtPath curveType: " + requested);
        }
    }
}
