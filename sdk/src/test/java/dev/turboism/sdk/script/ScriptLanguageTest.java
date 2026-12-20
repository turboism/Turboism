package dev.turboism.sdk.script;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class ScriptLanguageTest {

    @Test
    void resolvesPythonFromWireIdAndEnumName() {
        assertEquals("py", ScriptLanguage.PYTHON.id());
        assertEquals(ScriptLanguage.PYTHON, ScriptLanguage.fromId("py"));
        assertEquals(ScriptLanguage.PYTHON, ScriptLanguage.fromId("PY"));
        assertEquals(ScriptLanguage.PYTHON, ScriptLanguage.fromId("python"));
        assertEquals(ScriptLanguage.PYTHON, ScriptLanguage.fromId("PYTHON"));
    }

    @Test
    void rejectsRetiredJavascriptAndUnknownIds() {
        assertThrows(IllegalArgumentException.class, () -> ScriptLanguage.fromId("js"));
        assertThrows(IllegalArgumentException.class, () -> ScriptLanguage.fromId("javascript"));
        assertThrows(IllegalArgumentException.class, () -> ScriptLanguage.fromId("ruby"));
    }
}
