package dev.turboism.exportsettings.orchestration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Pure JSON sidecar inspection and validation helpers for staged protected-export artifacts
 * ({@code .model3.json} and {@code .motion3.json}).
 */
public final class ProtectedExportSidecarJson {

    private static final String FIELD_FILE_REFERENCES = "FileReferences";
    private static final String FIELD_CURVES = "Curves";
    private static final String FIELD_TARGET = "Target";
    private static final String FIELD_ID = "Id";
    private static final String TARGET_PARAMETER = "Parameter";
    private static final String TARGET_PART_OPACITY = "PartOpacity";

    private ProtectedExportSidecarJson() {}

    /**
     * Returns {@code true} when every {@code FileReferences} entry in {@code modelJson} resolves to
     * a path contained in {@code staged}.
     *
     * @param json shared JSON mapper
     * @param modelJson path to the staged {@code .model3.json}
     * @param staged normalized set of staged artifact paths
     * @return {@code true} if all referenced files exist within {@code staged}
     */
    public static boolean validateModelJsonReferences(
            final ObjectMapper json, final Path modelJson, final Set<Path> staged) {
        try {
            final JsonNode root = json.readTree(Files.readAllBytes(modelJson));
            final JsonNode references = root.get(FIELD_FILE_REFERENCES);
            if (references == null || !references.isObject()) {
                return false;
            }
            final Path parent = modelJson.getParent();
            final List<String> names = new ArrayList<>();
            references.fields().forEachRemaining(entry -> collectNames(entry.getValue(), names));
            for (String name : names) {
                final Path resolved = parent.resolve(name).toAbsolutePath().normalize();
                if (!staged.contains(resolved)) {
                    return false;
                }
            }
            return true;
        } catch (IOException | RuntimeException failure) {
            return false;
        }
    }

    /**
     * Collects parameter and part-opacity curve target IDs referenced by {@code motionPath}.
     *
     * @param json shared JSON mapper
     * @param motionPath path to a staged {@code .motion3.json}
     * @param outParamIds sink set for referenced parameter IDs
     * @param outPartIds sink set for referenced part IDs
     * @throws IOException if the motion JSON cannot be read
     */
    public static void collectMotionReferences(
            final ObjectMapper json, final Path motionPath, final Set<String> outParamIds, final Set<String> outPartIds)
            throws IOException {
        final JsonNode root = json.readTree(Files.readAllBytes(motionPath));
        final JsonNode curves = root.get(FIELD_CURVES);
        if (curves == null || !curves.isArray()) {
            return;
        }
        for (JsonNode curve : curves) {
            final String target = textOrNull(curve.get(FIELD_TARGET));
            final String id = textOrNull(curve.get(FIELD_ID));
            if (id == null || id.isBlank()) {
                continue;
            }
            if (TARGET_PARAMETER.equals(target)) {
                outParamIds.add(id);
            } else if (TARGET_PART_OPACITY.equals(target)) {
                outPartIds.add(id);
            }
        }
    }

    /**
     * Rewrites {@code PartOpacity} curve target IDs in {@code motionPath} using {@code remap}.
     *
     * @param json shared JSON mapper
     * @param motionPath path to a staged {@code .motion3.json}
     * @param remap original-to-obfuscated part ID mapping
     * @throws IOException if the motion JSON cannot be read or written
     */
    public static void rewriteMotionPartIds(
            final ObjectMapper json, final Path motionPath, final Map<String, String> remap) throws IOException {
        final JsonNode parsed = json.readTree(Files.readAllBytes(motionPath));
        if (!(parsed instanceof ObjectNode root)) {
            return;
        }
        final JsonNode curves = root.get(FIELD_CURVES);
        if (curves == null || !curves.isArray()) {
            return;
        }
        boolean modified = false;
        for (JsonNode curve : curves) {
            if (curve instanceof ObjectNode curveObj
                    && TARGET_PART_OPACITY.equals(textOrNull(curveObj.get(FIELD_TARGET)))) {
                final String current = textOrNull(curveObj.get(FIELD_ID));
                final String replacement = current == null ? null : remap.get(current);
                if (replacement != null) {
                    curveObj.put(FIELD_ID, replacement);
                    modified = true;
                }
            }
        }
        if (modified) {
            json.writerWithDefaultPrettyPrinter().writeValue(motionPath.toFile(), root);
        }
    }

