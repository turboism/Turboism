package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.reflect.Field;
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
    void editorTimelineAccessCoreFailsClosedAfterClose() {
        final EditorTimelineAccessCore core =
                new EditorTimelineAccessCore(emptyResolver(), (id, model) -> {}, "model-1", new Object(), null);
        core.close();
        core.close();

        assertThrows(IllegalStateException.class, core::handles);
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
        final EditorAnimationTimelineAccess timelineAccess = new EditorAnimationTimelineAccess(
                emptyResolver(), (id, model) -> {}, "model-1", new Object(), null, () -> {
                    try {
                        return (EditorTimelineCallSites) timelineHandles.invoke(documentAccess);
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

        final Field coreField = EditorAnimationTimelineAccess.class.getDeclaredField("core");
        coreField.setAccessible(true);
        final EditorTimelineAccessCore core = (EditorTimelineAccessCore) coreField.get(timelineAccess);
        assertThrows(IllegalStateException.class, core::handles);
    }

    @Test
    void replacementServiceCloseClosesStandaloneCoreAndLeavesBorrowedCoreOpen() throws Exception {
        final EditorAnimationModelReplacementService standalone =
                new EditorAnimationModelReplacementService(emptyResolver());
        final Field coreField = EditorAnimationModelReplacementService.class.getDeclaredField("core");
        coreField.setAccessible(true);
        final EditorTimelineAccessCore standaloneCore = (EditorTimelineAccessCore) coreField.get(standalone);

        standalone.close();
        assertThrows(IllegalStateException.class, standaloneCore::handles);

        final EditorTimelineAccessCore borrowedCore =
                new EditorTimelineAccessCore(emptyResolver(), (id, model) -> {}, "model-1", new Object(), null);
        final EditorAnimationModelReplacementService borrowed =
                new EditorAnimationModelReplacementService(borrowedCore);
        borrowed.close();
        assertDoesNotThrow(() -> {
            // Borrowed core must remain unclosed; calling handles() on an empty resolver only binds
            // optional handles (none throw IllegalStateException).
            borrowedCore.handles().close();
        });
        borrowedCore.close();
    }
}
