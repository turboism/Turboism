package dev.turboism.adapter.cubism.optimization.modelinstances;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.ACC_ABSTRACT;
import static org.objectweb.asm.Opcodes.ACC_INTERFACE;
import static org.objectweb.asm.Opcodes.ACC_PUBLIC;
import static org.objectweb.asm.Opcodes.ALOAD;
import static org.objectweb.asm.Opcodes.ARETURN;
import static org.objectweb.asm.Opcodes.ATHROW;
import static org.objectweb.asm.Opcodes.DUP;
import static org.objectweb.asm.Opcodes.GETFIELD;
import static org.objectweb.asm.Opcodes.IFEQ;
import static org.objectweb.asm.Opcodes.INVOKESPECIAL;
import static org.objectweb.asm.Opcodes.IRETURN;
import static org.objectweb.asm.Opcodes.NEW;
import static org.objectweb.asm.Opcodes.RETURN;
import static org.objectweb.asm.Opcodes.V17;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;

class ModelInstanceCoalesceBridgeTest {

    private static final Object DOCUMENT = new Object();

    private static final class EditMode {
        private boolean editing;
        private Undo undo;
    }

    private static final class Undo {
        private int editCount;
    }

    private static final class Source {}

    private static class Host implements ModelInstanceCoalesceBridge.Host {
        private final EditMode edit = new EditMode();
        private Object document = DOCUMENT;

        @Override
        public Object document(final Object source) {
            return document;
        }

        @Override
        public Object editMode(final Object document) {
            return edit;
        }

        @Override
        public boolean editing(final Object editMode) {
            return edit.editing;
        }

        @Override
        public Object currentUndo(final Object editMode) {
            return edit.undo;
        }

        @Override
        public int editCount(final Object undo) {
            return ((Undo) undo).editCount;
        }

        @Override
        public Object editDocument(final Object editMode) {
            return document;
        }
    }

    private static final class FailingHost extends Host {
        @Override
        public Object document(final Object source) {
            throw new IllegalStateException("unavailable");
        }
    }

    private final Host host = new Host();
    private final ModelInstanceCoalesceBridge bridge = new ModelInstanceCoalesceBridge(host, runnable -> {});
    private final Source source = new Source();

    @BeforeEach
    void install() {
        bridge.install();
    }

    @AfterEach
    void close() {
        bridge.close();
        System.getProperties().remove(ModelInstanceCoalesceBridge.ENABLE_PROPERTY);
        ModelInstanceCoalesceBridge.setConfiguredDefault(true);
    }

