# Edit session cleanup and plugin permission checks

## Edit session failure handling

The original lock cleared its active flag before it released the timer, dialogs, and main window.
A status dialog failure skipped modal disposal and input restoration. A second release attempt returned immediately.

`EditSessionDialogLock` now detaches each resource before callbacks run.
`Registrations.closeReverseMergingFatal` preserves release order and gives fatal errors priority.
The timer callback attempts modal disposal and status display even if the modal refuses to hide.
The callback checks session state again before it shows the status dialog.

`RuntimeEditSessionManager` reports release failures through the host diagnostic service.
A runtime exception from that service cannot change the edit outcome.
`EditSessionDialogLockTest` and `RuntimeEditSessionManagerTest` cover these failure paths with simulated host objects.

## Plugin packaging and permissions

The [plugin convention](../../buildSrc/src/main/kotlin/turboism.plugin-conventions.gradle.kts) adds shared classes to each plugin JAR.
The old audit inspected only classes from the plugin's own compilation.
Three plugins packaged file operations without declaring write access. The review found no evidence that they used those operations.

The [permission audit](../../gradle/module-boundaries.gradle.kts) now checks each class in the final JAR against the plugin manifest.
It rejects unreadable archives and archives without classes.
Diagnostics identify both the archive and the class entry.

| Shared library | Consumers |
| --- | --- |
| Only `digest-utils` | atlas-dalsoo-polygon, model-import-3d, modeling-guide, parameter-lock, parameter-sync, protected-export, recent-preview |
| Only `io-utils` | physics-gif-recorder |
| Both libraries | acp, mcp |

The split retains all existing permission declarations.
Gradle tracks the archives, manifests, and SDK permission vocabulary as audit inputs.

The [Gradle fixture](../../scripts/test/test_module_boundaries.py) checks a digest helper with no file permissions.
It then removes an SDK permission and requires the audit to reject the vocabulary.
After restoration, it replaces only the shared class and verifies that a file write requires a manifest declaration.
