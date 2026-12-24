package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;

/**
 * One typed placement parameter an auto-mesh algorithm declares.
 *
 * <p>A descriptor is the whole contract between the plugin and the framework: the runtime renders
 * the control from it, validates user input against it, and stores preset values as canonical
 * text. The plugin therefore never parses unchecked text for its own parameters.</p>
 *
 * <p>Canonical text is the one form a value takes in {@link AlgorithmPreset} values and in {@link
 * AutoMeshRequest#parameterValues()}: a plain decimal integer, a plain decimal number with at most
 * the declared {@code decimals} fractional digits, {@code true} or {@code false}, an exact option
 * value, the text itself, or strict canonical JSON for an {@code ObjectParameter},
 * {@code ArrayParameter} or {@code MapParameter}. {@link #canonicalize(String)} both validates and
 * normalizes that form, so a successful call means the value is inside bounds and step-aligned.</p>
 *
 * <p>Values that cannot be described by a static descriptor — a parameter that depends on the
 * selected ArtMesh, for example — are deliberately out of scope: the framework validates every
 * declared parameter, and a descriptor it cannot validate would make the native selector
 * untrustworthy.</p>
 */
@CubismEditor
public sealed interface AlgorithmParameterDescriptor
        permits AlgorithmParameterDescriptor.IntParameter,
                AlgorithmParameterDescriptor.DoubleParameter,
                AlgorithmParameterDescriptor.BoolParameter,
                AlgorithmParameterDescriptor.EnumParameter,
                AlgorithmParameterDescriptor.TextParameter,
                AlgorithmParameterDescriptor.ObjectParameter,
                AlgorithmParameterDescriptor.ArrayParameter,
                AlgorithmParameterDescriptor.MapParameter {

    /** Most selectable options a {@link EnumParameter} may declare. */
    int MAX_OPTIONS = 128;

    /** Most fractional digits a {@link DoubleParameter} may declare. */
    int MAX_DECIMALS = 9;

    /** Deepest nested descriptor chain an algorithm may declare. */
    int MAX_NESTING_DEPTH = 8;

    /** Most fields an {@link ObjectParameter} may declare. */
    int MAX_OBJECT_FIELDS = 64;

    /** Most items an {@link ArrayParameter} or entries a {@link MapParameter} may hold. */
    int MAX_COLLECTION_ITEMS = 256;

    /** Longest accepted canonical JSON text for an object, array or map value. */
    int MAX_STRUCTURED_VALUE_LENGTH = 65536;

    /**
     * Stable key of this parameter inside its algorithm.
     *
     * @return the ID
     */
    String id();

    /**
     * User-visible label; the plugin localizes it and the runtime renders it verbatim.
     *
     * @return the label
     */
    String label();

    /**
     * Optional supporting text; an empty string means the parameter carries no description.
     *
     * @return the description
     */
    String description();

    /**
     * Returns the canonical text of the declared default value.
     *
     * @return the default value in canonical form
     */
    String canonicalDefaultValue();

    /**
     * Validates one value against this descriptor and returns its canonical text.
     *
     * @param value the value text supplied by a preset, a stored selection or a caller
     * @return the same value in canonical form
     * @throws IllegalArgumentException when the text is not this kind's grammar, is outside
     *     {@code [min, max]}, is not step-aligned, or names an unknown option
     * @throws NullPointerException when {@code value} is null
     */
    String canonicalize(String value);

    /**
     * Integer parameter rendered as a stepper or a slider over {@code [min, max]}.
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param min the min
     * @param max the max
     * @param step the step
     * @param defaultValue the default value
     */
    record IntParameter(String id, String label, String description, int min, int max, int step, int defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code IntParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param min the min
         * @param max the max
         * @param step the step
         * @param defaultValue the default value
         */
        public IntParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            if (min >= max) {
                throw new IllegalArgumentException("min must be less than max");
            }
            if (step <= 0) {
                throw new IllegalArgumentException("step must be positive");
            }
            if (defaultValue < min || defaultValue > max) {
                throw new IllegalArgumentException("defaultValue must be inside [min, max]");
            }
            if ((defaultValue - (long) min) % step != 0) {
                throw new IllegalArgumentException("defaultValue must align to step from min");
            }
        }

        @Override
        public String canonicalDefaultValue() {
            return Integer.toString(defaultValue);
        }

        @Override
        public String canonicalize(final String value) {
            final long parsed = AutoMeshContracts.requireInteger(value, "value");
            if (parsed < min || parsed > max) {
                throw new IllegalArgumentException("value is outside [" + min + ", " + max + "]");
            }
            if ((parsed - min) % step != 0) {
                throw new IllegalArgumentException("value must align to step " + step + " from min " + min);
            }
            return Long.toString(parsed);
        }
    }

    /**
     * Decimal parameter rendered as a numeric field over {@code [min, max]}.
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param min the min
     * @param max the max
     * @param step the step
     * @param decimals the decimals
     * @param defaultValue the default value
     */
    record DoubleParameter(
            String id,
            String label,
            String description,
            double min,
            double max,
            double step,
            int decimals,
            double defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code DoubleParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param min the min
         * @param max the max
         * @param step the step
         * @param decimals the decimals
         * @param defaultValue the default value
         */
        public DoubleParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            if (!Double.isFinite(min)
                    || !Double.isFinite(max)
                    || !Double.isFinite(step)
                    || !Double.isFinite(defaultValue)) {
                throw new IllegalArgumentException("min, max, step and defaultValue must be finite");
            }
            if (min >= max) {
                throw new IllegalArgumentException("min must be less than max");
            }
            if (step <= 0.0d) {
                throw new IllegalArgumentException("step must be positive");
            }
            if (decimals < 0 || decimals > MAX_DECIMALS) {
                throw new IllegalArgumentException("decimals must be between 0 and " + MAX_DECIMALS);
            }
            requireCanonical(min, max, step, decimals, canonicalText(defaultValue));
        }

        @Override
        public String canonicalDefaultValue() {
            return canonicalize(canonicalText(defaultValue));
        }

        @Override
        public String canonicalize(final String value) {
            return requireCanonical(min, max, step, decimals, value);
        }

        private static String requireCanonical(
                final double min, final double max, final double step, final int decimals, final String value) {
            final BigDecimal parsed = AutoMeshContracts.requireDecimal(value, "value");
            if (parsed.compareTo(plainText(min)) < 0 || parsed.compareTo(plainText(max)) > 0) {
                throw new IllegalArgumentException("value is outside [" + plainText(min) + ", " + plainText(max) + "]");
            }
            final BigDecimal canonical = parsed.stripTrailingZeros();
            if (canonical.scale() > decimals) {
                throw new IllegalArgumentException("value must have at most " + decimals + " decimals");
            }
            if (parsed.subtract(plainText(min)).remainder(plainText(step)).compareTo(BigDecimal.ZERO) != 0) {
                throw new IllegalArgumentException(
                        "value must align to step " + plainText(step) + " from min " + plainText(min));
            }
            return canonical.toPlainString();
        }

        private static BigDecimal plainText(final double value) {
            return BigDecimal.valueOf(value);
        }

        private static String canonicalText(final double value) {
            return plainText(value).toPlainString();
        }
    }

    /**
     * Boolean parameter rendered as a checkbox.
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param defaultValue the default value
     */
    record BoolParameter(String id, String label, String description, boolean defaultValue)
            implements AlgorithmParameterDescriptor {

        private static final String TRUE = "true";
        private static final String FALSE = "false";

        /**
         * Creates a new {@code BoolParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param defaultValue the default value
         */
        public BoolParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
        }

        @Override
        public String canonicalDefaultValue() {
            return Boolean.toString(defaultValue);
        }

        @Override
        public String canonicalize(final String value) {
            Objects.requireNonNull(value, "value");
            if (TRUE.equals(value) || FALSE.equals(value)) {
                return value;
            }
            throw new IllegalArgumentException("value must be " + TRUE + " or " + FALSE);
        }
    }

    /**
     * Single-select parameter rendered as a combo box over its declared options.
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param options the options
     * @param defaultOptionValue the default option value
     */
    record EnumParameter(String id, String label, String description, List<Option> options, String defaultOptionValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code EnumParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param options the options
         * @param defaultOptionValue the default option value
         */
        public EnumParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            options = List.copyOf(Objects.requireNonNull(options, "options"));
            if (options.isEmpty() || options.size() > MAX_OPTIONS) {
                throw new IllegalArgumentException("options must contain between 1 and " + MAX_OPTIONS + " entries");
            }
            final HashSet<String> values = new HashSet<>();
            for (final Option option : options) {
                Objects.requireNonNull(option, "option");
                if (!values.add(option.value())) {
                    throw new IllegalArgumentException("option values must be unique");
                }
            }
            if (!values.contains(defaultOptionValue)) {
                throw new IllegalArgumentException("defaultOptionValue must name one of the declared options");
            }
        }

        @Override
        public String canonicalDefaultValue() {
            return defaultOptionValue;
        }

        @Override
        public String canonicalize(final String value) {
            Objects.requireNonNull(value, "value");
            for (final Option option : options) {
                if (option.value().equals(value)) {
                    return value;
                }
            }
            throw new IllegalArgumentException("value must name one of the declared options");
        }

        /**
         * One selectable option of an {@link EnumParameter}.
         *
         * @param value the value
         * @param label the label
         */
        public record Option(String value, String label) {
            /**
             * Creates a new {@code Option} instance.
             *
             * @param value the value
             * @param label the label
             */
            public Option {
                value = AutoMeshContracts.requireText(value, "value", AutoMeshContracts.MAX_ID_LENGTH);
                label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            }
        }
    }

    /**
     * Free-text parameter rendered as a single-line field bounded by {@code maxLength}.
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param maxLength the max length
     * @param defaultValue the default value
     */
    record TextParameter(String id, String label, String description, int maxLength, String defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code TextParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param maxLength the max length
         * @param defaultValue the default value
         */
        public TextParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            if (maxLength < 1 || maxLength > AutoMeshContracts.MAX_TEXT_LENGTH) {
                throw new IllegalArgumentException(
                        "maxLength must be between 1 and " + AutoMeshContracts.MAX_TEXT_LENGTH);
            }
            defaultValue = Objects.requireNonNull(defaultValue, "defaultValue");
            if (defaultValue.length() > maxLength) {
                throw new IllegalArgumentException("defaultValue must contain at most maxLength characters");
            }
        }

        @Override
        public String canonicalDefaultValue() {
            return defaultValue;
        }

        @Override
        public String canonicalize(final String value) {
            Objects.requireNonNull(value, "value");
            if (value.length() > maxLength) {
                throw new IllegalArgumentException("value must contain at most " + maxLength + " characters");
            }
            return value;
        }
    }

    /**
     * A nested object rendered as a structured field group and stored as canonical JSON text.
     *
     * <p>Fields are validated recursively and written in declaration order. A value may omit
     * fields; omitted fields receive their canonical defaults. Unknown fields, duplicate keys and
     * {@code null} field values are rejected.</p>
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param fields the fields
     * @param defaultValue the default value
     */
    record ObjectParameter(
            String id, String label, String description, List<AlgorithmParameterDescriptor> fields, String defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code ObjectParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param fields the fields
         * @param defaultValue the default value
         */
        public ObjectParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            fields = List.copyOf(Objects.requireNonNull(fields, "fields"));
            AutoMeshNestedValues.requireObjectFields(fields);
            defaultValue = defaultValue == null
                    ? AutoMeshNestedValues.defaultObject(fields)
                    : AutoMeshNestedValues.canonicalObject(fields, defaultValue);
        }

        /**
         * Creates an object parameter whose default uses every field default.
         *
         * @param id parameter id
         * @param label user-visible label
         * @param description supporting text, or an empty string
         * @param fields declared nested fields
         */
        public ObjectParameter(
                final String id,
                final String label,
                final String description,
                final List<AlgorithmParameterDescriptor> fields) {
            this(id, label, description, fields, null);
        }

        @Override
        public String canonicalDefaultValue() {
            return defaultValue;
        }

        @Override
        public String canonicalize(final String value) {
            return AutoMeshNestedValues.canonicalObject(fields, value);
        }
    }

    /**
     * A bounded array rendered as canonical JSON text and stored as a native array list.
     *
     * <p>Every element is canonicalized by the declared element descriptor. Item count must stay
     * inside {@code [minItems, maxItems]}; the canonical root is always a JSON array.</p>
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param element the element
     * @param minItems the min items
     * @param maxItems the max items
     * @param defaultValue the default value
     */
    record ArrayParameter(
            String id,
            String label,
            String description,
            AlgorithmParameterDescriptor element,
            int minItems,
            int maxItems,
            String defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code ArrayParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param element the element
         * @param minItems the min items
         * @param maxItems the max items
         * @param defaultValue the default value
         */
        public ArrayParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            element = Objects.requireNonNull(element, "element");
            if (minItems < 0 || maxItems < minItems || maxItems > MAX_COLLECTION_ITEMS) {
                throw new IllegalArgumentException(
                        "item bounds must satisfy 0 <= minItems <= maxItems <= " + MAX_COLLECTION_ITEMS);
            }
            AutoMeshNestedValues.requireElementDepth(element, "array");
            if (defaultValue == null) {
                if (minItems > 0) {
                    throw new IllegalArgumentException("defaultValue must contain at least " + minItems + " items");
                }
                defaultValue = "[]";
            } else {
                defaultValue = AutoMeshNestedValues.canonicalArray(element, minItems, maxItems, defaultValue);
            }
        }

        /**
         * Creates an array parameter whose default is empty.
         *
         * @param id parameter id
         * @param label user-visible label
         * @param description supporting text, or an empty string
         * @param element schema of every array element
         * @param minItems minimum item count
         * @param maxItems maximum item count
         */
        public ArrayParameter(
                final String id,
                final String label,
                final String description,
                final AlgorithmParameterDescriptor element,
                final int minItems,
                final int maxItems) {
            this(id, label, description, element, minItems, maxItems, null);
        }

        @Override
        public String canonicalDefaultValue() {
            return defaultValue;
        }

        @Override
        public String canonicalize(final String value) {
            return AutoMeshNestedValues.canonicalArray(element, minItems, maxItems, value);
        }
    }

    /**
     * A bounded string-keyed map rendered as canonical JSON text and stored sorted by key.
     *
     * <p>Every map value is canonicalized by the declared value descriptor. A {@code null} value
     * is rejected; entries are emitted in ascending key order so equal maps share one canonical
     * text form.</p>
     *
     * @param id the ID
     * @param label the label
     * @param description the description
     * @param value the value
     * @param maxEntries the max entries
     * @param defaultValue the default value
     */
    record MapParameter(
            String id,
            String label,
            String description,
            AlgorithmParameterDescriptor value,
            int maxEntries,
            String defaultValue)
            implements AlgorithmParameterDescriptor {

        /**
         * Creates a new {@code MapParameter} instance.
         *
         * @param id the ID
         * @param label the label
         * @param description the description
         * @param value the value
         * @param maxEntries the max entries
         * @param defaultValue the default value
         */
        public MapParameter {
            id = AutoMeshContracts.requireId(id, "id");
            label = AutoMeshContracts.requireText(label, "label", AutoMeshContracts.MAX_LABEL_LENGTH);
            description = AutoMeshContracts.requireDescription(description);
            value = Objects.requireNonNull(value, "value");
            if (maxEntries < 0 || maxEntries > MAX_COLLECTION_ITEMS) {
                throw new IllegalArgumentException("maxEntries must be between 0 and " + MAX_COLLECTION_ITEMS);
            }
            AutoMeshNestedValues.requireElementDepth(value, "map");
            defaultValue =
                    defaultValue == null ? "{}" : AutoMeshNestedValues.canonicalMap(value, maxEntries, defaultValue);
        }

        /**
         * Creates a map parameter whose default is an empty map.
         *
         * @param id parameter id
         * @param label user-visible label
         * @param description supporting text, or an empty string
         * @param value schema of every map value
         * @param maxEntries maximum entry count
         */
        public MapParameter(
                final String id,
                final String label,
                final String description,
                final AlgorithmParameterDescriptor value,
                final int maxEntries) {
            this(id, label, description, value, maxEntries, null);
        }

        @Override
        public String canonicalDefaultValue() {
            return defaultValue;
        }

        @Override
        public String canonicalize(final String text) {
            return AutoMeshNestedValues.canonicalMap(value, maxEntries, text);
        }
    }
}
