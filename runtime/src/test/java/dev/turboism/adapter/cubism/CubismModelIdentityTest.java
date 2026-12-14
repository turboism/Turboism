package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import org.junit.jupiter.api.Test;

final class CubismModelIdentityTest {

    private static final String SHARED_TEMPLATE_GUID = "41f72ac0-bd7f-4431-8011-be1ee7131e8a";

    private static final class FakeDocument {
        private final File file;

        private FakeDocument(final File file) {
            this.file = file;
        }

        public File getFile() {
            return file;
        }
    }

    private static final class FakeModelSource {
        private final FakeDocument document;

        private FakeModelSource(final FakeDocument document) {
            this.document = document;
        }

        public FakeDocument getDocument() {
            return document;
        }
    }

    @Test
    void separatesTwoProjectsCopiedFromTheSameTemplateAndStaysStableAcrossRestarts() {
        final File templateFile = new File("models/template-2026.cmo3");
        final File derivedFile = new File("models/character-0.cmo3");
        final FakeModelSource templateSource = new FakeModelSource(new FakeDocument(templateFile));
        final FakeModelSource derivedSource = new FakeModelSource(new FakeDocument(derivedFile));

        final String templateKey = CubismModelIdentity.resolveForModelSource(templateSource, SHARED_TEMPLATE_GUID);
        final String derivedKey = CubismModelIdentity.resolveForModelSource(derivedSource, SHARED_TEMPLATE_GUID);

        assertNotEquals(templateKey, derivedKey);
        assertFalse(CubismModelIdentity.isUnsaved(templateKey));
        assertFalse(CubismModelIdentity.isUnsaved(derivedKey));
        assertEquals(
                derivedKey,
                CubismModelIdentity.resolveForModelSource(
                        new FakeModelSource(new FakeDocument(new File("models/./character-0.cmo3"))),
                        SHARED_TEMPLATE_GUID));
    }

    @Test
    void separatesUnsavedDocumentsAndPreservesRawGuidForDoublesWithoutGetFile() {
        final FakeModelSource unsavedA = new FakeModelSource(new FakeDocument(null));
        final FakeModelSource unsavedB = new FakeModelSource(new FakeDocument(null));

        final String keyA = CubismModelIdentity.resolveForModelSource(unsavedA, SHARED_TEMPLATE_GUID);
        final String keyB = CubismModelIdentity.resolveForModelSource(unsavedB, SHARED_TEMPLATE_GUID);

        assertNotEquals(keyA, keyB);
        assertTrue(CubismModelIdentity.isUnsaved(keyA));
        assertTrue(CubismModelIdentity.isUnsaved(keyB));
        assertEquals(
                SHARED_TEMPLATE_GUID,
                CubismModelIdentity.resolveForDocument(new Object(), new Object(), SHARED_TEMPLATE_GUID));
    }
}
