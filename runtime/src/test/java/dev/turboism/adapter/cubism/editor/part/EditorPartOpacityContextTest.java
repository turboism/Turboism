package dev.turboism.adapter.cubism.editor.part;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.part.EditorPartOpacityAccess.PartBinding;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.PartId;
import java.lang.reflect.Modifier;
import java.util.List;
import org.junit.jupiter.api.Test;

final class EditorPartOpacityContextTest {

    @Test
    void partOpacityCollaboratorsUseFlatCompositionWithoutImplementationInheritance() {
        final List<Class<?>> collaborators = List.of(
                EditorPartOpacityAccess.class,
                EditorPartOpacityContext.class,
                EditorPartOpacityReadSupport.class,
                EditorPartOpacityWriteOps.class,
                EditorPartOpacityKeyframeSync.class);
        for (final Class<?> type : collaborators) {
            assertEquals(Object.class, type.getSuperclass(), type.getSimpleName() + " must extend Object");
            assertTrue(Modifier.isFinal(type.getModifiers()), type.getSimpleName() + " must be final");
        }
    }

    @Test
    void partIndexMatchesByReferenceIdentityAndRejectsMissingSource() {
        final Object firstSource = new Object();
        final Object secondSource = new Object();
        final List<PartBinding> parts = List.of(
                new PartBinding(new PartId("PartA"), firstSource, new Object()),
                new PartBinding(new PartId("PartB"), secondSource, new Object()));

        assertEquals(0, EditorPartOpacityReadSupport.partIndex(parts, firstSource));
        assertEquals(1, EditorPartOpacityReadSupport.partIndex(parts, secondSource));
        assertThrows(IllegalStateException.class, () -> EditorPartOpacityReadSupport.partIndex(parts, new Object()));
    }

    @Test
    void requireColorChannelsRejectsNonFiniteComponents() {
        EditorPartOpacityContext.requireColorChannels(new Color(0.5f, 0.25f, 0.75f, 1.0f));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorPartOpacityContext.requireColorChannels(new Color(Float.NaN, 0f, 0f, 1f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorPartOpacityContext.requireColorChannels(new Color(0f, Float.POSITIVE_INFINITY, 0f, 1f)));
    }

    @Test
    void helperValidatorsEnforceExpectedTypes() {
        final List<String> items = List.of("a", "b");
        assertEquals(items, EditorPartOpacityContext.list(items, "items"));
        assertThrows(IllegalStateException.class, () -> EditorPartOpacityContext.list("not-a-list", "items"));
        assertEquals("ok", EditorPartOpacityContext.text("ok", "label"));
        assertThrows(IllegalStateException.class, () -> EditorPartOpacityContext.text(42, "label"));
        final Object source = new Object();
        final Object part = new Object();
        final PartBinding binding = new PartBinding(new PartId("Part01"), source, part);
        assertSame(source, binding.source());
        assertSame(part, binding.part());
    }
}
