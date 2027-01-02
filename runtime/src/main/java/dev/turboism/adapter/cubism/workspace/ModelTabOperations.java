package dev.turboism.adapter.cubism.workspace;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.CubismFacade.ModelTabAction;
import java.awt.EventQueue;
import java.io.File;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/** Limits native tab commands to unambiguous model views. Never discards unsaved work. */
final class ModelTabOperations {
    private static final Set<String> SUPPORTED =
            ReviewedResourceTable.supportedVersions("host-symbols", "modelTabOperations.supportedSince");
    private static final String DOCUMENT = "document";
    private static final String CURRENT_VIEW = ReviewedResourceTable.hostSymbol("cEAppCtrl.getCurrentViewContext");

    private static final String VIEWS = ReviewedResourceTable.hostSymbol("iDocument.getViewContexts");
    private static final String OWNER = ReviewedResourceTable.hostSymbol("cEViewContext.getDoc");
    private static final String CONTENT_DOCS = ReviewedResourceTable.hostSymbol("iFileContent.getFileContentDocs");
    private static final String DIRTY = ReviewedResourceTable.hostSymbol("iFileContent.isModifiedAfterSaving");
    private static final String SELECT = ReviewedResourceTable.hostSymbol("cEAppCtrl.setCurrentViewContext");
    private static final String FRONT =
            ReviewedResourceTable.hostSymbol("cEAppCtrl.commandBringCurrentViewContextToFront");
    private static final String CLOSE = ReviewedResourceTable.hostSymbol("cEAppCtrl.commandClose");
    private static final int SINGLE = 1;

    private ModelTabOperations() {}

    static boolean control(
            VerifiedMemberResolver resolver,
            HostSessionIdentityRegistry identities,
            Optional<Class<?>> modelType,
            String version,
            String expectedId,
            String targetId,
            ModelTabAction action) {
        if (!EventQueue.isDispatchThread() || !SUPPORTED.contains(version) || modelType.isEmpty() || action == null)
            return false;
        Object controller = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                resolver, GeneratedProjectWorkspaceCallSites::instance);
        if (controller == null) return false;
        Object active = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller);
        if (active == null || !identities.idFor(active, DOCUMENT).equals(expectedId)) return false;
        Object project = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::currentProject, controller);
        if (project == null
                || !(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::documents, project)
                        instanceof Iterable<?> docs)) return false;
        Object target = null;
        for (Object doc : docs) {
            if (doc != null && identities.idFor(doc, DOCUMENT).equals(targetId)) {
                if (target != null) return false;
                target = doc;
            }
        }
        if (!modelType.get().isInstance(target)) return false;
        try {
            Object view = single(target, VIEWS);
            if (view == null || read(view, OWNER) != target) return false;
            Class<?> type = controller.getClass();

            if (action == ModelTabAction.ACTIVATE) {
                var select = MethodHandleCache.method(
                        type,
                        SELECT,
                        MethodHandleCache.method(type, CURRENT_VIEW).getReturnType());
                var front = MethodHandleCache.method(type, FRONT);
                if (VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller)
                        != active) return false;
                HostHandleBinder.invokeMethod(select, controller, view);
                if (VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller)
                        != target) return false;
                HostHandleBinder.invokeMethod(front, controller);
                return VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller)
                        == target;
            }
            if (action != ModelTabAction.CLOSE_CLEAN || active != target) return false;
            Object content = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::fileContent, target);
            if (content == null
                    || !(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                    resolver, GeneratedProjectWorkspaceCallSites::file, content)
                            instanceof File file)
                    || !file.isFile()
                    || single(content, CONTENT_DOCS) != target) return false;
            var close = MethodHandleCache.method(
                    type,
                    CLOSE,
                    MethodHandleCache.method(view.getClass(), OWNER).getReturnType());
            if (VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                    resolver, GeneratedProjectWorkspaceCallSites::currentDocument, controller)
                            != target
                    || !Boolean.FALSE.equals(read(content, DIRTY))) return false;
            HostHandleBinder.invokeMethod(close, controller, target);
            return true;
        } catch (ReflectiveOperationException failure) {
            return false;
        }
    }

    private static Object single(Object receiver, String method) throws ReflectiveOperationException {
        return read(receiver, method) instanceof List<?> entries && entries.size() == SINGLE
                ? entries.iterator().next()
                : null;
    }

    private static Object read(Object receiver, String method) throws ReflectiveOperationException {
        return HostHandleBinder.invokeMethod(MethodHandleCache.method(receiver.getClass(), method), receiver);
    }
}
