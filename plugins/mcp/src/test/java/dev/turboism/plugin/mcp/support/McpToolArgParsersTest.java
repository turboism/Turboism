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
}
