package dev.turboism.runtime.json;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import org.junit.jupiter.api.Test;

final class RuntimeJsonFieldsTest {

    @Test
    void mapExtractorsPreserveTypesNullsAndExceptionFactory() {
        final Map<String, Object> map = new HashMap<>();
        map.put("str", "hello");
        map.put("blank", "   ");
        map.put("nullVal", null);
        map.put("intVal", 7);
        map.put("longVal", 42L);
        map.put("negLong", -1L);
        map.put("overflow", (long) Integer.MAX_VALUE + 1L);
        map.put("flag", Boolean.TRUE);
        map.put("nested", Map.of("k", "v"));

        assertEquals("hello", RuntimeJsonFields.requireString(map, "str", IllegalStateException::new));
        assertEquals("   ", RuntimeJsonFields.requireString(map, "blank", IllegalStateException::new));
        assertNull(RuntimeJsonFields.optionalString(map, "missing", IllegalStateException::new));
        assertNull(RuntimeJsonFields.optionalString(map, "nullVal", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireString(map, "missing", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.optionalString(map, "intVal", IllegalStateException::new));

        assertEquals("hello", RuntimeJsonFields.requireNonBlankString(map, "str", IllegalStateException::new));
        assertNull(RuntimeJsonFields.optionalNonBlankString(map, "nullVal", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireNonBlankString(map, "blank", IllegalStateException::new));

        assertEquals(7, RuntimeJsonFields.requireInt(map, "intVal", IllegalStateException::new));
        assertEquals(42, RuntimeJsonFields.requireInt(map, "longVal", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireInt(map, "overflow", IllegalStateException::new));

        assertEquals(42, RuntimeJsonFields.requireNonNegativeInt(map, "longVal", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireNonNegativeInt(map, "negLong", IllegalStateException::new));

        assertTrue(RuntimeJsonFields.optionalBoolean(map, "flag", false, IllegalStateException::new));
        assertFalse(RuntimeJsonFields.optionalBoolean(map, "missing", false, IllegalStateException::new));
        assertTrue(RuntimeJsonFields.optionalBoolean(map, "nullVal", true, IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.optionalBoolean(map, "str", false, IllegalStateException::new));

        assertEquals(Map.of("k", "v"), RuntimeJsonFields.requireObject(map, "nested", IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireObject(map, "str", IllegalStateException::new));
    }

    @Test
    void jacksonExtractorsSupportCheckedAndUncheckedExceptions() throws Exception {
        final ObjectNode node = (ObjectNode) RuntimeJson.strict().readTree("""
                        {
                          "name": "  plugin  ",
                          "empty": "   ",
                          "count": 12,
                          "big": 9000000000,
                          "enabled": true,
                          "nums": [1, 2, 3],
                          "utc": "2026-01-02T03:04:05Z",
                          "etag": "\\"abc123\\""
                        }
                        """);

        assertEquals("  plugin  ", RuntimeJsonFields.requireString(node, "name", IOException::new));
        assertThrows(IOException.class, () -> RuntimeJsonFields.requireString(node, "missing", IOException::new));

        assertEquals("plugin", RuntimeJsonFields.requireTrimmedText(node, "name", 16, IllegalArgumentException::new));
        assertThrows(
                IllegalArgumentException.class,
                () -> RuntimeJsonFields.requireTrimmedText(node, "empty", 16, IllegalArgumentException::new));

        assertEquals(
                "  plugin  ",
                RuntimeJsonFields.requireCodePointBoundedString(node, "name", 1, 20, IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireCodePointBoundedString(node, "name", 1, 3, IllegalStateException::new));

        assertEquals(Optional.of("  plugin  "), RuntimeJsonFields.optionalNonBlankText(node, "name"));
        assertEquals(Optional.empty(), RuntimeJsonFields.optionalNonBlankText(node, "empty"));
        assertEquals(Optional.empty(), RuntimeJsonFields.optionalNonBlankText(node, "missing"));

        assertEquals(12, RuntimeJsonFields.requireInt(node, "count", IOException::new));
        assertThrows(IOException.class, () -> RuntimeJsonFields.requireInt(node, "big", IOException::new));
        assertEquals(9000000000L, RuntimeJsonFields.requireLong(node, "big", IOException::new));
        assertEquals(12L, RuntimeJsonFields.requireBoundedLong(node, "count", 1, 20, IllegalStateException::new));
        assertThrows(
                IllegalStateException.class,
                () -> RuntimeJsonFields.requireBoundedLong(node, "count", 1, 5, IllegalStateException::new));

        assertEquals(
                OptionalLong.of(12L),
                RuntimeJsonFields.optionalPositiveLong(node.get("count"), 100L, IOException::new, IOException::new));
        assertEquals(
                OptionalLong.empty(),
                RuntimeJsonFields.optionalPositiveLong(null, 100L, IOException::new, IOException::new));

        assertTrue(RuntimeJsonFields.requireBoolean(node, "enabled", IllegalArgumentException::new));
        assertFalse(RuntimeJsonFields.optionalBoolean(node, "missing", false, IllegalArgumentException::new));
        assertEquals(List.of(1, 2, 3), RuntimeJsonFields.requireIntList(node, "nums", IllegalArgumentException::new));
        assertEquals(
                3,
                RuntimeJsonFields.requireArray(node, "nums", 1, 5, IllegalStateException::new)
                        .size());

        assertEquals(
                Optional.of(Instant.parse("2026-01-02T03:04:05Z")),
                RuntimeJsonFields.optionalInstant(node.get("utc"), true, IOException::new, IOException::new));
        assertEquals(
                Optional.of("\"abc123\""), RuntimeJsonFields.optionalEtag(node.get("etag"), 512, IOException::new));
    }
}
