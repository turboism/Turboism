package dev.turboism.adapter.cubism.archive;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Package-private four-phase lifecycle publication and path helpers for {@link RuntimeDocumentArchiveService}. */
final class DocumentArchiveLifecycleSupport {

    private static final String DIAGNOSTIC_SOURCE = "document-archive";

    private DocumentArchiveLifecycleSupport() {}

    static LifecycleInvocation beginLifecycle(
            final RuntimeEventBroker broker, final DocumentArchiveLifecycleEvent.Descriptor descriptor) {
        final LifecycleInvocation invocation = vetoLifecycle(broker, descriptor);
        if (!invocation.cancelled()) {
            publishBefore(invocation);
        }
        return invocation;
    }

    static LifecycleInvocation vetoLifecycle(
            final RuntimeEventBroker broker, final DocumentArchiveLifecycleEvent.Descriptor descriptor) {
        if (broker == null) {
            return new LifecycleInvocation(descriptor, null, false, Optional.empty());
        }
        try {
            final Optional<String> veto =
                    broker.publishRuntimeCancellableScoped(DocumentArchiveLifecycleEvent.BeforeVeto.class, () -> {
                        final DocumentArchiveLifecycleEvent.BeforeVeto.Callback callback =
                                DocumentArchiveLifecycleEvent.BeforeVeto.openCallback(descriptor);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public DocumentArchiveLifecycleEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                return new LifecycleInvocation(descriptor, broker, true, veto);
            }
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent.BeforeVeto failed safely: "
                            + error.getClass().getName());
        }
        return new LifecycleInvocation(descriptor, broker, false, Optional.empty());
    }

    static void publishBefore(final LifecycleInvocation invocation) {
        if (invocation.cancelled() || invocation.broker() == null) {
            return;
        }
        try {
            invocation.broker().publishRuntimeSync(new DocumentArchiveLifecycleEvent.Before(invocation.descriptor()));
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent.Before failed safely: "
                            + error.getClass().getName());
        }
    }

    static void completeLifecycle(
            final LifecycleInvocation invocation, final boolean succeeded, final Throwable failure) {
        if (invocation.cancelled() || invocation.broker() == null) {
            return;
        }
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        failure == null
                                ? "Operation failed"
                                : failure.getClass().getSimpleName());
        try {
            if (succeeded) {
                invocation.broker().publishRuntime(new DocumentArchiveLifecycleEvent.On(invocation.descriptor()));
            }
            invocation
                    .broker()
                    .publishRuntime(new DocumentArchiveLifecycleEvent.After(
                            invocation.descriptor(), succeeded, failureSummary));
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent settlement failed safely: "
                            + error.getClass().getName());
        }
    }

    static Optional<String> sanitizeTargetName(final Path path) {
        if (path == null) {
            return Optional.empty();
        }
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return Optional.empty();
        }
        final String name = fileName.toString().trim();
        return name.isEmpty() ? Optional.empty() : Optional.of(name);
    }

    static List<String> extractDocumentIds(final ProjectFileOperationResult result) {
        final Map<String, Boolean> unique = new LinkedHashMap<>();
        final Optional<ProjectContentSnapshot> content = result.content();
        if (content.isPresent()) {
            for (final String docId : content.get().documentIds()) {
                if (docId != null && !docId.isBlank()) {
                    unique.put(docId, Boolean.TRUE);
                }
            }
            final String contentId = content.get().contentId();
            if (contentId != null && !contentId.isBlank()) {
                unique.put(contentId, Boolean.TRUE);
            }
        }
        result.request().contentId().filter(id -> !id.isBlank()).ifPresent(id -> unique.put(id, Boolean.TRUE));
        return List.copyOf(unique.keySet());
    }

    record LifecycleInvocation(
            DocumentArchiveLifecycleEvent.Descriptor descriptor,
            RuntimeEventBroker broker,
            boolean cancelled,
            Optional<String> cancellationReason) {}
}
