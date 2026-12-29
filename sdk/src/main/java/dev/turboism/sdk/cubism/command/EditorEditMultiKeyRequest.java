package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Batch-edits opacity, draw order, multiply color, and/or screen color across selected keyforms of
 * the currently selected modeling objects without opening a dialog.
 *
 * <p>Supports all five native Cubism Multi-Key Edit target types: ArtMeshes, ArtPaths, Warp
 * Deformers, Rotation Deformers, and offscreen Parts (Cubism 5.3.00+ when {@code useOffscreen} is
 * enabled). Draw order applies to drawables and offscreen Parts and is ignored on deformers.</p>
 *
 * <p>When {@link #normalParameterKeys()} and {@link #blendShapeParameterKeys()} are both empty,
 * {@link #unfilteredKeyScope()} explicitly controls whether all keyforms or only the current
 * parameter keyform(s) are edited.</p>
 *
 * @param opacity optional opacity value ({@code [0.0, 1.0]} for {@link MultiKeyValueMode#ABSOLUTE},
 *     {@code [-1.0, 1.0]} delta for {@link MultiKeyValueMode#RELATIVE})
 * @param drawOrder optional draw-order value ({@code [0, 1000]} for
 *     {@link MultiKeyValueMode#ABSOLUTE}, {@code [-1000, 1000]} delta for
 *     {@link MultiKeyValueMode#RELATIVE})
 * @param opacityMode whether {@link #opacity()} is applied as an absolute value or relative delta
 * @param drawOrderMode whether {@link #drawOrder()} is applied as an absolute value or relative
 *     delta
 * @param multiplyColor optional RGB multiply color to apply across target keyforms
 * @param multiplyColorMode blend mode used when applying {@link #multiplyColor()}
 * @param screenColor optional RGB screen color to apply across target keyforms
 * @param screenColorMode blend mode used when applying {@link #screenColor()}
 * @param normalParameterKeys optional normal-parameter key-value filters selecting target
 *     {@code CFormGuid}s
 * @param blendShapeParameterKeys optional blendshape/morph-target parameter key-value filters
 *     selecting target {@code CFormGuid}s
 * @param unfilteredKeyScope explicit keyform scope used when both filter lists are empty
 */
@CubismEditor
public record EditorEditMultiKeyRequest(
        Optional<Float> opacity,
        Optional<Integer> drawOrder,
        MultiKeyValueMode opacityMode,
        MultiKeyValueMode drawOrderMode,
        Optional<MultiKeyColor> multiplyColor,
        MultiKeyColorBlendMode multiplyColorMode,
        Optional<MultiKeyColor> screenColor,
        MultiKeyColorBlendMode screenColorMode,
        List<ParameterKeySelection> normalParameterKeys,
        List<ParameterKeySelection> blendShapeParameterKeys,
        UnfilteredKeyScope unfilteredKeyScope)
        implements EditorParameterizedRequest {

    /**
     * Value application mode for numeric multi-key edits (opacity and draw order), mirroring native
     * Cubism Multi-Key Edit absolute vs relative controls.
     */
    @CubismEditor
    public enum MultiKeyValueMode {
        /** Overwrite the target keyform property with the specified absolute value. */
        ABSOLUTE,
        /** Add the specified delta to each target keyform's current value and clamp to valid bounds. */
        RELATIVE
    }

    /**
     * Color blend mode for multiply-color and screen-color multi-key edits, mirroring native Cubism
     * Multi-Key Edit color composition modes.
     */
    @CubismEditor
    public enum MultiKeyColorBlendMode {
        /** Replace the existing keyform color with the specified RGB value. */
        REPLACE,
        /** Multiply each RGB channel of the existing keyform color by the specified color. */
        MULTIPLY,
        /** Screen-blend each RGB channel ({@code cur + target - cur * target}) and clamp to {@code [0, 1]}. */
        SCREEN
    }

    /**
     * Explicit target-keyform behavior when neither normal nor blendshape parameter filters are
     * provided.
     */
    @CubismEditor
    public enum UnfilteredKeyScope {
        /** Apply edits to every keyform on each selected target object. */
        ALL_KEYFORMS,
        /** Apply edits only to the keyform(s) matching the model's current parameter values. */
        CURRENT_KEYFORM
    }

    /**
     * Normalized RGB color in {@code [0.0, 1.0]} for multi-key multiply/screen color edits.
     *
     * @param red red channel in {@code [0.0, 1.0]}
     * @param green green channel in {@code [0.0, 1.0]}
     * @param blue blue channel in {@code [0.0, 1.0]}
     */
    @CubismEditor
    public record MultiKeyColor(float red, float green, float blue) {
        /**
         * Validates that all RGB channels are finite and within {@code [0.0, 1.0]}.
         *
         * @param red red channel in {@code [0.0, 1.0]}
         * @param green green channel in {@code [0.0, 1.0]}
         * @param blue blue channel in {@code [0.0, 1.0]}
         */
        public MultiKeyColor {
            validateChannel("red", red);
            validateChannel("green", green);
            validateChannel("blue", blue);
        }

        private static void validateChannel(final String name, final float value) {
            if (!Float.isFinite(value) || value < 0.0f || value > 1.0f) {
                throw new IllegalArgumentException(name + " must be finite and within [0.0, 1.0]");
            }
        }
    }

    /**
     * Selects one or more key values on a single Cubism parameter for multi-key combination
     * matching.
     *
     * @param parameterId non-blank Cubism parameter identifier (for example {@code ParamAngleX})
     * @param keyValues non-empty list of finite parameter key values to select
     */
    @CubismEditor
    public record ParameterKeySelection(String parameterId, List<Float> keyValues) {
        /**
         * Validates the parameter identifier and creates an immutable copy of the key values.
         *
         * @param parameterId non-blank Cubism parameter identifier
         * @param keyValues non-empty list of finite parameter key values
         */
        public ParameterKeySelection {
            Objects.requireNonNull(parameterId, "parameterId");
            parameterId = parameterId.trim();
            if (parameterId.isEmpty()) {
                throw new IllegalArgumentException("parameterId must not be blank");
            }
            Objects.requireNonNull(keyValues, "keyValues");
            if (keyValues.isEmpty()) {
                throw new IllegalArgumentException("keyValues must not be empty");
            }
            for (Float value : keyValues) {
                if (value == null || !Float.isFinite(value)) {
                    throw new IllegalArgumentException("keyValues must contain only finite non-null floats");
                }
            }
            keyValues = List.copyOf(keyValues);
        }
    }

    /**
     * Validates that at least one property edit is present and all parameters, modes, colors, and
     * key filters are valid.
     *
     * @param opacity optional opacity value or relative delta
     * @param drawOrder optional draw-order value or relative delta
     * @param opacityMode opacity application mode
     * @param drawOrderMode draw-order application mode
     * @param multiplyColor optional multiply color
     * @param multiplyColorMode multiply color blend mode
     * @param screenColor optional screen color
     * @param screenColorMode screen color blend mode
     * @param normalParameterKeys optional normal-parameter key filters
     * @param blendShapeParameterKeys optional blendshape-parameter key filters
     * @param unfilteredKeyScope explicit scope when unfiltered
     */
    public EditorEditMultiKeyRequest {
        opacity = Objects.requireNonNull(opacity, "opacity");
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        opacityMode = Objects.requireNonNull(opacityMode, "opacityMode");
        drawOrderMode = Objects.requireNonNull(drawOrderMode, "drawOrderMode");
        multiplyColor = Objects.requireNonNull(multiplyColor, "multiplyColor");
        multiplyColorMode = Objects.requireNonNull(multiplyColorMode, "multiplyColorMode");
        screenColor = Objects.requireNonNull(screenColor, "screenColor");
        screenColorMode = Objects.requireNonNull(screenColorMode, "screenColorMode");
        normalParameterKeys = validateSelections("normalParameterKeys", normalParameterKeys);
        blendShapeParameterKeys = validateSelections("blendShapeParameterKeys", blendShapeParameterKeys);
        unfilteredKeyScope = Objects.requireNonNull(unfilteredKeyScope, "unfilteredKeyScope");

        if (opacity.isEmpty() && drawOrder.isEmpty() && multiplyColor.isEmpty() && screenColor.isEmpty()) {
            throw new IllegalArgumentException(
                    "at least one of opacity, drawOrder, multiplyColor, or screenColor must be present");
        }
        if (opacity.isPresent()) {
            final float value = opacity.get();
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("opacity must be finite");
            }
            if (opacityMode == MultiKeyValueMode.ABSOLUTE && (value < 0.0f || value > 1.0f)) {
                throw new IllegalArgumentException("opacity must be finite and within [0.0, 1.0]");
            }
            if (opacityMode == MultiKeyValueMode.RELATIVE && (value < -1.0f || value > 1.0f)) {
                throw new IllegalArgumentException("relative opacity delta must be within [-1.0, 1.0]");
            }
        }
        if (drawOrder.isPresent()) {
            final int value = drawOrder.get();
            if (drawOrderMode == MultiKeyValueMode.ABSOLUTE && (value < 0 || value > 1000)) {
                throw new IllegalArgumentException("drawOrder must be within [0, 1000]");
            }
            if (drawOrderMode == MultiKeyValueMode.RELATIVE && (value < -1000 || value > 1000)) {
                throw new IllegalArgumentException("relative drawOrder delta must be within [-1000, 1000]");
            }
        }
    }

    /**
     * Backward-compatible constructor applying absolute opacity and/or draw order across all
     * keyforms of the selected modeling objects.
     *
     * @param opacity optional opacity in {@code [0.0, 1.0]} to apply across keyforms
     * @param drawOrder optional draw order in {@code [0, 1000]} to apply across keyforms
     */
    public EditorEditMultiKeyRequest(final Optional<Float> opacity, final Optional<Integer> drawOrder) {
        this(
                opacity,
                drawOrder,
                MultiKeyValueMode.ABSOLUTE,
                MultiKeyValueMode.ABSOLUTE,
                Optional.empty(),
                MultiKeyColorBlendMode.REPLACE,
                Optional.empty(),
                MultiKeyColorBlendMode.REPLACE,
                List.of(),
                List.of(),
                UnfilteredKeyScope.ALL_KEYFORMS);
    }

    static List<ParameterKeySelection> validateSelections(
            final String fieldName, final List<ParameterKeySelection> selections) {
        Objects.requireNonNull(selections, fieldName);
        final Set<String> seen = new HashSet<>();
        for (ParameterKeySelection selection : selections) {
            if (selection == null) {
                throw new IllegalArgumentException(fieldName + " must not contain null entries");
            }
            if (!seen.add(selection.parameterId())) {
                throw new IllegalArgumentException(
                        fieldName + " must not contain duplicate parameterId: " + selection.parameterId());
            }
        }
        return List.copyOf(selections);
    }

    /**
     * @return the parameterized command this request drives: batch-edit multiple keyforms
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_MULTIKEY;
    }
}