    /**
     * Compares a JSON numeric node against {@code expected} after half-even rounding to three decimal
     * places, matching the host {@code physics3.json} serializer.
     *
     * @param node JSON node to inspect
     * @param expected expected float value
     * @return {@code true} if {@code node} is numeric and equals the rounded {@code expected} value
     */
    public static boolean floatEquals(final JsonNode node, final float expected) {
        if (node == null || !node.isNumber()) {
            return false;
        }
        final BigDecimal wanted = BigDecimal.valueOf((double) expected).setScale(3, RoundingMode.HALF_EVEN);
        return wanted.compareTo(BigDecimal.valueOf(node.doubleValue())) == 0;
    }

    /**
     * Returns {@code true} when {@code node} is a JSON number equal to {@code expected}.
     *
     * @param node JSON node to inspect
     * @param expected expected integer value
     * @return {@code true} if {@code node} equals {@code expected}
     */
    public static boolean intEquals(final JsonNode node, final int expected) {
        return node != null && node.isNumber() && node.longValue() == expected;
    }

    /**
     * Returns the textual value of {@code node}, or {@code null} if {@code node} is null or non-textual.
     *
     * @param node JSON node to inspect
     * @return textual value or {@code null}
     */
    public static String textOf(final JsonNode node) {
        return node == null || !node.isTextual() ? null : node.asText();
    }

    /**
     * Returns the boolean value of {@code node}, or {@code null} if {@code node} is null or non-boolean.
     *
     * @param node JSON node to inspect
     * @return boolean value or {@code null}
     */
    public static Boolean boolOf(final JsonNode node) {
        return node == null || !node.isBoolean() ? null : node.asBoolean();
    }

    /**
     * Returns {@code true} when {@code node} ({@code {"X":x,"Y":y}}) matches an {@code "x,y"} token
     * after three-decimal half-even rounding.
     *
     * @param node JSON vector object node
     * @param token expected {@code "x,y"} token
     * @return {@code true} if both coordinates match
     */
    public static boolean vectorEquals(final JsonNode node, final String token) {
        if (node == null || token == null || "null".equals(token)) {
            return false;
        }
        final String[] parts = token.split(",", -1);
        if (parts.length != 2) {
            return false;
        }
        try {
            return floatEquals(node.get("X"), Float.parseFloat(parts[0]))
                    && floatEquals(node.get("Y"), Float.parseFloat(parts[1]));
        } catch (NumberFormatException malformed) {
            return false;
        }
    }

    /**
     * Returns {@code true} when {@code node} ({@code {"Minimum":..,"Default":..,"Maximum":..}})
     * matches the 3-element {@code window} array after three-decimal half-even rounding.
     *
     * @param node JSON normalization window object node
     * @param window expected {@code [min, default, max]} values
     * @return {@code true} if all three window fields match
     */
    public static boolean windowEquals(final JsonNode node, final float[] window) {
        return node != null
                && floatEquals(node.get("Minimum"), window[0])
                && floatEquals(node.get("Default"), window[1])
                && floatEquals(node.get("Maximum"), window[2]);
    }

    private static void collectNames(final JsonNode node, final List<String> names) {
        if (node == null) {
            return;
        }
        if (node.isTextual()) {
            names.add(node.asText());
            return;
        }
        if (node.isArray()) {
            node.forEach(child -> collectNames(child, names));
        }
    }

    private static String textOrNull(final JsonNode node) {
        return node != null && node.isTextual() ? node.asText() : null;
    }
}
