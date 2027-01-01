package dev.turboism.exportsettings.watermark;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Package-private metadata and identifier obfuscator for staged protected-export artifacts.
 *
 * <p>Handles internal physics parameter obfuscation, safe part hierarchy flattening, part/glue/deformer
 * ID remapping, and sidecar JSON ({@code .model3.json}, {@code .cdi3.json}, {@code .pose3.json},
 * {@code .exp3.json}, {@code .physics3.json}) reference rewriting.</p>
 */
final class ProtectedExportMetadataObfuscator {

    private static final String PART_ID_PREFIX = "Part_";
    private static final String PARAM_ID_PREFIX = "P_";
    private static final String GLUE_ID_PREFIX = "Glue_";
    private static final String DEFORMER_ID_PREFIX = "Def_";
    private static final int INITIAL_HASH_LENGTH = 16;
    private static final int MAX_ID_LENGTH = Moc3Binary.MAX_ID_UTF8_BYTES;
    private static final String FIELD_FILE_REFERENCES = "FileReferences";
    private static final String FIELD_DISPLAY_INFO = "DisplayInfo";
    private static final String FIELD_TEXTURES = "Textures";
    private static final String FIELD_GROUPS = "Groups";
    private static final String FIELD_TARGET = "Target";
    private static final String FIELD_IDS = "Ids";
    private static final String FIELD_ID = "Id";
    private static final String FIELD_PARAMETERS = "Parameters";
    private static final String FIELD_PARAMETER_GROUPS = "ParameterGroups";
    private static final String FIELD_PARTS = "Parts";
    private static final String FIELD_PHYSICS_SETTINGS = "PhysicsSettings";
    private static final String FIELD_PHYSICS_SETTINGS_CAMEL = "physicsSettings";
    private static final String FIELD_INPUT = "Input";
    private static final String FIELD_OUTPUT = "Output";
    private static final String FIELD_SOURCE = "Source";
    private static final String FIELD_DESTINATION = "Destination";
    private static final String TARGET_PARAMETER = "Parameter";
    private static final String TARGET_PART = "Part";

    /** Standard host face-tracking and expression parameter prefixes never treated as internal physics outputs. */
    private static final List<String> STANDARD_EXTERNAL_PARAM_PREFIXES = List.of(
            "ParamAngle",
            "ParamEye",
            "ParamBrow",
            "ParamMouth",
            "ParamCheek",
            "ParamTere",
            "ParamBodyAngle",
            "ParamBreath",
            "ParamFace",
            "ParamArm",
            "ParamHand",
            "ParamLeg",
            "ParamShoulder",
            "ParamBase");

    private static final ObjectMapper JSON = RuntimeJson.standard();

    private ProtectedExportMetadataObfuscator() {}

