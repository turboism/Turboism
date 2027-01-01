package dev.turboism.adapter.cubism.core;

import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactBooleanArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactByteArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactFloatArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIndexArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactIntArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactKeyValues;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedFloatArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedIntArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNestedShortArrays;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactNonNegativeIntArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactObjectArray;
import static dev.turboism.adapter.cubism.core.composition.CoreArrayValidation.exactStringArray;

import dev.turboism.adapter.cubism.core.composition.CoreBlendModeDecoder;
import dev.turboism.adapter.cubism.core.composition.CoreOffscreenRenderingDefinition;
import dev.turboism.adapter.cubism.core.composition.CoreOffscreenRenderingReader;
import dev.turboism.adapter.cubism.core.composition.GeneratedCoreStructuralCallSites;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.CorePublicApiSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Profile-specific, prebound call sites for the public Core structural-read surface.
 *
 * <p>Every reflection member is resolved before this table is admitted. Projection copies only
 * scalars and adapter-owned lists; no Core object or Core-owned array crosses the table.</p>
 */
final class CoreStructuralProjector implements AutoCloseable {

    private final GeneratedCoreStructuralCallSites callSites;
    private final Set<String> profileAliases;

    private CoreStructuralProjector(
            final GeneratedCoreStructuralCallSites callSites, final Set<String> profileAliases) {
        this.callSites = Objects.requireNonNull(callSites, "callSites");
        this.profileAliases = Set.copyOf(Objects.requireNonNull(profileAliases, "profileAliases"));
    }

    static CoreStructuralProjector bind(final VerifiedMemberResolver resolver, final String artifactProfile) {
        Objects.requireNonNull(resolver, "resolver");
        Objects.requireNonNull(artifactProfile, "artifactProfile");

        final Set<String> aliases = CorePublicApiSelectorContract.structuralMethodAliasesFor(artifactProfile)
                .orElseThrow(() -> invalid("Core structural profile is outside the generated selector contract."));
        final GeneratedCoreStructuralCallSites bound = GeneratedCoreStructuralCallSites.bind(resolver);
        try {
            aliases.stream().sorted().forEach(alias -> requireBound(bound, alias));
            return new CoreStructuralProjector(bound, aliases);
        } catch (RuntimeException exception) {
            bound.close();
            throw exception;
        }
    }

