package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.lang.ref.WeakReference;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.HashSet;
import java.util.Set;

/**
 * Provides character-identical fast formatting, linear string assembly, and streaming JSON
 * pretty-printing for Cubism runtime motion and physics exports.
 */
public final class MotionExportFastSupport {

    private static final int MAX_FAST_FRACTION_DIGITS = 6;
    private static final double MAX_FAST_ABS_VALUE = 1_000_000.0d;
    private static final double HALF_TIE_SAFE_THRESHOLD = 0.499d;
    private static final int DEFAULT_MINIMUM_INTEGER_DIGITS = 1;
    private static final int DEFAULT_MINIMUM_FRACTION_DIGITS = 0;
    private static final int DEFAULT_MULTIPLIER = 1;
    private static final long DECIMAL_BASE = 10L;
    private static final int FORMAT_BUFFER_CAPACITY = 32;
    private static final int INITIAL_BUILDER_CAPACITY = 256;
    private static final char ZERO_CHAR = '0';
    private static final char NINE_CHAR = '9';
    private static final char MINUS_CHAR = '-';
    private static final char DOT_CHAR = '.';
    private static final char COMMA_CHAR = ',';
    private static final char COLON_CHAR = ':';
    private static final char QUOTE_CHAR = '"';
    private static final char BACKSLASH_CHAR = '\\';
    private static final char OPEN_BRACE = '{';
    private static final char CLOSE_BRACE = '}';
    private static final char OPEN_BRACKET = '[';
    private static final char CLOSE_BRACKET = ']';
    private static final char TAB_CHAR = '\t';
    private static final char NEWLINE_CHAR = '\n';
    private static final char SPACE_CHAR = ' ';
    private static final char CR_CHAR = '\r';
    private static final char UNDERSCORE_CHAR = '_';
    private static final char DOLLAR_CHAR = '$';
    private static final char RECIPE_PLACEHOLDER = '\u0001';
    private static final char MIN_PRINTABLE_ASCII = 0x20;
    private static final char DEL_CHAR = 0x7F;
    private static final int MAX_JSON_DEPTH = 64;
    private static final String EMPTY_STRING = "";
    private static final String LITERAL_TRUE = "true";
    private static final String LITERAL_FALSE = "false";
    private static final String LITERAL_NULL = "null";
    private static final String EMPTY_OBJECT = "{}";
    private static final String EMPTY_ARRAY = "[]";
    private static final String COLON_SPACE = ": ";
    private static final String COMMA_NEWLINE = ",\n";
    private static final String TABLE = "export-support";
    private static final String JSONIC_CLASS_NAME = "net.arnx.jsonic.JSON";
    private static final double[] POW10_DOUBLE = {1.0d, 10.0d, 100.0d, 1_000.0d, 10_000.0d, 100_000.0d, 1_000_000.0d};
    private static final long[] POW10_LONG = {1L, 10L, 100L, 1_000L, 10_000L, 100_000L, 1_000_000L};

    private static final ThreadLocal<FormatScratch> FORMAT_SCRATCH = ThreadLocal.withInitial(FormatScratch::new);
    private static final ReflectCaches.PerClassCache<JsonicFallback> JSONIC_FALLBACKS =
            ReflectCaches.perClass(JsonicFallback::create);

    private MotionExportFastSupport() {}

    /**
     * Formats a double identically to the supplied {@link DecimalFormat}, delegating on non-standard
     * configurations, non-finite values, large magnitudes, or half-tie rounding boundaries.
     *
     * @param format the format
     * @param value the value
     * @return the format double
     */
    public static String formatDouble(final DecimalFormat format, final double value) {
        if (format == null) {
            throw new NullPointerException("format");
        }
        if (!Double.isFinite(value)) {
            return format.format(value);
        }
        final int maxFrac = format.getMaximumFractionDigits();
        if (maxFrac < 0 || maxFrac > MAX_FAST_FRACTION_DIGITS) {
            return format.format(value);
        }
        final double absValue = Math.abs(value);
        if (absValue > MAX_FAST_ABS_VALUE) {
            return format.format(value);
        }
        final FormatScratch scratch = FORMAT_SCRATCH.get();
        if (!isFastEligible(format, scratch)) {
            return format.format(value);
        }
        final double scaled = absValue * POW10_DOUBLE[maxFrac];
        final long rounded = (long) Math.rint(scaled);
        if (Math.abs(scaled - rounded) >= HALF_TIE_SAFE_THRESHOLD) {
            return format.format(value);
        }
        final boolean negative = Double.doubleToRawLongBits(value) < 0L;
        return formatScaled(rounded, maxFrac, negative, scratch);
    }