    static int obfuscateInternalPhysicsParameters(
            final Moc3Binary moc,
            final Path physicsJsonPath,
            final String seed,
            final Set<String> pinnedParams,
            final Map<String, String> outRemap)
            throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(physicsJsonPath));
        if (!(parsed instanceof ObjectNode root)) {
            return 0;
        }
        final JsonNode settingsNode = root.has(FIELD_PHYSICS_SETTINGS)
                ? root.get(FIELD_PHYSICS_SETTINGS)
                : root.get(FIELD_PHYSICS_SETTINGS_CAMEL);
        if (!(settingsNode instanceof ArrayNode settings)) {
            return 0;
        }
        final Set<String> outputDestinationIds = new LinkedHashSet<>();
        for (JsonNode setting : settings) {
            final JsonNode outputs = setting.get(FIELD_OUTPUT);
            if (outputs != null && outputs.isArray()) {
                for (JsonNode output : outputs) {
                    final JsonNode destination = output.get(FIELD_DESTINATION);
                    if (destination != null && TARGET_PARAMETER.equals(textOrNull(destination.get(FIELD_TARGET)))) {
                        final String id = textOrNull(destination.get(FIELD_ID));
                        if (id != null && !id.isBlank()) {
                            outputDestinationIds.add(id);
                        }
                    }
                }
            }
        }
        if (outputDestinationIds.isEmpty()) {
            return 0;
        }

        final List<String> paramIds = moc.parameterIds();
        final Set<String> reserved = new LinkedHashSet<>(paramIds);
        int count = 0;
        for (int i = 0; i < paramIds.size(); i++) {
            final String id = paramIds.get(i);
            if (!outputDestinationIds.contains(id) || pinnedParams.contains(id) || isStandardExternalParam(id)) {
                continue;
            }
            final String token = allocateToken(seed, "param", id, PARAM_ID_PREFIX, reserved);
            moc.writeParameterId(i, token);
            outRemap.put(id, token);
            count++;
        }
        if (count == 0) {
            return 0;
        }

        // Synchronize rewritten internal parameter IDs inside physics3.json Source and Destination entries.
        for (JsonNode setting : settings) {
            rewritePhysicsParamRefs(setting.get(FIELD_INPUT), FIELD_SOURCE, outRemap);
            rewritePhysicsParamRefs(setting.get(FIELD_OUTPUT), FIELD_DESTINATION, outRemap);
        }
        JSON.writerWithDefaultPrettyPrinter().writeValue(physicsJsonPath.toFile(), root);
        return count;
    }

    private static void rewritePhysicsParamRefs(
            final JsonNode arrayNode, final String refField, final Map<String, String> remap) {
        if (arrayNode == null || !arrayNode.isArray()) {
            return;
        }
        for (JsonNode entry : arrayNode) {
            final JsonNode ref = entry.get(refField);
            if (ref instanceof ObjectNode refObj && TARGET_PARAMETER.equals(textOrNull(refObj.get(FIELD_TARGET)))) {
                final String current = textOrNull(refObj.get(FIELD_ID));
                final String replacement = current == null ? null : remap.get(current);
                if (replacement != null) {
                    refObj.put(FIELD_ID, replacement);
                }
            }
        }
    }

    private static boolean isStandardExternalParam(final String id) {
        for (String prefix : STANDARD_EXTERNAL_PARAM_PREFIXES) {
            if (id.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    static int flattenSafePartHierarchy(final Moc3Binary moc, final Set<String> excludedPartIds) {
        final int partCount = moc.partCount();
        if (partCount <= 1) {
            return 0;
        }
        final List<String> partIds = moc.partIds();
        final int[] partKfCounts = moc.readIntSection(Moc3Binary.SEC_PARTS_KEYFORM_COUNTS, partCount);
        final int[] isVisible = moc.readIntSection(Moc3Binary.SEC_PARTS_IS_VISIBLE, partCount);
        final int[] isEnabled = moc.readIntSection(Moc3Binary.SEC_PARTS_IS_ENABLED, partCount);
        final int[] parentParts = moc.readIntSection(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, partCount);

        final boolean[] inDrawOrderGroup = new boolean[partCount];
        final int dogoCount = moc.drawOrderGroupObjectCount();
        if (dogoCount > 0) {
            final int[] dogoTypes = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES, dogoCount);
            final int[] dogoIndices = moc.readIntSection(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES, dogoCount);
            for (int i = 0; i < dogoCount; i++) {
                if (dogoTypes[i] != Moc3Binary.DRAW_ORDER_OBJECT_TYPE_ART_MESH) {
                    final int idx = dogoIndices[i];
                    if (idx >= 0 && idx < partCount) {
                        inDrawOrderGroup[idx] = true;
                    }
                }
            }
        }

        final boolean[] safe = new boolean[partCount];
        for (int p = 0; p < partCount; p++) {
            safe[p] = !excludedPartIds.contains(partIds.get(p))
                    && isVisible[p] != 0
                    && isEnabled[p] != 0
                    && partKfCounts[p] <= 1
                    && !inDrawOrderGroup[p]
                    && !moc.partHasExtendedComposition(p);
        }
        // Any descendant of an unsafe part must stay attached to its hierarchy so toggles/offscreen state persist.
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int p = 0; p < partCount; p++) {
                if (!safe[p]) {
                    continue;
                }
                final int parent = parentParts[p];
                if (parent >= 0 && parent < partCount && !safe[parent]) {
                    safe[p] = false;
                    changed = true;
                }
            }
        }

        int anchorPart = -1;
        for (int p = 0; p < partCount; p++) {
            if (safe[p]) {
                anchorPart = p;
                break;
            }
        }
        if (anchorPart < 0) {
            return 0;
        }

        int flattened = 0;
        final int[] updatedParents = Arrays.copyOf(parentParts, partCount);
        for (int p = 0; p < partCount; p++) {
            if (safe[p] && updatedParents[p] != -1) {
                updatedParents[p] = -1;
                flattened++;
            }
        }
        moc.writeIntSection(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, updatedParents);

        final int meshCount = moc.artMeshCount();
        if (meshCount > 0) {
            final int[] meshParents = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, meshCount);
            boolean meshParentsModified = false;
            for (int m = 0; m < meshCount; m++) {
                final int parent = meshParents[m];
                if (parent >= 0 && parent < partCount && safe[parent] && parent != anchorPart) {
                    meshParents[m] = anchorPart;
                    meshParentsModified = true;
                    flattened++;
                }
            }
            if (meshParentsModified) {
                moc.writeIntSection(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, meshParents);
            }
        }
        return flattened;
    }

    static int obfuscatePartIds(
            final Moc3Binary moc,
            final String seed,
            final Set<String> preservePartIds,
            final Map<String, String> outRemap) {
        final List<String> partIds = moc.partIds();
        final Set<String> reserved = new LinkedHashSet<>(partIds);
        int obfuscated = 0;
        for (int p = 0; p < partIds.size(); p++) {
            final String id = partIds.get(p);
            if (preservePartIds.contains(id)) {
                continue;
            }
            final String token = allocateToken(seed, "part", id, PART_ID_PREFIX, reserved);
            moc.writePartId(p, token);
            outRemap.put(id, token);
            obfuscated++;
        }
        return obfuscated;
    }

    static int obfuscateGlueIds(final Moc3Binary moc, final String seed, final Set<String> outFinalGlueIds) {
        final List<String> glueIds = moc.glueIds();
        final Set<String> reserved = new LinkedHashSet<>(glueIds);
        int obfuscated = 0;
        for (int g = 0; g < glueIds.size(); g++) {
            final String token = allocateToken(seed, "glue", glueIds.get(g), GLUE_ID_PREFIX, reserved);
            moc.writeGlueId(g, token);
            outFinalGlueIds.add(token);
            obfuscated++;
        }
        return obfuscated;
    }

    static int obfuscateDeformerIds(final Moc3Binary moc, final String seed, final Set<String> outFinalDeformerIds) {
        final List<String> deformerIds = moc.deformerIds();
        final Set<String> reserved = new LinkedHashSet<>(deformerIds);
        int obfuscated = 0;
        for (int d = 0; d < deformerIds.size(); d++) {
            final String token = allocateToken(seed, "deformer", deformerIds.get(d), DEFORMER_ID_PREFIX, reserved);
            moc.writeDeformerId(d, token);
            outFinalDeformerIds.add(token);
            obfuscated++;
        }
        return obfuscated;
    }

    private static String allocateToken(
            final String seed,
            final String family,
            final String originalId,
            final String prefix,
            final Set<String> reserved) {
        final String hash = Sha256.hex((seed + ":" + family + ":" + originalId).getBytes(StandardCharsets.UTF_8));
        final int maxSuffix = Math.min(hash.length(), MAX_ID_LENGTH - prefix.length());
        for (int len = INITIAL_HASH_LENGTH; len <= maxSuffix; len++) {
            final String candidate = prefix + hash.substring(0, len);
            if (reserved.add(candidate)) {
                return candidate;
            }
        }
        throw new IllegalStateException("unable to allocate collision-free token for " + family);
    }

    static void collectModelJsonReferences(
            final ObjectNode root,
            final Path modelParent,
            final Path stagedRoot,
            final Set<String> outGroupParams,
            final Set<String> outGroupParts,
            final List<Path> outTextures) {
        final JsonNode refs = root.get(FIELD_FILE_REFERENCES);
        if (refs != null && refs.isObject()) {
            final JsonNode textures = refs.get(FIELD_TEXTURES);
            if (textures != null && textures.isArray()) {
                for (JsonNode entry : textures) {
                    if (entry.isTextual()) {
                        final Path resolved = modelParent
                                .resolve(entry.asText())
                                .toAbsolutePath()
                                .normalize();
                        if (resolved.startsWith(stagedRoot)) {
                            outTextures.add(resolved);
                        }
                    }
                }
            }
        }
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups != null && groups.isArray()) {
            for (JsonNode group : groups) {
                final String target = textOrNull(group.get(FIELD_TARGET));
                final JsonNode ids = group.get(FIELD_IDS);
                if (ids == null || !ids.isArray()) {
                    continue;
                }
                for (JsonNode id : ids) {
                    if (!id.isTextual()) {
                        continue;
                    }
                    if (TARGET_PARAMETER.equals(target)) {
                        outGroupParams.add(id.asText());
                    } else if (TARGET_PART.equals(target)) {
                        outGroupParts.add(id.asText());
                    }
                }
            }
        }
    }

    static boolean rewriteModelJsonGroupIds(
            final ObjectNode root, final String targetName, final Map<String, String> remap) {
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return false;
        }
        boolean modified = false;
        for (JsonNode group : groups) {
            if (!targetName.equals(textOrNull(group.get(FIELD_TARGET)))) {
                continue;
            }
            final JsonNode ids = group.get(FIELD_IDS);
            if (ids instanceof ArrayNode array) {
                for (int i = 0; i < array.size(); i++) {
                    final String current = textOrNull(array.get(i));
                    final String replacement = current == null ? null : remap.get(current);
                    if (replacement != null) {
                        array.set(i, replacement);
                        modified = true;
                    }
                }
            }
        }
        return modified;
    }

    static boolean removeModelJsonDisplayInfo(final ObjectNode root) {
        final JsonNode refs = root.get(FIELD_FILE_REFERENCES);
        if (refs instanceof ObjectNode refsObj && refsObj.has(FIELD_DISPLAY_INFO)) {
            refsObj.remove(FIELD_DISPLAY_INFO);
            return true;
        }
        return false;
    }

    static void filterCdiJsonExternalOnly(final Path cdiPath, final Set<String> obfuscatedOriginalParams)
            throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(cdiPath));
        if (!(parsed instanceof ObjectNode root)) {
            return;
        }
        final ArrayNode keptParams = JSON.createArrayNode();
        final JsonNode params = root.get(FIELD_PARAMETERS);
        if (params != null && params.isArray()) {
            for (JsonNode entry : params) {
                final String id = textOrNull(entry.get(FIELD_ID));
                if (id != null && !obfuscatedOriginalParams.contains(id)) {
                    keptParams.add(entry);
                }
            }
        }
        root.set(FIELD_PARAMETERS, keptParams);
        root.set(FIELD_PARAMETER_GROUPS, JSON.createArrayNode());
        root.set(FIELD_PARTS, JSON.createArrayNode());
        JSON.writerWithDefaultPrettyPrinter().writeValue(cdiPath.toFile(), root);
    }

    static void collectPosePartIds(final Path posePath, final Set<String> outPartIds) throws IOException {
        final JsonNode root = JSON.readTree(Files.readAllBytes(posePath));
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return;
        }
        for (JsonNode group : groups) {
            if (!group.isArray()) {
                continue;
            }
            for (JsonNode item : group) {
                final String id = textOrNull(item.get(FIELD_ID));
                if (id != null && !id.isBlank()) {
                    outPartIds.add(id);
                }
            }
        }
    }

    static void rewritePosePartIds(final Path posePath, final Map<String, String> remap) throws IOException {
        final JsonNode parsed = JSON.readTree(Files.readAllBytes(posePath));
        if (!(parsed instanceof ObjectNode root)) {
            return;
        }
        final JsonNode groups = root.get(FIELD_GROUPS);
        if (groups == null || !groups.isArray()) {
            return;
        }
        boolean modified = false;
        for (JsonNode group : groups) {
            if (!group.isArray()) {
                continue;
            }
            for (JsonNode item : group) {
                if (item instanceof ObjectNode itemObj) {
                    final String current = textOrNull(itemObj.get(FIELD_ID));
                    final String replacement = current == null ? null : remap.get(current);
                    if (replacement != null) {
                        itemObj.put(FIELD_ID, replacement);
                        modified = true;
                    }
                }
            }
        }
        if (modified) {
            JSON.writerWithDefaultPrettyPrinter().writeValue(posePath.toFile(), root);
        }
    }

    static void collectExpressionParamIds(final Path expPath, final Set<String> outParamIds) throws IOException {
        final JsonNode root = JSON.readTree(Files.readAllBytes(expPath));
        final JsonNode params = root.get(FIELD_PARAMETERS);
        if (params == null || !params.isArray()) {
            return;
        }
        for (JsonNode entry : params) {
            final String id = textOrNull(entry.get(FIELD_ID));
            if (id != null && !id.isBlank()) {
                outParamIds.add(id);
            }
        }
    }

    private static String textOrNull(final JsonNode node) {
        return node != null && node.isTextual() ? node.asText() : null;
    }
}