    private static void requireBound(final GeneratedCoreStructuralCallSites callSites, final String alias) {
        switch (alias) {
            case CorePublicApiSelectorContract.CANVAS_GET_ORIGIN_IN_PIXELS -> callSites.canvasGetOriginInPixels();
            case CorePublicApiSelectorContract.CANVAS_GET_PIXELS_PER_UNIT -> callSites.canvasGetPixelsPerUnit();
            case CorePublicApiSelectorContract.CANVAS_GET_SIZE_IN_PIXELS -> callSites.canvasGetSizeInPixels();
            case CorePublicApiSelectorContract.DEFORMERS_COUNT -> callSites.deformersCount();
            case CorePublicApiSelectorContract.DEFORMERS_IDS -> callSites.deformersIds();
            case CorePublicApiSelectorContract.DEFORMERS_PARAMETERS -> callSites.deformersParameters();
            case CorePublicApiSelectorContract.DEFORMERS_PARAMETER_COUNTS -> callSites.deformersParameterCounts();
            case CorePublicApiSelectorContract.DEFORMERS_PARENT_DEFORMER_INDICES ->
                callSites.deformersParentDeformerIndices();
            case CorePublicApiSelectorContract.DRAWABLES_BLEND_MODES -> callSites.drawablesBlendModes();
            case CorePublicApiSelectorContract.DRAWABLES_CONSTANT_FLAGS -> callSites.drawablesConstantFlags();
            case CorePublicApiSelectorContract.DRAWABLES_COUNT -> callSites.drawablesCount();
            case CorePublicApiSelectorContract.DRAWABLES_DRAW_ORDERS -> callSites.drawablesDrawOrders();
            case CorePublicApiSelectorContract.DRAWABLES_DYNAMIC_FLAGS -> callSites.drawablesDynamicFlags();
            case CorePublicApiSelectorContract.DRAWABLES_IDS -> callSites.drawablesIds();
            case CorePublicApiSelectorContract.DRAWABLES_INDEX_COUNTS -> callSites.drawablesIndexCounts();
            case CorePublicApiSelectorContract.DRAWABLES_INDICES -> callSites.drawablesIndices();
            case CorePublicApiSelectorContract.DRAWABLES_MASKS -> callSites.drawablesMasks();
            case CorePublicApiSelectorContract.DRAWABLES_MASK_COUNTS -> callSites.drawablesMaskCounts();
            case CorePublicApiSelectorContract.DRAWABLES_MULTIPLY_COLORS -> callSites.drawablesMultiplyColors();
            case CorePublicApiSelectorContract.DRAWABLES_OPACITIES -> callSites.drawablesOpacities();
            case CorePublicApiSelectorContract.DRAWABLES_PARAMETERS -> callSites.drawablesParameters();
            case CorePublicApiSelectorContract.DRAWABLES_PARAMETER_COUNTS -> callSites.drawablesParameterCounts();
            case CorePublicApiSelectorContract.DRAWABLES_PARENT_DEFORMER_INDICES ->
                callSites.drawablesParentDeformerIndices();
            case CorePublicApiSelectorContract.DRAWABLES_PARENT_PART_INDICES -> callSites.drawablesParentPartIndices();
            case CorePublicApiSelectorContract.DRAWABLES_RENDER_ORDERS -> callSites.drawablesRenderOrders();
            case CorePublicApiSelectorContract.DRAWABLES_SCREEN_COLORS -> callSites.drawablesScreenColors();
            case CorePublicApiSelectorContract.DRAWABLES_TEXTURE_INDICES -> callSites.drawablesTextureIndices();
            case CorePublicApiSelectorContract.DRAWABLES_VERTEX_COUNTS -> callSites.drawablesVertexCounts();
            case CorePublicApiSelectorContract.DRAWABLES_VERTEX_POSITIONS -> callSites.drawablesVertexPositions();
            case CorePublicApiSelectorContract.DRAWABLES_VERTEX_UVS -> callSites.drawablesVertexUvs();
            case CorePublicApiSelectorContract.GLUES_COUNT -> callSites.gluesCount();
            case CorePublicApiSelectorContract.GLUES_DRAWABLES_A -> callSites.gluesDrawablesA();
            case CorePublicApiSelectorContract.GLUES_DRAWABLES_B -> callSites.gluesDrawablesB();
            case CorePublicApiSelectorContract.GLUES_IDS -> callSites.gluesIds();
            case CorePublicApiSelectorContract.GLUES_PARAMETERS -> callSites.gluesParameters();
            case CorePublicApiSelectorContract.GLUES_PARAMETER_COUNTS -> callSites.gluesParameterCounts();
            case CorePublicApiSelectorContract.MODEL_GET_CANVAS_INFO -> callSites.modelGetCanvasInfo();
            case CorePublicApiSelectorContract.MODEL_GET_DEFORMERS -> callSites.modelGetDeformers();
            case CorePublicApiSelectorContract.MODEL_GET_DRAWABLES -> callSites.modelGetDrawables();
            case CorePublicApiSelectorContract.MODEL_GET_GLUES -> callSites.modelGetGlues();
            case CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING -> callSites.modelGetOffscreenRendering();
            case CorePublicApiSelectorContract.MODEL_GET_PARAMETERS -> callSites.modelGetParameters();
            case CorePublicApiSelectorContract.MODEL_GET_PARTS -> callSites.modelGetParts();
            case CorePublicApiSelectorContract.MODEL_GET_RENDER_ORDERS -> callSites.modelGetRenderOrders();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_BLEND_MODES ->
                callSites.offscreenRenderingBlendModes();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_CONSTANT_FLAGS ->
                callSites.offscreenRenderingConstantFlags();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_COUNT -> callSites.offscreenRenderingCount();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MASKS -> callSites.offscreenRenderingMasks();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MASK_COUNTS ->
                callSites.offscreenRenderingMaskCounts();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_MULTIPLY_COLORS ->
                callSites.offscreenRenderingMultiplyColors();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_OPACITIES -> callSites.offscreenRenderingOpacities();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_OWNER_INDICES ->
                callSites.offscreenRenderingOwnerIndices();
            case CorePublicApiSelectorContract.OFFSCREEN_RENDERING_SCREEN_COLORS ->
                callSites.offscreenRenderingScreenColors();
            case CorePublicApiSelectorContract.PARAMETERS_GET_COUNT -> callSites.parametersGetCount();
            case CorePublicApiSelectorContract.PARAMETERS_GET_DEFAULT_VALUES -> callSites.parametersGetDefaultValues();
            case CorePublicApiSelectorContract.PARAMETERS_GET_IDS -> callSites.parametersGetIds();
            case CorePublicApiSelectorContract.PARAMETERS_GET_KEY_COUNTS -> callSites.parametersGetKeyCounts();
            case CorePublicApiSelectorContract.PARAMETERS_GET_KEY_VALUES -> callSites.parametersGetKeyValues();
            case CorePublicApiSelectorContract.PARAMETERS_GET_MAXIMUM_VALUES -> callSites.parametersGetMaximumValues();
            case CorePublicApiSelectorContract.PARAMETERS_GET_MINIMUM_VALUES -> callSites.parametersGetMinimumValues();
            case CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS -> callSites.parametersGetRepeats();
            case CorePublicApiSelectorContract.PARAMETERS_GET_TYPES -> callSites.parametersGetTypes();
            case CorePublicApiSelectorContract.PARAMETERS_GET_VALUES -> callSites.parametersGetValues();
            case CorePublicApiSelectorContract.PARAMETER_TYPE_GET_NUMBER -> callSites.parameterTypeGetNumber();
            case CorePublicApiSelectorContract.PARTS_COUNT -> callSites.partsCount();
            case CorePublicApiSelectorContract.PARTS_IDS -> callSites.partsIds();
            case CorePublicApiSelectorContract.PARTS_OPACITIES -> callSites.partsOpacities();
            case CorePublicApiSelectorContract.PARTS_PARENT_PART_INDICES -> callSites.partsParentPartIndices();
            default -> throw invalid("Core structural call site is unavailable: " + alias);
        }
    }

