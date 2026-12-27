package dev.turboism.plugin.mcp.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

final class McpToolArgParsersTest {

    @Test
    void optionalTrimmedTextHandlesAbsenceBlankTrimmingBoundsAndTypeErrors() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("blank", "  \t\n ");
        args.put("trimmed", "  hello  ");
        args.put("exact", "  abcd  ");
        args.put("tooLong", "  abcde  ");
        args.put("notString", 42);

        assertNull(McpToolArgParsers.optionalTrimmedText(args, "missing", 4));
        assertNull(McpToolArgParsers.optionalTrimmedText(args, "nullVal", 4));
        assertNull(McpToolArgParsers.optionalTrimmedText(args, "blank", 4));
        assertEquals("hello", McpToolArgParsers.optionalTrimmedText(args, "trimmed", 10));
        assertEquals("abcd", McpToolArgParsers.optionalTrimmedText(args, "exact", 4));

        final IllegalArgumentException tooLong = assertThrows(
                IllegalArgumentException.class, () -> McpToolArgParsers.optionalTrimmedText(args, "tooLong", 4));
        assertEquals("tooLong exceeds maximum length 4", tooLong.getMessage());

        final IllegalArgumentException notString = assertThrows(
                IllegalArgumentException.class, () -> McpToolArgParsers.optionalTrimmedText(args, "notString", 10));
        assertEquals("notString must be a string", notString.getMessage());
    }

    @Test
    void requiredTrimmedTextRejectsMissingNullAndBlankWithExactMessages() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("blank", "   ");
        args.put("ok", "  value  ");

        assertEquals("value", McpToolArgParsers.requiredTrimmedText(args, "ok", 10));

        assertEquals(
                "missing is required",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.requiredTrimmedText(args, "missing", 10))
                        .getMessage());
        assertEquals(
                "nullVal is required",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.requiredTrimmedText(args, "nullVal", 10))
                        .getMessage());
        assertEquals(
                "blank is required",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.requiredTrimmedText(args, "blank", 10))
                        .getMessage());
    }

    @Test
    void booleanParsersPreserveFallbacksAndErrorMessages() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("flagTrue", Boolean.TRUE);
        args.put("flagFalse", Boolean.FALSE);
        args.put("wrong", "true");

        assertNull(McpToolArgParsers.optionalNullableBoolean(args, "missing"));
        assertNull(McpToolArgParsers.optionalNullableBoolean(args, "nullVal"));
        assertEquals(Boolean.TRUE, McpToolArgParsers.optionalNullableBoolean(args, "flagTrue"));
        assertEquals(Boolean.FALSE, McpToolArgParsers.optionalNullableBoolean(args, "flagFalse"));

        assertTrue(McpToolArgParsers.optionalBoolean(args, "missing", true));
        assertFalse(McpToolArgParsers.optionalBoolean(args, "missing", false));
        assertTrue(McpToolArgParsers.optionalBoolean(args, "flagTrue", false));
        assertFalse(McpToolArgParsers.optionalBoolean(args, "flagFalse", true));

        final IllegalArgumentException wrong = assertThrows(
                IllegalArgumentException.class, () -> McpToolArgParsers.optionalNullableBoolean(args, "wrong"));
        assertEquals("wrong must be a boolean", wrong.getMessage());
    }

    @Test
    void optionalNonNegativeIntChecksTypeAndBounds() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("zero", 0);
        args.put("max", 100);
        args.put("neg", -1);
        args.put("over", 101);
        args.put("wrong", "5");

        assertNull(McpToolArgParsers.optionalNonNegativeInt(args, "missing", 100));
        assertNull(McpToolArgParsers.optionalNonNegativeInt(args, "nullVal", 100));
        assertEquals(0, McpToolArgParsers.optionalNonNegativeInt(args, "zero", 100));
        assertEquals(100, McpToolArgParsers.optionalNonNegativeInt(args, "max", 100));

        assertEquals(
                "neg must be between 0 and 100",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.optionalNonNegativeInt(args, "neg", 100))
                        .getMessage());
        assertEquals(
                "over must be between 0 and 100",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.optionalNonNegativeInt(args, "over", 100))
                        .getMessage());
        assertEquals(
                "wrong must be an integer",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.optionalNonNegativeInt(args, "wrong", 100))
                        .getMessage());
    }

    @Test
    void optionalFloatChecksTypeAndFiniteness() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("valid", 0.5d);
        args.put("nan", Double.NaN);
        args.put("inf", Double.POSITIVE_INFINITY);
        args.put("wrong", "0.5");

        assertNull(McpToolArgParsers.optionalFloat(args, "missing"));
        assertNull(McpToolArgParsers.optionalFloat(args, "nullVal"));
        assertEquals(0.5f, McpToolArgParsers.optionalFloat(args, "valid"));

        assertEquals(
                "nan must be finite",
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.optionalFloat(args, "nan"))
                        .getMessage());
        assertEquals(
                "inf must be finite",
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.optionalFloat(args, "inf"))
                        .getMessage());
        assertEquals(
                "wrong must be a number",
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.optionalFloat(args, "wrong"))
                        .getMessage());
    }

    @Test
    void nullMapTreatsOptionalExtractorsAsAbsentAndRequiredAsInvalid() {
        assertNull(McpToolArgParsers.optionalTrimmedText(null, "k", 10));
        assertNull(McpToolArgParsers.optionalRawString(null, "k", 10));
        assertEquals("def", McpToolArgParsers.optionalRawString(null, "k", 10, "def"));
        assertTrue(McpToolArgParsers.optionalBoundedString(null, "k", 1, 10).isEmpty());
        assertTrue(McpToolArgParsers.optionalBoolean(null, "k", true));
        assertNull(McpToolArgParsers.optionalNullableBoolean(null, "k"));
        assertEquals(7, McpToolArgParsers.optionalInt(null, "k", 7));
        assertEquals(7, McpToolArgParsers.optionalInt(null, "k", 7, 0, 10));
        assertNull(McpToolArgParsers.optionalNullableInt(null, "k"));
        assertNull(McpToolArgParsers.optionalNonNegativeInt(null, "k", 10));
        assertNull(McpToolArgParsers.optionalFloat(null, "k"));
        assertTrue(McpToolArgParsers.optionalFloatValue(null, "k").isEmpty());
        assertEquals(2.5, McpToolArgParsers.optionalDouble(null, "k", 2.5));
        assertNull(McpToolArgParsers.optionalNullableDouble(null, "k"));
        assertEquals(1.0, McpToolArgParsers.optionalNonNegativeDouble(null, "k", 1.0));

        assertTrue(assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredBoolean(null, "flag"))
                .getMessage()
                .contains("flag"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredInt(null, "count"))
                .getMessage()
                .contains("count"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredFloat(null, "weight"))
                .getMessage()
                .contains("weight"));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredDouble(null, "scale"))
                .getMessage()
                .contains("scale"));
        assertTrue(assertThrows(
                        IllegalArgumentException.class, () -> McpToolArgParsers.requiredNonBlankString(null, "name"))
                .getMessage()
                .contains("name"));
    }

    @Test
    void exactIntegerParsersRejectFractionalOverflowAndNonFiniteValues() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("intVal", 42);
        args.put("longOk", 100L);
        args.put("doubleExact", 12.0d);
        args.put("bigDecExact", new java.math.BigDecimal("7.00"));
        args.put("fractional", 1.5d);
        args.put("overflowLong", Long.MAX_VALUE);
        args.put("nan", Double.NaN);
        args.put("inf", Double.POSITIVE_INFINITY);
        args.put("str", "10");

        assertEquals(9, McpToolArgParsers.optionalInt(args, "missing", 9));
        assertEquals(9, McpToolArgParsers.optionalInt(args, "nullVal", 9));
        assertEquals(9, McpToolArgParsers.optionalInt(args, "nullVal", 9, 0, 100));
        assertNull(McpToolArgParsers.optionalNullableInt(args, "nullVal"));

        assertEquals(42, McpToolArgParsers.requiredInt(args, "intVal"));
        assertEquals(42, McpToolArgParsers.requiredInt(args, "intVal", 0, 100));
        assertEquals(100, McpToolArgParsers.requiredInt(args, "longOk"));
        assertEquals(12, McpToolArgParsers.requiredInt(args, "doubleExact"));
        assertEquals(7, McpToolArgParsers.requiredInt(args, "bigDecExact"));

        for (final String badKey : new String[] {"fractional", "overflowLong", "nan", "inf", "str"}) {
            final IllegalArgumentException ex =
                    assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredInt(args, badKey));
            assertEquals(badKey + " must be an integer", ex.getMessage());
        }

        final IllegalArgumentException outOfRange = assertThrows(
                IllegalArgumentException.class, () -> McpToolArgParsers.optionalInt(args, "intVal", 0, 0, 10));
        assertEquals("intVal must be between 0 and 10", outOfRange.getMessage());
    }

    @Test
    void explicitNullOptionalBooleanReturnsDefault() {
        final Map<String, Object> args = new HashMap<>();
        args.put("overwriteExisting", null);
        assertTrue(McpToolArgParsers.optionalBoolean(args, "overwriteExisting", true));
        assertFalse(McpToolArgParsers.optionalBoolean(args, "overwriteExisting", false));
    }

    @Test
    void doubleAndFloatParsersValidateFinitenessAndBoundsWithKeyNames() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("ok", 1.25d);
        args.put("neg", -0.5d);
        args.put("nan", Double.NaN);
        args.put("inf", Double.NEGATIVE_INFINITY);
        args.put("wrong", "1.25");

        assertEquals(3.5d, McpToolArgParsers.optionalDouble(args, "missing", 3.5d));
        assertEquals(3.5d, McpToolArgParsers.optionalDouble(args, "nullVal", 3.5d));
        assertNull(McpToolArgParsers.optionalNullableDouble(args, "nullVal"));
        assertEquals(1.25d, McpToolArgParsers.requiredDouble(args, "ok"));
        assertEquals(1.25d, McpToolArgParsers.optionalNonNegativeDouble(args, "ok", 0.0d));
        assertEquals(2.0d, McpToolArgParsers.optionalNonNegativeDouble(args, "nullVal", 2.0d));
        assertEquals(1.25f, McpToolArgParsers.requiredFloat(args, "ok", 0.0f, 2.0f));
        assertEquals(java.util.Optional.of(1.25f), McpToolArgParsers.optionalFloatValue(args, "ok"));
        assertEquals(java.util.Optional.empty(), McpToolArgParsers.optionalFloatValue(args, "nullVal"));

        assertEquals(
                "neg must be non-negative",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.optionalNonNegativeDouble(args, "neg", 0.0d))
                        .getMessage());
        assertEquals(
                "nan must be finite",
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.optionalDouble(args, "nan", 0.0d))
                        .getMessage());
        assertEquals(
                "inf must be finite",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.optionalNullableDouble(args, "inf"))
                        .getMessage());
        assertEquals(
                "wrong must be a finite number",
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.requiredDouble(args, "wrong"))
                        .getMessage());
        assertEquals(
                "ok must be between 2.0 and 3.0",
                assertThrows(
                                IllegalArgumentException.class,
                                () -> McpToolArgParsers.requiredFloat(args, "ok", 2.0f, 3.0f))
                        .getMessage());
    }

    @Test
    void nonTrimmingStringParsersPreserveWhitespaceAndCheckBounds() {
        final Map<String, Object> args = new HashMap<>();
        args.put("nullVal", null);
        args.put("padded", "  id  ");
        args.put("blank", "   ");
        args.put("empty", "");
        args.put("num", 123);

        assertEquals("  id  ", McpToolArgParsers.requiredNonBlankString(args, "padded"));
        assertEquals("  id  ", McpToolArgParsers.requiredBoundedString(args, "padded", 1, 10));
        assertEquals(java.util.Optional.of("  id  "), McpToolArgParsers.optionalBoundedString(args, "padded", 1, 10));
        assertEquals(java.util.Optional.empty(), McpToolArgParsers.optionalBoundedString(args, "nullVal", 1, 10));
        assertEquals("", McpToolArgParsers.optionalRawString(args, "empty", 10));
        assertEquals("fallback", McpToolArgParsers.optionalRawString(args, "nullVal", 10, "fallback"));

        assertTrue(assertThrows(
                        IllegalArgumentException.class, () -> McpToolArgParsers.requiredNonBlankString(args, "blank"))
                .getMessage()
                .contains("blank"));
        assertTrue(assertThrows(
                        IllegalArgumentException.class,
                        () -> McpToolArgParsers.requiredBoundedString(args, "padded", 1, 3))
                .getMessage()
                .contains("padded"));
        assertTrue(
                assertThrows(IllegalArgumentException.class, () -> McpToolArgParsers.optionalRawString(args, "num", 10))
                        .getMessage()
                        .contains("num"));
    }
}