    /**
     * Formats a boxed number or object identically to the supplied {@link DecimalFormat}.
     *
     * @param format the format
     * @param value the value
     * @return the format object
     */
    public static String formatObject(final DecimalFormat format, final Object value) {
        if (format == null) {
            throw new NullPointerException("format");
        }
        if (value instanceof Double || value instanceof Float) {
            return formatDouble(format, ((Number) value).doubleValue());
        }
        if (value instanceof Integer || value instanceof Long) {
            final long longValue = ((Number) value).longValue();
            if (longValue > -MAX_FAST_ABS_VALUE && longValue < MAX_FAST_ABS_VALUE) {
                final FormatScratch scratch = FORMAT_SCRATCH.get();
                if (isFastEligible(format, scratch)) {
                    final boolean negative = longValue < 0L;
                    final long abs = negative ? -longValue : longValue;
                    return formatScaled(abs, 0, negative, scratch);
                }
            }
        }
        return format.format(value);
    }

    /**
     * Creates a mutable builder seeded with an initial string fragment.
     *
     * @param initial the initial
     * @return the new builder
     */
    public static StringBuilder newBuilder(final String initial) {
        final String text = initial != null ? initial : EMPTY_STRING;
        final StringBuilder builder = new StringBuilder(Math.max(INITIAL_BUILDER_CAPACITY, text.length()));
        builder.append(text);
        return builder;
    }

    /**
     * Appends a curve or text chunk to an accumulator builder in linear amortized time.
     *
     * @param builder the builder
     * @param chunk the chunk
     * @return the append builder
     */
    public static StringBuilder appendBuilder(final StringBuilder builder, final String chunk) {
        final StringBuilder target = builder != null ? builder : new StringBuilder(INITIAL_BUILDER_CAPACITY);
        if (chunk != null) {
            target.append(chunk);
        }
        return target;
    }

    /**
     * Removes a single trailing comma from an accumulator builder when present.
     *
     * @param builder the builder
     * @return the trim trailing comma
     */
    public static StringBuilder trimTrailingComma(final StringBuilder builder) {
        if (builder == null) {
            return new StringBuilder();
        }
        final int length = builder.length();
        if (length > 0 && builder.charAt(length - 1) == COMMA_CHAR) {
            builder.setLength(length - 1);
        }
        return builder;
    }

    /**
     * Appends a constant-only concat recipe whose leading placeholder is the builder itself.
     *
     * @param builder the builder
     * @param recipe the recipe
     * @return the append concat0
     */
    public static StringBuilder appendConcat0(final StringBuilder builder, final String recipe) {
        return appendRecipeSuffix(builder, recipe, 1);
    }