    CoreStructuralSnapshot project(
            final Object rawModel,
            final long generation,
            final String modelIdentity,
            final String providerId,
            final String artifactProfile) {
        if (callSites.isClosed()) {
            throw invalid("Core structural call-site table is closed.");
        }
        final Object canvas = requireObject(
                callSites.modelGetCanvasInfo().invoke(rawModel), "Core canvas information is unavailable.");
        final Object parameters =
                requireObject(callSites.modelGetParameters().invoke(rawModel), "Core parameters are unavailable.");
        final Object parts = requireObject(callSites.modelGetParts().invoke(rawModel), "Core parts are unavailable.");
        final Object drawables =
                requireObject(callSites.modelGetDrawables().invoke(rawModel), "Core drawables are unavailable.");
        final Optional<VerifiedMethodCallSite> deformersSite = optionalCallSite(
                CorePublicApiSelectorContract.MODEL_GET_DEFORMERS,
                callSites.hasModelGetDeformers(),
                callSites::modelGetDeformers);
        final Optional<VerifiedMethodCallSite> gluesSite = optionalCallSite(
                CorePublicApiSelectorContract.MODEL_GET_GLUES, callSites.hasModelGetGlues(), callSites::modelGetGlues);
        if (deformersSite.isPresent() != gluesSite.isPresent()) {
            throw invalid("Core Deformer and Glue call sites are incomplete.");
        }

        try {
            final CoreCanvasSnapshot canvasSnapshot = readCanvas(canvas);
            final List<CoreParameterDefinition> parameterDefinitions = readParameters(parameters);
            final List<CorePartDefinition> partDefinitions = readParts(parts);
            final List<CoreDrawableDefinition> drawableDefinitions = readDrawables(rawModel, drawables);
            final List<CoreDeformerDefinition> deformerDefinitions = deformersSite.isPresent()
                    ? readDeformers(
                            requireObject(deformersSite.get().invoke(rawModel), "Core deformers are unavailable."))
                    : List.of();
            final List<CoreGlueDefinition> glueDefinitions = gluesSite.isPresent()
                    ? readGlues(requireObject(gluesSite.get().invoke(rawModel), "Core glues are unavailable."))
                    : List.of();
            final List<CoreOffscreenRenderingDefinition> offscreenDefinitions = CoreOffscreenRenderingReader.read(
                    callSites,
                    profileAliases.contains(CorePublicApiSelectorContract.MODEL_GET_OFFSCREEN_RENDERING),
                    rawModel);
            validateReferences(
                    parameterDefinitions.size(),
                    partDefinitions.size(),
                    drawableDefinitions,
                    deformerDefinitions,
                    glueDefinitions,
                    offscreenDefinitions);
            return new CoreStructuralSnapshot(
                    generation,
                    modelIdentity,
                    providerId,
                    artifactProfile,
                    canvasSnapshot,
                    parameterDefinitions,
                    partDefinitions,
                    drawableDefinitions,
                    deformerDefinitions,
                    glueDefinitions,
                    offscreenDefinitions);
        } catch (IllegalArgumentException exception) {
            throw invalid(exception.getMessage());
        }
    }

