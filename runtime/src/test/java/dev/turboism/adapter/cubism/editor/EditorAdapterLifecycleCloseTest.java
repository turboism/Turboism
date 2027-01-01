package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.adapter.cubism.editor.bridge.NativeParameterControllerBridge;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectWriteAccess;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationModelReplacementService;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationTimelineAccess;
import dev.turboism.adapter.cubism.editor.timeline.GeneratedEditorTimelineCallSites;
import dev.turboism.adapter.cubism.editor.timeline.TimelineCloseTestBridge;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class EditorAdapterLifecycleCloseTest {

    private static VerifiedMemberResolver emptyResolver() {
        return TestVerifiedResolvers.create(
                "editor-model",
                Set.of("test.lifecycle"),
                List.of(StaticSelector.method(
                        "test.lifecycle.noop",
                        "java/lang/Object",
                        "toString",
                        "()Ljava/lang/String;",
                        StaticSelector.ACCESS_PUBLIC)),
                EditorAdapterLifecycleCloseTest.class.getClassLoader());
    }

    @Test
    void nativeParameterControllerBridgeFailsClosedAfterClose() throws Exception {
        final NativeParameterControllerBridge bridge = new NativeParameterControllerBridge(emptyResolver());
        bridge.close();
        bridge.close();

        final Method handles = NativeParameterControllerBridge.class.getDeclaredMethod("handles");
        handles.setAccessible(true);
        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> handles.invoke(bridge));
        assertThrows(IllegalStateException.class, () -> {
            throw thrown.getCause();
        });
    }

    @Test
    void editorTimelineAccessCoreFailsClosedAfterClose() throws Exception {
        final AutoCloseable core = TimelineCloseTestBridge.newTimelineAccessCore(
                emptyResolver(), (id, model) -> {}, "model-1", new Object());
        core.close();
        core.close();

        assertThrows(IllegalStateException.class, () -> TimelineCloseTestBridge.handlesOf(core));
    }

    @Test
    void editorObjectWriteAccessFailsClosedAfterClose() throws Exception {
        final EditorObjectWriteAccess access =
                new EditorObjectWriteAccess(emptyResolver(), null, null, null, null, null);
        access.close();
        access.close();

        final Method handles = EditorObjectWriteAccess.class.getDeclaredMethod("handles");
        handles.setAccessible(true);
        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> handles.invoke(access));
        assertThrows(IllegalStateException.class, () -> {
            throw thrown.getCause();
        });
    }

    @Test
    void editorObjectHierarchyEditAccessFailsClosedAfterClose() throws Exception {
        final EditorObjectHierarchyEditAccess access =
                new EditorObjectHierarchyEditAccess(emptyResolver(), (id, model) -> {});
        access.close();
        access.close();

        final Method handles = EditorObjectHierarchyEditAccess.class.getDeclaredMethod("handles");
        handles.setAccessible(true);
        final InvocationTargetException thrown =
                assertThrows(InvocationTargetException.class, () -> handles.invoke(access));
        assertThrows(IllegalStateException.class, () -> {
            throw thrown.getCause();
        });
    }

    @Test
    void editorDocumentReadAccessCloseFailsSharedTimelineHandlesClosed() throws Exception {
        final EditorDocumentReadAccess documentAccess =
                new EditorDocumentReadAccess(emptyResolver(), (id, model) -> {});
        final Method timelineHandles = EditorDocumentReadAccess.class.getDeclaredMethod("timelineHandles");
        timelineHandles.setAccessible(true);
        final EditorAnimationTimelineAccess timelineAccess = TimelineCloseTestBridge.newTimelineAccess(
                emptyResolver(), (id, model) -> {}, "model-1", new Object(), () -> {
                    try {
                        return (GeneratedEditorTimelineCallSites) timelineHandles.invoke(documentAccess);
                    } catch (InvocationTargetException e) {
                        if (e.getCause() instanceof RuntimeException runtime) {
                            throw runtime;
                        }
                        throw new RuntimeException(e.getCause());
                    } catch (ReflectiveOperationException e) {
                        throw new RuntimeException(e);
                    }
                });

        documentAccess.close();

        final Object core = TimelineCloseTestBridge.coreOf(timelineAccess);
        assertThrows(IllegalStateException.class, () -> TimelineCloseTestBridge.handlesOf(core));
    }

    @Test
    void replacementServiceCloseClosesStandaloneCoreAndLeavesBorrowedCoreOpen() throws Exception {
        final EditorAnimationModelReplacementService standalone =
                new EditorAnimationModelReplacementService(emptyResolver());
        final Object standaloneCore = TimelineCloseTestBridge.coreOf(standalone);

        standalone.close();
        assertThrows(IllegalStateException.class, () -> TimelineCloseTestBridge.handlesOf(standaloneCore));

        final AutoCloseable borrowedCore = TimelineCloseTestBridge.newTimelineAccessCore(
                emptyResolver(), (id, model) -> {}, "model-1", new Object());
        final EditorAnimationModelReplacementService borrowed =
                TimelineCloseTestBridge.newBorrowedReplacementService(borrowedCore);
        borrowed.close();
        assertDoesNotThrow(() -> {
            // Borrowed core must remain unclosed; calling handles() on an empty resolver only binds
            // optional handles (none throw IllegalStateException).
            TimelineCloseTestBridge.handlesOf(borrowedCore).close();
        });
        borrowedCore.close();
    }
}