    /**
     * Appends a 1-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param recipe the recipe
     * @return the append concat1
     */
    public static StringBuilder appendConcat1(final StringBuilder builder, final Object arg0, final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 2-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param recipe the recipe
     * @return the append concat2
     */
    public static StringBuilder appendConcat2(
            final StringBuilder builder, final Object arg0, final Object arg1, final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 3-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param recipe the recipe
     * @return the append concat3
     */
    public static StringBuilder appendConcat3(
            final StringBuilder builder, final Object arg0, final Object arg1, final Object arg2, final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 4-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param arg3 the arg3
     * @param recipe the recipe
     * @return the append concat4
     */
    public static StringBuilder appendConcat4(
            final StringBuilder builder,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3,
            final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg3);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 5-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param arg3 the arg3
     * @param arg4 the arg4
     * @param recipe the recipe
     * @return the append concat5
     */
    public static StringBuilder appendConcat5(
            final StringBuilder builder,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3,
            final Object arg4,
            final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg3);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg4);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 6-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param arg3 the arg3
     * @param arg4 the arg4
     * @param arg5 the arg5
     * @param recipe the recipe
     * @return the append concat6
     */
    public static StringBuilder appendConcat6(
            final StringBuilder builder,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3,
            final Object arg4,
            final Object arg5,
            final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg3);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg4);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg5);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends a 7-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param arg3 the arg3
     * @param arg4 the arg4
     * @param arg5 the arg5
     * @param arg6 the arg6
     * @param recipe the recipe
     * @return the append concat7
     */
    public static StringBuilder appendConcat7(
            final StringBuilder builder,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3,
            final Object arg4,
            final Object arg5,
            final Object arg6,
            final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg3);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg4);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg5);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg6);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Appends an 8-argument concat recipe onto the target builder.
     *
     * @param builder the builder
     * @param arg0 the arg0
     * @param arg1 the arg1
     * @param arg2 the arg2
     * @param arg3 the arg3
     * @param arg4 the arg4
     * @param arg5 the arg5
     * @param arg6 the arg6
     * @param arg7 the arg7
     * @param recipe the recipe
     * @return the append concat8
     */
    public static StringBuilder appendConcat8(
            final StringBuilder builder,
            final Object arg0,
            final Object arg1,
            final Object arg2,
            final Object arg3,
            final Object arg4,
            final Object arg5,
            final Object arg6,
            final Object arg7,
            final String recipe) {
        int pos = appendUntilPlaceholder(builder, recipe, 1);
        builder.append(arg0);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg1);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg2);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg3);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg4);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg5);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg6);
        pos = appendUntilPlaceholder(builder, recipe, pos);
        builder.append(arg7);
        return appendRecipeSuffix(builder, recipe, pos);
    }

    /**
     * Pretty-prints raw lenient JSONIC text in one linear pass, falling back to the host JSONIC
     * class on any syntax quirk or custom prototype configuration.
     *
     * @param rawJson the raw json
     * @param jsonClass the json class
     * @return the pretty print jsonic
     */
    public static String prettyPrintJsonic(final String rawJson, final Class<?> jsonClass) {
        final JsonicFallback fallback = JSONIC_FALLBACKS.get(jsonClass);
        if (rawJson != null && fallback.isDefaultPrototype()) {
            final String fast = tryPrettyPrintJsonic(rawJson);
            if (fast != null) {
                return fast;
            }
        }
        return fallback.invokeStock(rawJson);
    }

    /**
     * Attempts single-pass pretty-printing matching JSONIC default output; returns null to trigger
     * stock fallback on any unsupported syntax or normalization edge case.
     */
    static String tryPrettyPrintJsonic(final String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        final JsonicStreamPrinter printer = new JsonicStreamPrinter(raw);
        return printer.format();
    }

    private static int appendUntilPlaceholder(final StringBuilder builder, final String recipe, final int start) {
        final int idx = recipe.indexOf(RECIPE_PLACEHOLDER, start);
        if (idx < 0) {
            builder.append(recipe, start, recipe.length());
            return recipe.length();
        }
        if (idx > start) {
            builder.append(recipe, start, idx);
        }
        return idx + 1;
    }

    private static StringBuilder appendRecipeSuffix(final StringBuilder builder, final String recipe, final int start) {
        if (start < recipe.length()) {
            builder.append(recipe, start, recipe.length());
        }
        return builder;
    }

    private static boolean isFastEligible(final DecimalFormat format, final FormatScratch scratch) {
        if (format.getClass() != DecimalFormat.class) {
            return false;
        }
        if (format.isGroupingUsed()
                || format.getMultiplier() != DEFAULT_MULTIPLIER
                || format.getMinimumIntegerDigits() != DEFAULT_MINIMUM_INTEGER_DIGITS
                || format.getMinimumFractionDigits() != DEFAULT_MINIMUM_FRACTION_DIGITS
                || format.isDecimalSeparatorAlwaysShown()
                || format.getRoundingMode() != RoundingMode.HALF_EVEN) {
            return false;
        }
        if (!EMPTY_STRING.equals(format.getPositivePrefix())
                || !EMPTY_STRING.equals(format.getPositiveSuffix())
                || !EMPTY_STRING.equals(format.getNegativeSuffix())) {
            return false;
        }
        if (scratch.lastFormat.get() != format) {
            final DecimalFormatSymbols symbols = format.getDecimalFormatSymbols();
            scratch.lastFormat = new WeakReference<>(format);
            scratch.decimalSeparator = symbols.getDecimalSeparator();
            scratch.minusSign = symbols.getMinusSign();
            scratch.minusPrefix = String.valueOf(scratch.minusSign);
            scratch.symbolsEligible = symbols.getZeroDigit() == ZERO_CHAR;
        }
        return scratch.symbolsEligible && scratch.minusPrefix.equals(format.getNegativePrefix());
    }

    private static String formatScaled(
            final long rounded, final int maxFrac, final boolean negative, final FormatScratch scratch) {
        final char[] buf = scratch.buffer;
        int pos = buf.length;
        final long scale = POW10_LONG[maxFrac];
        long intPart = rounded / scale;
        long fracPart = rounded % scale;

        if (maxFrac > 0 && fracPart != 0L) {
            boolean emitting = false;
            for (int i = 0; i < maxFrac; i++) {
                final int digit = (int) (fracPart % DECIMAL_BASE);
                fracPart /= DECIMAL_BASE;
                if (emitting || digit != 0) {
                    emitting = true;
                    buf[--pos] = (char) (ZERO_CHAR + digit);
                }
            }
            buf[--pos] = scratch.decimalSeparator;
        }

        if (intPart == 0L) {
            buf[--pos] = ZERO_CHAR;
        } else {
            while (intPart > 0L) {
                buf[--pos] = (char) (ZERO_CHAR + (int) (intPart % DECIMAL_BASE));
                intPart /= DECIMAL_BASE;
            }
        }
        if (negative) {
            buf[--pos] = scratch.minusSign;
        }
        return new String(buf, pos, buf.length - pos);
    }

    private static final class FormatScratch {
        private final char[] buffer = new char[FORMAT_BUFFER_CAPACITY];
        private WeakReference<Object> lastFormat = new WeakReference<>(null);
        private char decimalSeparator = DOT_CHAR;
        private char minusSign = MINUS_CHAR;
        private String minusPrefix = String.valueOf(MINUS_CHAR);
        private boolean symbolsEligible;
    }

    private static final class JsonicFallback {
        private final Class<?> jsonClass;
        private final HostHandles.HostField prototypeField;
        private final MethodHandle decodeHandle;
        private final MethodHandle encodeHandle;

        private JsonicFallback(
                final Class<?> jsonClass,
                final HostHandles.HostField prototypeField,
                final MethodHandle decodeHandle,
                final MethodHandle encodeHandle) {
            this.jsonClass = jsonClass;
            this.prototypeField = prototypeField;
            this.decodeHandle = decodeHandle;
            this.encodeHandle = encodeHandle;
        }

        static JsonicFallback create(final Class<?> jsonClass) {
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, jsonClass.getClassLoader());
                HostHandles.HostField proto = null;
                try {
                    proto = binder.field(jsonClass, "jsonic.prototype");
                } catch (final HostHandles.HostMemberRefused refused) {
                    final String protoName = binder.memberName("jsonic.prototype");
                    for (final HostHandles.HostField candidate : HostHandles.declaredStaticFields(jsonClass)) {
                        if (protoName.equals(candidate.name())) {
                            proto = candidate;
                            break;
                        }
                    }
                    if (proto == null) {
                        throw refused;
                    }
                }
                final MethodHandle decode = binder.staticCall(
                        jsonClass, "jsonic.decode", MethodType.methodType(Object.class, String.class));
                final MethodHandle encode = binder.staticCall(
                        jsonClass, "jsonic.encode", MethodType.methodType(String.class, Object.class, boolean.class));
                return new JsonicFallback(jsonClass, proto, decode, encode);
            } catch (final HostHandles.HostMemberRefused | RuntimeException ex) {
                throw new LinkageError("Failed to resolve JSONIC fallback methods on " + jsonClass.getName(), ex);
            }
        }

        boolean isDefaultPrototype() {
            if (!JSONIC_CLASS_NAME.equals(jsonClass.getName())) {
                return false;
            }
            try {
                final Object proto = prototypeField.get(null);
                return proto == null || proto == jsonClass;
            } catch (final Throwable ex) {
                FatalErrors.rethrowIfFatal(ex);
                return false;
            }
        }

        String invokeStock(final String rawJson) {
            try {
                final Object decoded = decodeHandle.invoke(rawJson);
                return (String) encodeHandle.invoke(decoded, true);
            } catch (final Throwable ex) {
                FatalErrors.rethrowIfFatal(ex);
                if (ex instanceof RuntimeException runtime) {
                    throw runtime;
                }
                if (ex instanceof Error error) {
                    throw error;
                }
                throw new RuntimeException(ex);
            }
        }
    }

    private static final class JsonicStreamPrinter {
        private final String raw;
        private final int length;
        private final StringBuilder out;
        private int index;

        JsonicStreamPrinter(final String raw) {
            this.raw = raw;
            this.length = raw.length();
            this.out = new StringBuilder(Math.max(INITIAL_BUILDER_CAPACITY, length + (length >> 1)));
        }

        String format() {
            skipWhitespace();
            if (index >= length) {
                return null;
            }
            final char first = raw.charAt(index);
            if (first != OPEN_BRACE && first != OPEN_BRACKET) {
                return null;
            }
            if (!parseValue(0)) {
                return null;
            }
            skipWhitespace();
            return index == length ? out.toString() : null;
        }

        private boolean parseValue(final int depth) {
            if (depth > MAX_JSON_DEPTH || index >= length) {
                return false;
            }
            final char c = raw.charAt(index);
            if (c == OPEN_BRACE) {
                return parseObject(depth);
            }
            if (c == OPEN_BRACKET) {
                return parseArray(depth);
            }
            if (c == QUOTE_CHAR) {
                return parseQuotedString();
            }
            if (c == MINUS_CHAR || (c >= ZERO_CHAR && c <= NINE_CHAR)) {
                return parseNumber();
            }
            if (matchLiteral(LITERAL_TRUE)) {
                out.append(LITERAL_TRUE);
                return true;
            }
            if (matchLiteral(LITERAL_FALSE)) {
                out.append(LITERAL_FALSE);
                return true;
            }
            if (matchLiteral(LITERAL_NULL)) {
                out.append(LITERAL_NULL);
                return true;
            }
            return false;
        }

        private boolean parseObject(final int depth) {
            index++;
            skipWhitespace();
            if (index < length && raw.charAt(index) == CLOSE_BRACE) {
                index++;
                out.append(EMPTY_OBJECT);
                return true;
            }
            out.append(OPEN_BRACE).append(NEWLINE_CHAR);
            final Set<String> seenKeys = new HashSet<>();
            final int childDepth = depth + 1;
            while (index < length) {
                appendIndent(childDepth);
                final String key = parseObjectKey();
                if (key == null || !seenKeys.add(key)) {
                    return false;
                }
                skipWhitespace();
                if (index >= length || raw.charAt(index) != COLON_CHAR) {
                    return false;
                }
                index++;
                out.append(COLON_SPACE);
                skipWhitespace();
                if (!parseValue(childDepth)) {
                    return false;
                }
                skipWhitespace();
                if (index >= length) {
                    return false;
                }
                if (raw.charAt(index) == COMMA_CHAR) {
                    index++;
                    skipWhitespace();
                    if (index >= length || raw.charAt(index) == CLOSE_BRACE) {
                        return false;
                    }
                    out.append(COMMA_NEWLINE);
                } else if (raw.charAt(index) == CLOSE_BRACE) {
                    index++;
                    out.append(NEWLINE_CHAR);
                    appendIndent(depth);
                    out.append(CLOSE_BRACE);
                    return true;
                } else {
                    out.append(COMMA_NEWLINE);
                }
            }
            return false;
        }

        private boolean parseArray(final int depth) {
            index++;
            skipWhitespace();
            if (index < length && raw.charAt(index) == CLOSE_BRACKET) {
                index++;
                out.append(EMPTY_ARRAY);
                return true;
            }
            out.append(OPEN_BRACKET).append(NEWLINE_CHAR);
            final int childDepth = depth + 1;
            while (index < length) {
                appendIndent(childDepth);
                if (!parseValue(childDepth)) {
                    return false;
                }
                skipWhitespace();
                if (index >= length) {
                    return false;
                }
                if (raw.charAt(index) == COMMA_CHAR) {
                    index++;
                    skipWhitespace();
                    if (index >= length || raw.charAt(index) == CLOSE_BRACKET) {
                        return false;
                    }
                    out.append(COMMA_NEWLINE);
                } else if (raw.charAt(index) == CLOSE_BRACKET) {
                    index++;
                    out.append(NEWLINE_CHAR);
                    appendIndent(depth);
                    out.append(CLOSE_BRACKET);
                    return true;
                } else {
                    out.append(COMMA_NEWLINE);
                }
            }
            return false;
        }

        private String parseObjectKey() {
            if (index >= length) {
                return null;
            }
            final char c = raw.charAt(index);
            if (c == QUOTE_CHAR) {
                final int start = index;
                if (!parseQuotedString()) {
                    return null;
                }
                return raw.substring(start + 1, index - 1);
            }
            if (!isIdentifierStart(c)) {
                return null;
            }
            final int start = index;
            index++;
            while (index < length && isIdentifierPart(raw.charAt(index))) {
                index++;
            }
            out.append(QUOTE_CHAR).append(raw, start, index).append(QUOTE_CHAR);
            return raw.substring(start, index);
        }

        private boolean parseQuotedString() {
            final int start = index;
            index++;
            while (index < length) {
                final char c = raw.charAt(index);
                if (c == QUOTE_CHAR) {
                    index++;
                    out.append(raw, start, index);
                    return true;
                }
                if (c < MIN_PRINTABLE_ASCII || c == DEL_CHAR) {
                    return false;
                }
                if (c == BACKSLASH_CHAR) {
                    index++;
                    if (index >= length || !isSimpleEscape(raw.charAt(index))) {
                        return false;
                    }
                }
                index++;
            }
            return false;
        }

        private boolean parseNumber() {
            final int start = index;
            boolean negative = false;
            if (raw.charAt(index) == MINUS_CHAR) {
                negative = true;
                index++;
                if (index >= length) {
                    return false;
                }
            }
            final int intStart = index;
            final char firstDigit = raw.charAt(index);
            if (firstDigit < ZERO_CHAR || firstDigit > NINE_CHAR) {
                return false;
            }
            boolean allZero = firstDigit == ZERO_CHAR;
            index++;
            if (firstDigit == ZERO_CHAR && index < length) {
                final char next = raw.charAt(index);
                if (next >= ZERO_CHAR && next <= NINE_CHAR) {
                    return false;
                }
            }
            while (index < length) {
                final char c = raw.charAt(index);
                if (c < ZERO_CHAR || c > NINE_CHAR) {
                    break;
                }
                if (c != ZERO_CHAR) {
                    allZero = false;
                }
                index++;
            }
            if (index < length && raw.charAt(index) == DOT_CHAR) {
                index++;
                final int fracStart = index;
                while (index < length) {
                    final char c = raw.charAt(index);
                    if (c < ZERO_CHAR || c > NINE_CHAR) {
                        break;
                    }
                    if (c != ZERO_CHAR) {
                        allZero = false;
                    }
                    index++;
                }
                if (index == fracStart) {
                    return false;
                }
            }
            if (index < length) {
                final char trail = raw.charAt(index);
                if (trail == 'e' || trail == 'E' || isIdentifierPart(trail) || trail == DOT_CHAR) {
                    return false;
                }
            }
            if (negative && allZero) {
                out.append(raw, intStart, index);
            } else {
                out.append(raw, start, index);
            }
            return true;
        }

        private boolean matchLiteral(final String literal) {
            final int len = literal.length();
            if (index + len > length || !raw.regionMatches(index, literal, 0, len)) {
                return false;
            }
            if (index + len < length && isIdentifierPart(raw.charAt(index + len))) {
                return false;
            }
            index += len;
            return true;
        }

        private void skipWhitespace() {
            while (index < length) {
                final char c = raw.charAt(index);
                if (c != SPACE_CHAR && c != TAB_CHAR && c != NEWLINE_CHAR && c != CR_CHAR) {
                    break;
                }
                index++;
            }
        }

        private void appendIndent(final int depth) {
            for (int i = 0; i < depth; i++) {
                out.append(TAB_CHAR);
            }
        }

        private static boolean isSimpleEscape(final char c) {
            return c == QUOTE_CHAR || c == BACKSLASH_CHAR || c == 'b' || c == 'f' || c == 'n' || c == 'r' || c == 't';
        }

        private static boolean isIdentifierStart(final char c) {
            return (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || c == UNDERSCORE_CHAR || c == DOLLAR_CHAR;
        }

        private static boolean isIdentifierPart(final char c) {
            return isIdentifierStart(c) || (c >= ZERO_CHAR && c <= NINE_CHAR);
        }
    }
}