    private CoreCanvasSnapshot readCanvas(final Object canvas) {
        final float[] size = exactFloatArray(
                callSites.canvasGetSizeInPixels().invoke(canvas), 2, "Core canvas size has an invalid representation.");
        final float[] origin = exactFloatArray(
                callSites.canvasGetOriginInPixels().invoke(canvas),
                2,
                "Core canvas origin has an invalid representation.");
        final Object pixelsPerUnitValue = callSites.canvasGetPixelsPerUnit().invoke(canvas);
        if (!(pixelsPerUnitValue instanceof Float pixelsPerUnit) || !Float.isFinite(pixelsPerUnit)) {
            throw invalid("Core canvas scale has an invalid representation.");
        }
        return new CoreCanvasSnapshot(size[0], size[1], origin[0], origin[1], pixelsPerUnit);
    }

    CoreCanvasSnapshot projectCanvas(final Object rawModel) {
        try {
            return readCanvas(requireObject(
                    callSites.modelGetCanvasInfo().invoke(rawModel), "Core canvas information is unavailable."));
        } catch (IllegalArgumentException exception) {
            throw invalid(exception.getMessage());
        }
    }

    List<CoreParameterDefinition> projectParameters(final Object rawModel) {
        try {
            return readParameters(
                    requireObject(callSites.modelGetParameters().invoke(rawModel), "Core parameters are unavailable."));
        } catch (IllegalArgumentException exception) {
            throw invalid(exception.getMessage());
        }
    }

    List<CorePartDefinition> projectParts(final Object rawModel) {
        try {
            return readParts(requireObject(callSites.modelGetParts().invoke(rawModel), "Core parts are unavailable."));
        } catch (IllegalArgumentException exception) {
            throw invalid(exception.getMessage());
        }
    }

    private List<CoreParameterDefinition> readParameters(final Object parameters) {
        final Object countValue = callSites.parametersGetCount().invoke(parameters);
        if (!(countValue instanceof Integer count) || count < 0) {
            throw invalid("Core parameter count has an invalid representation.");
        }

        final String[] ids = exactStringArray(
                callSites.parametersGetIds().invoke(parameters),
                count,
                "Core parameter identifiers have an invalid representation.");
        final Object[] types = exactObjectArray(
                callSites.parametersGetTypes().invoke(parameters),
                count,
                "Core parameter types have an invalid representation.");
        final float[] minimumValues = exactFloatArray(
                callSites.parametersGetMinimumValues().invoke(parameters),
                count,
                "Core parameter minimum values have an invalid representation.");
        final float[] maximumValues = exactFloatArray(
                callSites.parametersGetMaximumValues().invoke(parameters),
                count,
                "Core parameter maximum values have an invalid representation.");
        final float[] defaultValues = exactFloatArray(
                callSites.parametersGetDefaultValues().invoke(parameters),
                count,
                "Core parameter default values have an invalid representation.");
        final float[] currentValues = exactFloatArray(
                callSites.parametersGetValues().invoke(parameters),
                count,
                "Core parameter current values have an invalid representation.");
        final int[] keyCounts = exactIntArray(
                callSites.parametersGetKeyCounts().invoke(parameters),
                count,
                "Core parameter key counts have an invalid representation.");
        final float[][] keyValues =
                exactKeyValues(callSites.parametersGetKeyValues().invoke(parameters), count, keyCounts);
        final boolean[] repeats = optionalCallSite(
                        CorePublicApiSelectorContract.PARAMETERS_GET_REPEATS,
                        callSites.hasParametersGetRepeats(),
                        callSites::parametersGetRepeats)
                .map(callSite -> exactBooleanArray(
                        callSite.invoke(parameters),
                        count,
                        "Core parameter repeat values have an invalid representation."))
                .orElse(null);

        final List<CoreParameterDefinition> definitions = new ArrayList<>(count);
        final HashSet<String> seenIds = new HashSet<>(count);
        final VerifiedMethodCallSite parameterTypeGetNumber = callSites.parameterTypeGetNumber();
        for (int index = 0; index < count; index++) {
            final String id = ids[index];
            if (id == null || id.isBlank()) {
                throw invalid("Core parameter identifier is unavailable.");
            }
            if (!seenIds.add(id)) {
                throw invalid("Core parameter identifiers are not unique.");
            }
            final Object type = requireObject(types[index], "Core parameter type is unavailable.");
            final Object typeNumberValue = parameterTypeGetNumber.invoke(type);
            if (!(typeNumberValue instanceof Integer typeNumber)) {
                throw invalid("Core parameter type has an invalid representation.");
            }
            final List<Float> copiedKeyValues = new ArrayList<>(keyValues[index].length);
            for (float keyValue : keyValues[index]) {
                copiedKeyValues.add(keyValue);
            }
            definitions.add(new CoreParameterDefinition(
                    id,
                    typeNumber,
                    minimumValues[index],
                    maximumValues[index],
                    defaultValues[index],
                    currentValues[index],
                    copiedKeyValues,
                    repeats == null ? Optional.empty() : Optional.of(repeats[index])));
        }
        return List.copyOf(definitions);
    }

