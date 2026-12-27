package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.File;
import java.lang.ref.WeakReference;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

final class CubismModelIdentityTest {

    private static final String SHARED_TEMPLATE_GUID = "41f72ac0-bd7f-4431-8011-be1ee7131e8a";

    private static final class FakeDocument {
        private volatile File file;

        private FakeDocument(final File file) {
            this.file = file;
        }

        public File getFile() {
            return file;
        }

        void setFile(final File nextFile) {
            this.file = nextFile;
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

    private static final class CountingFile extends File {
        private final AtomicInteger pathNormalizations = new AtomicInteger();

        private CountingFile(final String pathname) {
            super(pathname);
        }

        @Override
        public Path toPath() {
            pathNormalizations.incrementAndGet();
            return super.toPath();
        }

        @Override
        public String getAbsolutePath() {
            pathNormalizations.incrementAndGet();
            return super.getAbsolutePath();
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
        assertEquals(
                SHARED_TEMPLATE_GUID, CubismModelIdentity.resolveForModelSource(new Object(), SHARED_TEMPLATE_GUID));
    }

    @Test
    void cachesRepeatedLookupsWithoutRehashingAndInvalidatesOnSaveAndSaveAs() {
        final FakeDocument document = new FakeDocument(null);
        final FakeModelSource source = new FakeModelSource(document);

        final String unsavedKey = CubismModelIdentity.resolveForModelSource(source, SHARED_TEMPLATE_GUID);
        assertTrue(CubismModelIdentity.isUnsaved(unsavedKey));
        assertEquals(unsavedKey, CubismModelIdentity.scopedKey(SHARED_TEMPLATE_GUID, null, source));
        assertEquals(unsavedKey, CubismModelIdentity.resolveForDocument(document, source, SHARED_TEMPLATE_GUID));

        // First save: unsaved -> saved file path must immediately invalidate cached unsaved key.
        final CountingFile firstSave = new CountingFile("models/first-save.cmo3");
        document.setFile(firstSave);
        final String firstSavedKey = CubismModelIdentity.resolveForModelSource(source, SHARED_TEMPLATE_GUID);
        assertFalse(CubismModelIdentity.isUnsaved(firstSavedKey));
        assertNotEquals(unsavedKey, firstSavedKey);
        assertEquals(1, firstSave.pathNormalizations.get());
        assertEquals(
                CubismModelIdentity.scopedKey(SHARED_TEMPLATE_GUID, new File("models/first-save.cmo3"), source),
                firstSavedKey);

        // Repeated calls with unchanged File must hit cache without normalizing path or hashing again.
        for (int i = 0; i < 20; i++) {
            assertEquals(firstSavedKey, CubismModelIdentity.resolveForDocument(document, source, SHARED_TEMPLATE_GUID));
            assertEquals(firstSavedKey, CubismModelIdentity.resolveForModelSource(source, SHARED_TEMPLATE_GUID));
        }
        assertEquals(1, firstSave.pathNormalizations.get());

        // Save As: path change must immediately invalidate cache and produce a distinct hash key.
        final CountingFile savedAs = new CountingFile("models/saved-as-copy.cmo3");
        document.setFile(savedAs);
        final String savedAsKey = CubismModelIdentity.resolveForDocument(document, source, SHARED_TEMPLATE_GUID);
        assertNotEquals(firstSavedKey, savedAsKey);
        assertEquals(1, savedAs.pathNormalizations.get());
        assertEquals(
                CubismModelIdentity.scopedKey(SHARED_TEMPLATE_GUID, new File("models/saved-as-copy.cmo3"), source),
                savedAsKey);

        for (int i = 0; i < 20; i++) {
            assertEquals(savedAsKey, CubismModelIdentity.resolveForModelSource(source, SHARED_TEMPLATE_GUID));
        }
        assertEquals(1, savedAs.pathNormalizations.get());
    }

    @Test
    void weakDocumentCacheDoesNotPreventDocumentGarbageCollection() {
        final WeakReference<FakeDocument> documentRef = resolveEphemeralDocument();
        for (int attempt = 0; attempt < 50 && documentRef.get() != null; attempt++) {
            System.gc();
            CubismModelIdentity.documentCacheSizeForTest();
            try {
                Thread.sleep(10L);
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(documentRef.get(), "Weak document identity cache must not retain closed documents");
        assertTrue(CubismModelIdentity.documentCacheSizeForTest() >= 0);
    }

    private static WeakReference<FakeDocument> resolveEphemeralDocument() {
        final FakeDocument ephemeral = new FakeDocument(new File("models/ephemeral-gc-check.cmo3"));
        final String key = CubismModelIdentity.resolveForDocument(ephemeral, null, SHARED_TEMPLATE_GUID);
        assertFalse(key.isBlank());
        return new WeakReference<>(ephemeral);
    }
}
