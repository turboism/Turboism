package dev.turboism.gradle.internal.boundary;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.gradle.api.GradleException;
import org.junit.jupiter.api.Test;

/** Unit tests for {@link StrictJsonParser}. */
class StrictJsonParserTest {

    @Test
    void parsesObjectsArraysPrimitivesAndPreservesKeyOrder() {
        String json = " { "
                + "\"z\": 42, "
                + "\"a\": -7, "
                + "\"pi\": 3.14, "
                + "\"sci\": 1.5e+2, "
                + "\"negExp\": -2E-1, "
                + "\"flag\": true, "
                + "\"off\": false, "
                + "\"empty\": null, "
                + "\"list\": [1, \"two\", [], {}], "
                + "\"nested\": {\"k\": \"v\"}"
                + " } ";

        Map<String, Object> parsed = StrictJsonParser.parseObject(json, "fixture.json");
        assertEquals(
                List.of("z", "a", "pi", "sci", "negExp", "flag", "off", "empty", "list", "nested"),
                List.copyOf(parsed.keySet()));
        assertEquals(42L, parsed.get("z"));
        assertEquals(-7L, parsed.get("a"));
        assertEquals(3.14d, parsed.get("pi"));
        assertEquals(150.0d, parsed.get("sci"));
        assertEquals(-0.2d, parsed.get("negExp"));
        assertEquals(Boolean.TRUE, parsed.get("flag"));
        assertEquals(Boolean.FALSE, parsed.get("off"));
        assertNull(parsed.get("empty"));
        assertEquals(List.of(1L, "two", List.of(), Map.of()), parsed.get("list"));
        assertEquals(Map.of("k", "v"), parsed.get("nested"));
    }

    @Test
    void parsesValidUtf8BytesAndEscapeSequences() {
        String json = "{\"escapes\":\"\\\"\\\\\\/\\b\\f\\n\\r\\t\\u0041\\u4e2d\",\"utf8\":\"你好\"}";
        Map<String, Object> parsed =
                StrictJsonParser.parseObject(json.getBytes(StandardCharsets.UTF_8), "escapes.json");
        assertEquals("\"\\/\b\f\n\r\tA中", parsed.get("escapes"));
        assertEquals("你好", parsed.get("utf8"));
    }

    @Test
    void rejectsInvalidUtf8Bytes() {
        byte[] invalidUtf8 = new byte[] {'{', '"', 'a', '"', ':', '"', (byte) 0xFF, (byte) 0xFE, '"', '}'};
        GradleException ex =
                assertThrows(GradleException.class, () -> StrictJsonParser.parseObject(invalidUtf8, "bad-utf8.json"));
        assertTrue(ex.getMessage().contains("not valid UTF-8"));
    }

    @Test
    void rejectsDuplicateKeysAtTopLevelAndNestedObjects() {
        GradleException topEx = assertThrows(
                GradleException.class, () -> StrictJsonParser.parseObject("{\"a\":1,\"a\":2}", "dup.json"));
        assertTrue(topEx.getMessage().contains("duplicate JSON object key 'a'"));

        GradleException nestedEx = assertThrows(
                GradleException.class,
                () -> StrictJsonParser.parseObject("{\"outer\":{\"x\":1,\"x\":2}}", "nested-dup.json"));
        assertTrue(nestedEx.getMessage().contains("duplicate JSON object key 'x'"));
    }

    @Test
    void rejectsTrailingGarbageCommentsAndTrailingCommas() {
        GradleException trailingEx = assertThrows(
                GradleException.class, () -> StrictJsonParser.parseObject("{\"a\":1} garbage", "trailing.json"));
        assertTrue(trailingEx.getMessage().contains("unexpected trailing content"));

        GradleException commentEx = assertThrows(
                GradleException.class, () -> StrictJsonParser.parseObject("{\"a\":1} // comment", "comment.json"));
        assertTrue(commentEx.getMessage().contains("unexpected trailing content"));

        GradleException objCommaEx =
                assertThrows(GradleException.class, () -> StrictJsonParser.parseObject("{\"a\":1,}", "obj-comma.json"));
        assertTrue(objCommaEx.getMessage().contains("expected string object key"));

        GradleException arrCommaEx =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("[1,2,]", "arr-comma.json"));
        assertTrue(arrCommaEx.getMessage().contains("unexpected character ']'"));
    }

    @Test
    void rejectsNonObjectRootInParseObject() {
        GradleException arrayEx =
                assertThrows(GradleException.class, () -> StrictJsonParser.parseObject("[1, 2, 3]", "array.json"));
        assertTrue(arrayEx.getMessage().contains("expected top-level JSON object"));

        GradleException scalarEx =
                assertThrows(GradleException.class, () -> StrictJsonParser.parseObject("\"hello\"", "string.json"));
        assertTrue(scalarEx.getMessage().contains("expected top-level JSON object"));
    }

    @Test
    void rejectsInvalidEscapesControlCharactersAndUnterminatedStrings() {
        GradleException invalidEscape =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"\\q\"", "bad-esc.json"));
        assertTrue(invalidEscape.getMessage().contains("invalid escape sequence '\\q'"));

        GradleException truncatedUnicode =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"\\u12\"", "trunc-u.json"));
        assertTrue(truncatedUnicode.getMessage().contains("truncated Unicode escape"));

        GradleException nonHexUnicode =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"\\u12GZ\"", "non-hex.json"));
        assertTrue(nonHexUnicode.getMessage().contains("non-ASCII hex digit"));

        GradleException controlChar =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"line1\nline2\"", "ctrl.json"));
        assertTrue(controlChar.getMessage().contains("unescaped control character"));

        GradleException unterminated =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"abc", "unterminated.json"));
        assertTrue(unterminated.getMessage().contains("unterminated JSON string"));

        GradleException unterminatedEscape =
                assertThrows(GradleException.class, () -> StrictJsonParser.parse("\"abc\\", "unterminated-esc.json"));
        assertTrue(unterminatedEscape.getMessage().contains("unterminated escape sequence"));
    }

    @Test
    void rejectsMalformedNumbersLiteralsAndEmptyInput() {
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("", "empty.json"))
                .getMessage()
                .contains("unexpected end of JSON input"));
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("tru", "lit.json"))
                .getMessage()
                .contains("expected 'true'"));
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("-", "num1.json"))
                .getMessage()
                .contains("incomplete JSON number"));
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("1.", "num2.json"))
                .getMessage()
                .contains("expected digit after decimal point"));
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("1e+", "num3.json"))
                .getMessage()
                .contains("expected digit in exponent"));
        assertTrue(assertThrows(GradleException.class, () -> StrictJsonParser.parse("01", "leading-zero.json"))
                .getMessage()
                .contains("unexpected trailing content"));
        assertTrue(assertThrows(
                        GradleException.class,
                        () -> StrictJsonParser.parse("99999999999999999999999999999", "overflow.json"))
                .getMessage()
                .contains("invalid JSON number"));
    }
}