    @Test
    void repeatedUpdatesInsideOneEditGroupAllRunForMultiObjectEdits() {
        begin(3);

        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);
        assertFalse(
                bridge.beforeUpdate(source),
                "multi-object inspector edits mutate sources under a fixed upfront undo count");
        bridge.afterUpdate(source);
        assertEquals(0L, bridge.snapshot().get("skipped"));
    }

    @Test
    void explicitMutationInvalidatesTheCommittedToken() {
        begin(3);
        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);

        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        ModelInstanceCoalesceBridge.invalidateCurrentThread();

        assertFalse(bridge.beforeUpdate(source), "an explicit mutation must force the next update to run");
    }

    @Test
    void committedGroupSuppressesThePostEndDuplicate() {
        final Undo undo = begin(5);
        assertFalse(bridge.beforeUpdate(source));
        bridge.afterUpdate(source);

        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        assertTrue(bridge.beforeUpdate(source), "the edit just committed at the same count");
        assertEquals(1L, bridge.snapshot().get("skipped"));
        assertEquals(1L, bridge.snapshot().get("committedTokens"));
    }

    @Test
    void theEventBoundaryEndsPostCommitCoalescing() {
        bridge.close();
        final java.util.List<Runnable> boundaries = new java.util.ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(1);
            scoped.beforeUpdate(source);
            scoped.afterUpdate(source);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertTrue(scoped.beforeUpdate(source));
            assertEquals(1, boundaries.size());
            boundaries.get(0).run();
            assertFalse(scoped.beforeUpdate(source), "the next event must not inherit the commit token");
        } finally {
            scoped.close();
        }
    }

    @Test
    void laterCommitOrUndoInvalidatesTheCommittedToken() {
        final Undo first = begin(2);
        bridge.beforeUpdate(source);
        bridge.afterUpdate(source);
        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;

        final Undo second = begin(1);
        bridge.beforeCommit(host.edit);
        bridge.afterCommit(host.edit);
        host.edit.editing = false;
        host.edit.undo = null;
        assertFalse(bridge.beforeUpdate(source), "a newer commit must republish");

        bridge.afterUpdate(source);
        bridge.invalidate();
        assertFalse(bridge.beforeUpdate(source), "undo/redo restore a different model state");
        assertTrue(first != second);
    }

    @Test
    void editsWithoutAGroupFallThroughToNative() {
        host.edit.editing = true;
        host.edit.undo = null;
        assertFalse(bridge.beforeUpdate(source));
        assertFalse(bridge.beforeUpdate(source));
        assertEquals(0L, bridge.snapshot().get("skipped"));
    }

    @Test
    void hostFailuresFallThroughToNative() {
        bridge.close();
        final ModelInstanceCoalesceBridge failing = new ModelInstanceCoalesceBridge(new FailingHost());
        failing.install();
        try {
            assertFalse(failing.beforeUpdate(source));
            assertEquals(1L, failing.snapshot().get("failures"));
        } finally {
            failing.close();
        }
    }

    @Test
    void inheritedIncrementIsNoLongerSkippedWithoutThePreference() {
        begin(1);
        bridge.beforeUpdate(source);
        bridge.afterUpdate(source);
        System.getProperties().put(ModelInstanceCoalesceBridge.ENABLE_PROPERTY, "false");
        ModelInstanceCoalesceBridge.refreshPreference();
        assertFalse(bridge.beforeUpdate(source), "disabled coalescing always runs native");
    }

    @Test
    void cachesPreferenceUntilRefreshedBySetConfiguredDefaultInstallOrRefreshPreference() {
        bridge.close();

        // 1. Property unset: configuredDefault governs preferenceEnabled immediately on update.
        System.clearProperty(ModelInstanceCoalesceBridge.ENABLE_PROPERTY);
        ModelInstanceCoalesceBridge.setConfiguredDefault(false);
        assertFalse(ModelInstanceCoalesceBridge.enabledByPreference());
        ModelInstanceCoalesceBridge.setConfiguredDefault(true);
        assertTrue(ModelInstanceCoalesceBridge.enabledByPreference());

        // 2. Dynamic property mutations remain cached until refreshPreference() or install() runs.
        System.setProperty(ModelInstanceCoalesceBridge.ENABLE_PROPERTY, "false");
        assertTrue(ModelInstanceCoalesceBridge.enabledByPreference());
        assertFalse(ModelInstanceCoalesceBridge.refreshPreference());
        assertFalse(ModelInstanceCoalesceBridge.enabledByPreference());

        // 3. install() refreshes cached preference from system properties set prior to installation.
        System.setProperty(ModelInstanceCoalesceBridge.ENABLE_PROPERTY, "true");
        assertFalse(ModelInstanceCoalesceBridge.enabledByPreference());
        final ModelInstanceCoalesceBridge fresh = new ModelInstanceCoalesceBridge(host, runnable -> {});
        try {
            fresh.install();
            assertTrue(ModelInstanceCoalesceBridge.enabledByPreference());

            // Hot path beforeUpdate() reads cached flag without querying System.getProperty.
            begin(1);
            assertFalse(fresh.beforeUpdate(source));
            fresh.afterUpdate(source);
            fresh.beforeCommit(host.edit);
            fresh.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;

            System.setProperty(ModelInstanceCoalesceBridge.ENABLE_PROPERTY, "false");
            assertTrue(
                    fresh.beforeUpdate(source),
                    "unrefreshed property change must not affect hot-path volatile preference read");
            assertFalse(ModelInstanceCoalesceBridge.refreshPreference());
            assertFalse(fresh.beforeUpdate(source), "refreshed disable must immediately take effect");
        } finally {
            fresh.close();
        }
    }

    @Test
    void installOccupiesAndCloseReleasesEverySlot() {
        bridge.close();
        final ModelInstanceCoalesceBridge installed = new ModelInstanceCoalesceBridge(host);
        try {
            installed.install();
            assertThrows(IllegalStateException.class, installed::install);
            assertTrue(System.getProperties().containsKey(ModelInstanceCoalesceBridge.UPDATE_CALLBACK_PROPERTY));
            assertTrue(System.getProperties().containsKey(ModelInstanceCoalesceBridge.INVALIDATE_CALLBACK_PROPERTY));
            assertEquals(
                    Map.of(
                            "updates", 0L,
                            "skipped", 0L,
                            "committedTokens", 0L,
                            "invalidations", 0L,
                            "failures", 0L),
                    installed.snapshot());
        } finally {
            installed.close();
        }
        assertFalse(System.getProperties().containsKey(ModelInstanceCoalesceBridge.UPDATE_CALLBACK_PROPERTY));
        assertFalse(System.getProperties().containsKey(ModelInstanceCoalesceBridge.STATS_PROPERTY));
    }

    @Test
    void eventBoundaryClearsMatchingLastExecutedToken() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(2);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            assertTrue(scoped.hasLastExecuted());

            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;

            assertEquals(1, boundaries.size());
            boundaries.get(0).run();

            assertFalse(
                    scoped.hasLastExecuted(),
                    "clearing the scheduled commit boundary must also clear the matching lastExecuted token");
            assertFalse(scoped.beforeUpdate(source));
        } finally {
            scoped.close();
        }
    }

    @Test
    void staleEventBoundaryPreservesNewerLastExecutedToken() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            final Undo first = begin(1);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertEquals(1, boundaries.size());

            // A newer edit executes before the first commit's EDT boundary runs.
            final Undo second = begin(2);
            assertFalse(scoped.beforeUpdate(source));
            scoped.afterUpdate(source);
            assertTrue(first != second);

            boundaries.get(0).run();
            assertTrue(
                    scoped.hasLastExecuted(),
                    "an older boundary callback must not clear a newer edit's lastExecuted token");

            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;

            assertTrue(
                    scoped.beforeUpdate(source), "the newer edit must still coalesce its post-commit duplicate update");
            assertEquals(2, boundaries.size());
            boundaries.get(1).run();
            assertFalse(scoped.hasLastExecuted());
        } finally {
            scoped.close();
        }
    }

    @Test
    void committedEditDoesNotPinClosedDocumentOrUndoGroup() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            final List<WeakReference<Object>> refs = recordEdit(scoped, true);
            assertEquals(1, boundaries.size());

            awaitCollection(refs.get(0));
            awaitCollection(refs.get(1));
            assertNull(refs.get(0).get(), "committed token must not pin a closed document");
            assertNull(refs.get(1).get(), "committed token must not pin its undo group");

            boundaries.get(0).run();
            assertFalse(scoped.hasLastExecuted());
        } finally {
            scoped.close();
        }
    }

    @Test
    void canceledEditDoesNotPinClosedDocumentOrUndoGroup() {
        final List<WeakReference<Object>> refs = recordEdit(bridge, false);
        assertTrue(bridge.hasLastExecuted());

        awaitCollection(refs.get(0));
        awaitCollection(refs.get(1));
        assertNull(refs.get(0).get(), "uncommitted lastExecuted token must not pin a closed document");
        assertNull(refs.get(1).get(), "uncommitted lastExecuted token must not pin its undo group");
    }

    @Test
    void eventBoundaryClearsLastExecutedWhenItsReferentsAreCleared() {
        bridge.close();
        final List<Runnable> boundaries = new ArrayList<>();
        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(host, boundaries::add);
        scoped.install();
        try {
            begin(1);
            scoped.beforeCommit(host.edit);
            scoped.afterCommit(host.edit);
            host.edit.editing = false;
            host.edit.undo = null;
            assertEquals(1, boundaries.size());

            final List<WeakReference<Object>> staleRefs = recordEdit(scoped, false);
            assertTrue(scoped.hasLastExecuted());
            awaitCollection(staleRefs.get(0));
            awaitCollection(staleRefs.get(1));

            boundaries.get(0).run();
            assertFalse(
                    scoped.hasLastExecuted(),
                    "a boundary callback must drop a lastExecuted token whose weak referents have cleared");
        } finally {
            scoped.close();
        }
    }

    @Test
    void sameRejectsClearedWeakReferences() {
        final Object doc = new Object();
        final Object group = new Object();
        final ModelInstanceCoalesceBridge.Token liveLeft = new ModelInstanceCoalesceBridge.Token(doc, group, 3);
        final ModelInstanceCoalesceBridge.Token liveRight = new ModelInstanceCoalesceBridge.Token(doc, group, 3);
        assertTrue(ModelInstanceCoalesceBridge.same(liveLeft, liveRight));

        final ModelInstanceCoalesceBridge.Token clearedBothLeft = new ModelInstanceCoalesceBridge.Token(null, null, 3);
        final ModelInstanceCoalesceBridge.Token clearedBothRight = new ModelInstanceCoalesceBridge.Token(null, null, 3);
        assertFalse(
                ModelInstanceCoalesceBridge.same(clearedBothLeft, clearedBothRight),
                "two cleared tokens must not match via null == null");

        final ModelInstanceCoalesceBridge.Token clearedDocLeft = new ModelInstanceCoalesceBridge.Token(null, group, 3);
        final ModelInstanceCoalesceBridge.Token clearedDocRight = new ModelInstanceCoalesceBridge.Token(null, group, 3);
        assertFalse(ModelInstanceCoalesceBridge.same(clearedDocLeft, clearedDocRight));

        final ModelInstanceCoalesceBridge.Token clearedGroupLeft = new ModelInstanceCoalesceBridge.Token(doc, null, 3);
        final ModelInstanceCoalesceBridge.Token clearedGroupRight = new ModelInstanceCoalesceBridge.Token(doc, null, 3);
        assertFalse(ModelInstanceCoalesceBridge.same(clearedGroupLeft, clearedGroupRight));

        assertFalse(ModelInstanceCoalesceBridge.same(liveLeft, clearedBothRight));
        assertFalse(ModelInstanceCoalesceBridge.same(null, liveRight));
        assertFalse(ModelInstanceCoalesceBridge.same(liveLeft, null));
    }

    private List<WeakReference<Object>> recordEdit(final ModelInstanceCoalesceBridge target, final boolean commit) {
        final Object ephemeralDoc = new Object();
        final Undo ephemeralUndo = new Undo();
        ephemeralUndo.editCount = 4;
        host.document = ephemeralDoc;
        host.edit.editing = true;
        host.edit.undo = ephemeralUndo;

        assertFalse(target.beforeUpdate(source));
        target.afterUpdate(source);
        if (commit) {
            target.beforeCommit(host.edit);
            target.afterCommit(host.edit);
        }

        host.edit.editing = false;
        host.edit.undo = null;
        host.document = DOCUMENT;
        return List.of(new WeakReference<>(ephemeralDoc), new WeakReference<>(ephemeralUndo));
    }

    private static void awaitCollection(final WeakReference<Object> reference) {
        for (int attempt = 0; attempt < 60 && reference.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(10);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    @Test
    void reflectiveHostInvokesAllExactMethodHandlesThroughCoalescingLifecycle() throws Exception {
        bridge.close();
        final SyntheticHostFixture fixture = SyntheticHostFixture.create();
        final ModelInstanceCoalesceBridge.ReflectiveHost reflective =
                ModelInstanceCoalesceBridge.ReflectiveHost.resolve(fixture.loader);

        assertSame(fixture.document, reflective.document(fixture.source));
        assertSame(fixture.editMode, reflective.editMode(fixture.document));
        assertFalse(reflective.editing(fixture.editMode));
        assertNull(reflective.currentUndo(fixture.editMode));
        assertSame(fixture.document, reflective.editDocument(fixture.editMode));

        fixture.setEditing(true);
        fixture.setUndo(fixture.undo, 7);
        assertTrue(reflective.editing(fixture.editMode));
        assertSame(fixture.undo, reflective.currentUndo(fixture.editMode));
        assertEquals(7, reflective.editCount(fixture.undo));

        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(reflective, runnable -> {});
        scoped.install();
        try {
            assertFalse(scoped.beforeUpdate(fixture.source));
            scoped.afterUpdate(fixture.source);

            scoped.beforeCommit(fixture.editMode);
            scoped.afterCommit(fixture.editMode);
            fixture.setEditing(false);
            fixture.setUndo(null, 7);

            assertTrue(
                    scoped.beforeUpdate(fixture.source),
                    "ReflectiveHost invokeExact path must coalesce the post-commit duplicate update");
            assertEquals(1L, scoped.snapshot().get("skipped"));
            assertEquals(1L, scoped.snapshot().get("committedTokens"));
            assertEquals(0L, scoped.snapshot().get("failures"));
        } finally {
            scoped.close();
        }
    }

    @Test
    void reflectiveHostWrapsNonFatalHostExceptionsAndFallsBackToNative() throws Exception {
        bridge.close();
        final SyntheticHostFixture fixture = SyntheticHostFixture.create();
        final ModelInstanceCoalesceBridge.ReflectiveHost reflective =
                ModelInstanceCoalesceBridge.ReflectiveHost.resolve(fixture.loader);

        fixture.setFailDocument(true);
        final IllegalStateException refFailure =
                assertThrows(IllegalStateException.class, () -> reflective.document(fixture.source));
        assertInstanceOf(IllegalArgumentException.class, refFailure.getCause());

        fixture.setFailDocument(false);
        fixture.setFailEditing(true);
        final IllegalStateException flagFailure =
                assertThrows(IllegalStateException.class, () -> reflective.editing(fixture.editMode));
        assertInstanceOf(IllegalArgumentException.class, flagFailure.getCause());

        fixture.setFailEditing(false);
        fixture.setFailEditCount(true);
        final IllegalStateException countFailure =
                assertThrows(IllegalStateException.class, () -> reflective.editCount(fixture.undo));
        assertInstanceOf(IllegalArgumentException.class, countFailure.getCause());

        final ModelInstanceCoalesceBridge scoped = new ModelInstanceCoalesceBridge(reflective, runnable -> {});
        scoped.install();
        try {
            fixture.setEditing(true);
            fixture.setUndo(fixture.undo, 4);
            assertFalse(scoped.beforeUpdate(fixture.source));
            assertEquals(1L, scoped.snapshot().get("failures"));

            scoped.beforeCommit(fixture.editMode);
            assertEquals(2L, scoped.snapshot().get("failures"));

            assertFalse(scoped.beforeUpdate(null));
            assertEquals(3L, scoped.snapshot().get("failures"));
        } finally {
            scoped.close();
        }
    }

    private Undo begin(final int editCount) {
        final Undo undo = new Undo();
        undo.editCount = editCount;
        host.edit.editing = true;
        host.edit.undo = undo;
        return undo;
    }

    private static final class SyntheticHostFixture {
        private static final String IDOCUMENT = "com/live2d/cubism/doc/IDocument";
        private static final String GROUP_UNDO = "com/live2d/undo/GroupUndo";
        private static final String AC_EDIT_MODE = ModelInstanceCoalesceTarget.EDIT_MODE_OWNER;
        private static final String EDIT_MODE_BASE = "com/live2d/cubism/doc/modeling/CModelingEditMode_Base";
        private static final String DOCUMENT_TYPE = "com/live2d/cubism/doc/modeling/CModelingDocument";
        private static final String SOURCE_TYPE = ModelInstanceCoalesceTarget.SOURCE_OWNER;

        private final ChildLoader loader;
        private final Object source;
        private final Object document;
        private final Object editMode;
        private final Object undo;

        private SyntheticHostFixture(
                final ChildLoader loader,
                final Object source,
                final Object document,
                final Object editMode,
                final Object undo) {
            this.loader = loader;
            this.source = source;
            this.document = document;
            this.editMode = editMode;
            this.undo = undo;
        }

        static SyntheticHostFixture create() throws Exception {
            final ChildLoader loader = new ChildLoader();
            loader.define(IDOCUMENT, interfaceBytes(IDOCUMENT));
            final Class<?> undoClass = loader.define(GROUP_UNDO, groupUndoBytes());
            final Class<?> editModeClass = loader.define(AC_EDIT_MODE, acEditModeBytes());
            final Class<?> editModeBaseClass =
                    loader.define(EDIT_MODE_BASE, subclassBytes(EDIT_MODE_BASE, AC_EDIT_MODE));
            final Class<?> documentClass = loader.define(DOCUMENT_TYPE, documentBytes());
            final Class<?> sourceClass = loader.define(SOURCE_TYPE, sourceBytes());

            final Object undo = undoClass.getDeclaredConstructor().newInstance();
            final Object editMode = editModeBaseClass.getDeclaredConstructor().newInstance();
            final Object document = documentClass.getDeclaredConstructor().newInstance();
            final Object source = sourceClass.getDeclaredConstructor().newInstance();

            editModeClass.getField("doc").set(editMode, document);
            documentClass.getField("editMode").set(document, editMode);
            sourceClass.getField("doc").set(source, document);

            return new SyntheticHostFixture(loader, source, document, editMode, undo);
        }

        void setEditing(final boolean value) throws Exception {
            editMode.getClass().getField("editing").setBoolean(editMode, value);
        }

        void setUndo(final Object undoValue, final int count) throws Exception {
            editMode.getClass().getField("undo").set(editMode, undoValue);
            undo.getClass().getField("editCount").setInt(undo, count);
        }

        void setFailDocument(final boolean fail) throws Exception {
            source.getClass().getField("fail").setBoolean(source, fail);
        }

        void setFailEditing(final boolean fail) throws Exception {
            editMode.getClass().getField("failEditing").setBoolean(editMode, fail);
        }

        void setFailEditCount(final boolean fail) throws Exception {
            undo.getClass().getField("fail").setBoolean(undo, fail);
        }

        private static byte[] interfaceBytes(final String name) {
            final ClassWriter writer = new ClassWriter(0);
            writer.visit(V17, ACC_PUBLIC | ACC_INTERFACE | ACC_ABSTRACT, name, null, "java/lang/Object", null);
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static byte[] subclassBytes(final String name, final String superName) {
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            writer.visit(V17, ACC_PUBLIC, name, null, superName, null);
            addDefaultConstructor(writer, superName);
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static byte[] groupUndoBytes() {
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            writer.visit(V17, ACC_PUBLIC, GROUP_UNDO, null, "java/lang/Object", null);
            writer.visitField(ACC_PUBLIC, "editCount", "I", null, null).visitEnd();
            writer.visitField(ACC_PUBLIC, "fail", "Z", null, null).visitEnd();
            addDefaultConstructor(writer, "java/lang/Object");
            addGuardedGetter(writer, GROUP_UNDO, "getEditCount", "()I", "fail", "editCount", "I", IRETURN);
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static byte[] acEditModeBytes() {
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            writer.visit(V17, ACC_PUBLIC, AC_EDIT_MODE, null, "java/lang/Object", null);
            writer.visitField(ACC_PUBLIC, "editing", "Z", null, null).visitEnd();
            writer.visitField(ACC_PUBLIC, "failEditing", "Z", null, null).visitEnd();
            writer.visitField(ACC_PUBLIC, "undo", "L" + GROUP_UNDO + ";", null, null)
                    .visitEnd();
            writer.visitField(ACC_PUBLIC, "doc", "L" + IDOCUMENT + ";", null, null)
                    .visitEnd();
            addDefaultConstructor(writer, "java/lang/Object");
            addGuardedGetter(writer, AC_EDIT_MODE, "isEditing", "()Z", "failEditing", "editing", "Z", IRETURN);
            addSimpleGetter(
                    writer, AC_EDIT_MODE, "getCurrentUndo", "()L" + GROUP_UNDO + ";", "undo", "L" + GROUP_UNDO + ";");
            addSimpleGetter(writer, AC_EDIT_MODE, "getDoc", "()L" + IDOCUMENT + ";", "doc", "L" + IDOCUMENT + ";");
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static byte[] documentBytes() {
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            writer.visit(V17, ACC_PUBLIC, DOCUMENT_TYPE, null, "java/lang/Object", new String[] {IDOCUMENT});
            writer.visitField(ACC_PUBLIC, "editMode", "L" + EDIT_MODE_BASE + ";", null, null)
                    .visitEnd();
            addDefaultConstructor(writer, "java/lang/Object");
            addSimpleGetter(
                    writer,
                    DOCUMENT_TYPE,
                    "getCurrentEditMode",
                    "()L" + EDIT_MODE_BASE + ";",
                    "editMode",
                    "L" + EDIT_MODE_BASE + ";");
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static byte[] sourceBytes() {
            final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            writer.visit(V17, ACC_PUBLIC, SOURCE_TYPE, null, "java/lang/Object", null);
            writer.visitField(ACC_PUBLIC, "doc", "L" + DOCUMENT_TYPE + ";", null, null)
                    .visitEnd();
            writer.visitField(ACC_PUBLIC, "fail", "Z", null, null).visitEnd();
            addDefaultConstructor(writer, "java/lang/Object");
            addGuardedGetter(
                    writer,
                    SOURCE_TYPE,
                    "getDocument",
                    "()L" + DOCUMENT_TYPE + ";",
                    "fail",
                    "doc",
                    "L" + DOCUMENT_TYPE + ";",
                    ARETURN);
            writer.visitEnd();
            return writer.toByteArray();
        }

        private static void addDefaultConstructor(final ClassWriter writer, final String superName) {
            final MethodVisitor init = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(ALOAD, 0);
            init.visitMethodInsn(INVOKESPECIAL, superName, "<init>", "()V", false);
            init.visitInsn(RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
        }

        private static void addSimpleGetter(
                final ClassWriter writer,
                final String owner,
                final String name,
                final String descriptor,
                final String fieldName,
                final String fieldDescriptor) {
            final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, name, descriptor, null, null);
            mv.visitCode();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, owner, fieldName, fieldDescriptor);
            mv.visitInsn(ARETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static void addGuardedGetter(
                final ClassWriter writer,
                final String owner,
                final String name,
                final String descriptor,
                final String failField,
                final String valueField,
                final String valueDescriptor,
                final int returnOpcode) {
            final MethodVisitor mv = writer.visitMethod(ACC_PUBLIC, name, descriptor, null, null);
            mv.visitCode();
            final Label ok = new Label();
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, owner, failField, "Z");
            mv.visitJumpInsn(IFEQ, ok);
            mv.visitTypeInsn(NEW, "java/lang/IllegalArgumentException");
            mv.visitInsn(DUP);
            mv.visitLdcInsn(name + " failed");
            mv.visitMethodInsn(
                    INVOKESPECIAL, "java/lang/IllegalArgumentException", "<init>", "(Ljava/lang/String;)V", false);
            mv.visitInsn(ATHROW);
            mv.visitLabel(ok);
            mv.visitVarInsn(ALOAD, 0);
            mv.visitFieldInsn(GETFIELD, owner, valueField, valueDescriptor);
            mv.visitInsn(returnOpcode);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }

        private static final class ChildLoader extends ClassLoader {
            ChildLoader() {
                super(ModelInstanceCoalesceBridgeTest.class.getClassLoader());
            }

            Class<?> define(final String internalName, final byte[] bytes) {
                return defineClass(internalName.replace('/', '.'), bytes, 0, bytes.length);
            }
        }
    }
}