    private List<CorePartDefinition> readParts(final Object parts) {
        final int count = count(parts, callSites.partsCount(), "Part");
        final String[] ids = exactStringArray(
                callSites.partsIds().invoke(parts), count, "Core Part identifiers have an invalid representation.");
        final float[] opacities = exactFloatArray(
                callSites.partsOpacities().invoke(parts), count, "Core Part opacities have an invalid representation.");
        final int[] parents = exactIndexArray(
                callSites.partsParentPartIndices().invoke(parts),
                count,
                "Core Part parent indices have an invalid representation.");
        final List<CorePartDefinition> values = new ArrayList<>(count);
        requireUniqueIds(ids, "Part");
        for (int index = 0; index < count; index++) {
            requireOptionalIndex(parents[index], count, "Core Part parent index is out of range.");
            values.add(new CorePartDefinition(ids[index], opacities[index], parents[index]));
        }
        return List.copyOf(values);
    }

    private List<CoreDrawableDefinition> readDrawables(final Object rawModel, final Object drawables) {
        final int count = count(drawables, callSites.drawablesCount(), "Drawable");
        final String[] ids = exactStringArray(
                callSites.drawablesIds().invoke(drawables),
                count,
                "Core Drawable identifiers have an invalid representation.");
        requireUniqueIds(ids, "Drawable");
        final byte[] constantFlags = exactByteArray(
                callSites.drawablesConstantFlags().invoke(drawables),
                count,
                "Core Drawable constant flags have an invalid representation.");
        final byte[] dynamicFlags = exactByteArray(
                callSites.drawablesDynamicFlags().invoke(drawables),
                count,
                "Core Drawable dynamic flags have an invalid representation.");
        final int[] textureIndices = exactNonNegativeIntArray(
                callSites.drawablesTextureIndices().invoke(drawables),
                count,
                "Core Drawable texture indices have an invalid representation.");
        final int[] drawOrders = exactIntArray(
                callSites.drawablesDrawOrders().invoke(drawables),
                count,
                "Core Drawable draw orders have an invalid representation.");
        final int[] renderOrders = optionalCallSite(
                        CorePublicApiSelectorContract.DRAWABLES_RENDER_ORDERS,
                        callSites.hasDrawablesRenderOrders(),
                        callSites::drawablesRenderOrders)
                .map(site -> exactIntArray(
                        site.invoke(drawables), count, "Core Drawable render orders have an invalid representation."))
                .orElseGet(() -> optionalCallSite(
                                CorePublicApiSelectorContract.MODEL_GET_RENDER_ORDERS,
                                callSites.hasModelGetRenderOrders(),
                                callSites::modelGetRenderOrders)
                        .map(site -> exactIntArray(
                                site.invoke(rawModel),
                                count,
                                "Core Drawable render orders have an invalid representation."))
                        .orElseThrow(() -> invalid("Core Drawable render orders are unavailable.")));
        final Optional<VerifiedMethodCallSite> blendModeCallSite = optionalCallSite(
                CorePublicApiSelectorContract.DRAWABLES_BLEND_MODES,
                callSites.hasDrawablesBlendModes(),
                callSites::drawablesBlendModes);
        final int[] blendModes = blendModeCallSite
                .map(site -> exactIntArray(
                        site.invoke(drawables), count, "Core Drawable blend modes have an invalid representation."))
                .orElseGet(() -> new int[count]);
        final float[] opacities = exactFloatArray(
                callSites.drawablesOpacities().invoke(drawables),
                count,
                "Core Drawable opacities have an invalid representation.");
        final int[] maskCounts = exactNonNegativeIntArray(
                callSites.drawablesMaskCounts().invoke(drawables),
                count,
                "Core Drawable mask counts have an invalid representation.");
        final int[][] masks = exactNestedIntArrays(
                callSites.drawablesMasks().invoke(drawables),
                count,
                maskCounts,
                "Core Drawable masks have an invalid representation.");
        final int[] vertexCounts = exactNonNegativeIntArray(
                callSites.drawablesVertexCounts().invoke(drawables),
                count,
                "Core Drawable vertex counts have an invalid representation.");
        final float[][] positions = exactNestedFloatArrays(
                callSites.drawablesVertexPositions().invoke(drawables),
                count,
                doubled(vertexCounts),
                "Core Drawable positions have an invalid representation.");
        final float[][] uvs = exactNestedFloatArrays(
                callSites.drawablesVertexUvs().invoke(drawables),
                count,
                doubled(vertexCounts),
                "Core Drawable UVs have an invalid representation.");
        final int[] indexCounts = exactNonNegativeIntArray(
                callSites.drawablesIndexCounts().invoke(drawables),
                count,
                "Core Drawable index counts have an invalid representation.");
        final short[][] indices = exactNestedShortArrays(
                callSites.drawablesIndices().invoke(drawables),
                count,
                indexCounts,
                "Core Drawable indices have an invalid representation.");
        final float[][] multiplyColors = exactNestedFloatArrays(
                callSites.drawablesMultiplyColors().invoke(drawables),
                count,
                filled(count, 4),
                "Core Drawable multiply colors have an invalid representation.");
        final float[][] screenColors = exactNestedFloatArrays(
                callSites.drawablesScreenColors().invoke(drawables),
                count,
                filled(count, 4),
                "Core Drawable screen colors have an invalid representation.");
        final int[] parentParts = exactIndexArray(
                callSites.drawablesParentPartIndices().invoke(drawables),
                count,
                "Core Drawable Part indices have an invalid representation.");
        final int[] parentDeformers = optionalCallSite(
                        CorePublicApiSelectorContract.DRAWABLES_PARENT_DEFORMER_INDICES,
                        callSites.hasDrawablesParentDeformerIndices(),
                        callSites::drawablesParentDeformerIndices)
                .map(site -> exactIndexArray(
                        site.invoke(drawables),
                        count,
                        "Core Drawable Deformer indices have an invalid representation."))
                .orElseGet(() -> filled(count, -1));
        final Optional<VerifiedMethodCallSite> parameterCountsSite = optionalCallSite(
                CorePublicApiSelectorContract.DRAWABLES_PARAMETER_COUNTS,
                callSites.hasDrawablesParameterCounts(),
                callSites::drawablesParameterCounts);
        final Optional<VerifiedMethodCallSite> parametersSite = optionalCallSite(
                CorePublicApiSelectorContract.DRAWABLES_PARAMETERS,
                callSites.hasDrawablesParameters(),
                callSites::drawablesParameters);
        final int[][] parameters;
        if (parameterCountsSite.isPresent() && parametersSite.isPresent()) {
            final int[] parameterCounts = exactNonNegativeIntArray(
                    parameterCountsSite.get().invoke(drawables),
                    count,
                    "Core Drawable parameter counts have an invalid representation.");
            parameters = exactNestedIntArrays(
                    parametersSite.get().invoke(drawables),
                    count,
                    parameterCounts,
                    "Core Drawable parameters have an invalid representation.");
        } else if (parameterCountsSite.isEmpty() && parametersSite.isEmpty()) {
            parameters = emptyNestedIntArrays(count);
        } else {
            throw invalid("Core Drawable parameter binding call sites are incomplete.");
        }
        final List<CoreDrawableDefinition> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            validateFlags(constantFlags[index], dynamicFlags[index]);
            final CoreBlendModeDecoder.DecodedBlendMode decoded = CoreBlendModeDecoder.decodeDrawable(
                    blendModes[index], constantFlags[index], blendModeCallSite.isPresent());
            values.add(new CoreDrawableDefinition(
                    ids[index],
                    constantFlags[index],
                    dynamicFlags[index],
                    decoded.blendMode(),
                    textureIndices[index],
                    drawOrders[index],
                    renderOrders[index],
                    opacities[index],
                    ints(masks[index]),
                    floats(positions[index]),
                    floats(uvs[index]),
                    shorts(indices[index]),
                    color(multiplyColors[index]),
                    color(screenColors[index]),
                    parentParts[index],
                    parentDeformers[index],
                    ints(parameters[index]),
                    decoded.colorComposition(),
                    decoded.alphaComposition()));
        }
        return List.copyOf(values);
    }

    private List<CoreDeformerDefinition> readDeformers(final Object deformers) {
        final int count = count(deformers, callSites.deformersCount(), "Deformer");
        final String[] ids = exactStringArray(
                callSites.deformersIds().invoke(deformers),
                count,
                "Core Deformer identifiers have an invalid representation.");
        requireUniqueIds(ids, "Deformer");
        final int[] parents = exactIndexArray(
                callSites.deformersParentDeformerIndices().invoke(deformers),
                count,
                "Core Deformer parent indices have an invalid representation.");
        final int[] parameterCounts = exactNonNegativeIntArray(
                callSites.deformersParameterCounts().invoke(deformers),
                count,
                "Core Deformer parameter counts have an invalid representation.");
        final int[][] parameters = exactNestedIntArrays(
                callSites.deformersParameters().invoke(deformers),
                count,
                parameterCounts,
                "Core Deformer parameters have an invalid representation.");
        final List<CoreDeformerDefinition> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            requireOptionalIndex(parents[index], count, "Core Deformer parent index is out of range.");
            values.add(new CoreDeformerDefinition(ids[index], parents[index], ints(parameters[index])));
        }
        return List.copyOf(values);
    }

    private List<CoreGlueDefinition> readGlues(final Object glues) {
        final int count = count(glues, callSites.gluesCount(), "Glue");
        final String[] ids = exactStringArray(
                callSites.gluesIds().invoke(glues), count, "Core Glue identifiers have an invalid representation.");
        requireUniqueIds(ids, "Glue");
        final int[] drawablesA = exactNonNegativeIntArray(
                callSites.gluesDrawablesA().invoke(glues),
                count,
                "Core Glue Drawable A indices have an invalid representation.");
        final int[] drawablesB = exactNonNegativeIntArray(
                callSites.gluesDrawablesB().invoke(glues),
                count,
                "Core Glue Drawable B indices have an invalid representation.");
        final int[] parameterCounts = exactNonNegativeIntArray(
                callSites.gluesParameterCounts().invoke(glues),
                count,
                "Core Glue parameter counts have an invalid representation.");
        final int[][] parameters = exactNestedIntArrays(
                callSites.gluesParameters().invoke(glues),
                count,
                parameterCounts,
                "Core Glue parameters have an invalid representation.");
        final List<CoreGlueDefinition> values = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            values.add(
                    new CoreGlueDefinition(ids[index], drawablesA[index], drawablesB[index], ints(parameters[index])));
        }
        return List.copyOf(values);
    }

    private static void validateReferences(
            final int parameterCount,
            final int partCount,
            final List<CoreDrawableDefinition> drawables,
            final List<CoreDeformerDefinition> deformers,
            final List<CoreGlueDefinition> glues,
            final List<CoreOffscreenRenderingDefinition> offscreenRenderings) {
        for (CoreDrawableDefinition drawable : drawables) {
            requireOptionalIndex(
                    drawable.parentPartIndex(), partCount, "Core Drawable parent Part index is out of range.");
            requireOptionalIndex(
                    drawable.parentDeformerIndex(),
                    deformers.size(),
                    "Core Drawable parent Deformer index is out of range.");
            drawable.masks()
                    .forEach(index ->
                            requireIndex(index, drawables.size(), "Core Drawable mask index is out of range."));
            drawable.parameters()
                    .forEach(index ->
                            requireIndex(index, parameterCount, "Core Drawable parameter index is out of range."));
            drawable.indices()
                    .forEach(index -> requireIndex(
                            index,
                            drawable.vertexPositions().size() / 2,
                            "Core Drawable vertex index is out of range."));
        }
        deformers.forEach(deformer -> deformer.parameters()
                .forEach(index ->
                        requireIndex(index, parameterCount, "Core Deformer parameter index is out of range.")));
        for (CoreGlueDefinition glue : glues) {
            requireIndex(glue.drawableA(), drawables.size(), "Core Glue Drawable A index is out of range.");
            requireIndex(glue.drawableB(), drawables.size(), "Core Glue Drawable B index is out of range.");
            glue.parameters()
                    .forEach(
                            index -> requireIndex(index, parameterCount, "Core Glue parameter index is out of range."));
        }
        CoreOffscreenRenderingReader.validateReferences(offscreenRenderings, partCount, drawables.size());
    }

    @Override
    public void close() {
        callSites.close();
    }

    /**
     * Returns whether {@code model} is a receiver the bound Core model call sites accept —
     * an instance of the verified {@code cubism.core.model.get-canvas-info} declaring class.
     * Used at borrowed-model publish time so a non-Core object is never admitted as the
     * active Core model.
     */
    boolean acceptsModel(final Object model) {
        if (callSites.isClosed()) {
            return false;
        }
        return callSites.modelGetCanvasInfo().acceptsReceiver(model);
    }

    Object readModelParameters(final Object rawModel) {
        requireOpen();
        return callSites.modelGetParameters().invoke(rawModel);
    }

    Object readParameterIds(final Object parameters) {
        requireOpen();
        return callSites.parametersGetIds().invoke(parameters);
    }

    Object readParameterValues(final Object parameters) {
        requireOpen();
        return callSites.parametersGetValues().invoke(parameters);
    }

    private void requireOpen() {
        if (callSites.isClosed()) {
            throw invalid("Core structural call-site table is closed.");
        }
    }

    private Optional<VerifiedMethodCallSite> optionalCallSite(
            final String alias,
            final boolean bound,
            final java.util.function.Supplier<VerifiedMethodCallSite> supplier) {
        if (!profileAliases.contains(alias) || !bound) {
            return Optional.empty();
        }
        return Optional.of(supplier.get());
    }

    private static Object requireObject(final Object value, final String message) {
        if (value == null) {
            throw invalid(message);
        }
        return value;
    }

    private int count(final Object owner, final VerifiedMethodCallSite countCallSite, final String family) {
        final Object value = countCallSite.invoke(owner);
        if (!(value instanceof Integer count) || count < 0)
            throw invalid("Core " + family + " count has an invalid representation.");
        return count;
    }

    private static void requireUniqueIds(final String[] ids, final String family) {
        final Set<String> seen = new HashSet<>();
        for (String id : ids)
            if (id == null || id.isBlank() || !seen.add(id))
                throw invalid("Core " + family + " identifiers are unavailable or not unique.");
    }

    private static void requireOptionalIndex(final int index, final int size, final String message) {
        if (index < -1 || index >= size) throw invalid(message);
    }

    private static void requireIndex(final int index, final int size, final String message) {
        if (index < 0 || index >= size) throw invalid(message);
    }

    private static int[] doubled(final int[] values) {
        final int[] result = new int[values.length];
        for (int index = 0; index < values.length; index++) result[index] = Math.multiplyExact(values[index], 2);
        return result;
    }

    private static int[] filled(final int count, final int value) {
        final int[] values = new int[count];
        java.util.Arrays.fill(values, value);
        return values;
    }

    private static int[][] emptyNestedIntArrays(final int count) {
        final int[][] values = new int[count][];
        for (int index = 0; index < count; index++) values[index] = new int[0];
        return values;
    }

    private static List<Integer> ints(final int[] values) {
        return java.util.Arrays.stream(values).boxed().toList();
    }

    private static List<Integer> shorts(final short[] values) {
        final List<Integer> copy = new ArrayList<>(values.length);
        for (short value : values) copy.add((int) value);
        return List.copyOf(copy);
    }

    private static List<Float> floats(final float[] values) {
        final List<Float> copy = new ArrayList<>(values.length);
        for (float value : values) copy.add(value);
        return List.copyOf(copy);
    }

    private static Color color(final float[] values) {
        return new Color(values[0], values[1], values[2], values[3]);
    }

    private static void validateFlags(final byte constantFlags, final byte dynamicFlags) {
        if ((Byte.toUnsignedInt(constantFlags) & ~0x0F) != 0) {
            throw invalid("Core Drawable constant flags contain unknown bits.");
        }
        if ((Byte.toUnsignedInt(dynamicFlags) & ~0x7F) != 0) {
            throw invalid("Core Drawable dynamic flags contain unknown bits.");
        }
        final int flags = Byte.toUnsignedInt(constantFlags);
        if ((flags & 0x03) == 0x03) {
            throw invalid("Core Drawable blend flags are contradictory.");
        }
    }

    private static CoreStructuralValidationException invalid(final String message) {
        return new CoreStructuralValidationException(message);
    }
}
