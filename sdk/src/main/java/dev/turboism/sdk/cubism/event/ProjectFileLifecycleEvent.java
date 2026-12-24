package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;

/** Typed lifecycle states shared by model and animation project-file operations. */
@CubismEditor
public sealed interface ProjectFileLifecycleEvent extends TurboismEvent
        permits ProjectFileLifecycleEvent.Before, ProjectFileLifecycleEvent.On, ProjectFileLifecycleEvent.After {

    /**
     * Returns the project-file operation this lifecycle event describes.
     *
     * @return the operation
     */
    ProjectFileOperation operation();

    /**
     * State published synchronously before the file operation proceeds.
     *
     * @param operation the operation
     */
    record Before(ProjectFileOperation operation) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         */
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
        }
    }

    /**
     * State published when the operation completes with the affected project content.
     *
     * @param operation the operation
     * @param content the content
     */
    record On(ProjectFileOperation operation, ProjectContentSnapshot content) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param content the content
         */
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            content = Objects.requireNonNull(content, "content");
        }
    }

    /**
     * State published after the file operation resolved with {@code result}.
     *
     * @param result the result
     */
    record After(ProjectFileOperationResult result) implements ProjectFileLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param result the result
         */
        public After {
            result = Objects.requireNonNull(result, "result");
        }

        @Override
        public ProjectFileOperation operation() {
            return result.request();
        }
    }
}
