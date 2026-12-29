package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorSceneExportScope;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

/**
 * Package-private planner for multi-scene batch animation exports.
 *
 * <p>Enumerates scenes from {@code CAnimationFileContent.getSceneDocs()} without switching the
 * active scene, filters by {@link EditorSceneExportScope}, sanitizes deterministic output names,
 * detects case-insensitive filename collisions, and validates every planned output path through
 * {@link EditorFileUsePointGuard#admitBundleWrite} before any directory creation or disk write.</p>
 */
final class BatchSceneExportPlanner {

    private BatchSceneExportPlanner() {}

    static boolean hasRequiredAliases(final VerifiedEditorFileCommandOperations ops) {
        return ops.sceneContext.hasSceneContentAliases()
                && ops.hasAll(
                        ANIMATION_CONTENT_SCENE_DOCS,
                        SCENE_DOC_SCENE_SOURCE,
                        SCENE_SOURCE_IS_EXPORT_MOTION_FILE,
                        SCENE_SOURCE_SCENE_NAME,
                        SCENE_SOURCE_GUID,
                        FILE_GUID_VALUE);
    }

    static PlanResult resolveTargets(
            final VerifiedEditorFileCommandOperations ops,
            final ResolvedEditorFileCommand command,
            final EditorSceneExportScope scope,
            final String fileExtension) {
        Objects.requireNonNull(ops, "ops");
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(scope, "scope");
        if (!command.bundleScoped()) {
            return PlanResult.failure(rejected(command));
        }
        final Path rawBundleRoot = command.file().getParent();
        if (rawBundleRoot == null) {
            return PlanResult.failure(rejected(command));
        }
        final Path bundleRoot = rawBundleRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(bundleRoot, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(bundleRoot)) {
            return PlanResult.failure(rejected(command));
        }
        if (!Files.isWritable(bundleRoot)) {
            return PlanResult.failure(failed(command));
        }

        final Object activeSceneDoc = ops.activeSceneDocument();
        if (activeSceneDoc == null) {
            return PlanResult.failure(invalidState(command));
        }
        final Object animationContent = ops.sceneContext.animationContent(activeSceneDoc);
        if (animationContent == null) {
            return PlanResult.failure(invalidState(command));
        }

        final List<SceneEntry> allScenes = enumerateScenes(ops, animationContent);
        if (allScenes.isEmpty()) {
            return PlanResult.failure(invalidState(command));
        }

        final List<SceneEntry> selected = selectScenes(allScenes, scope);
        if (selected == null) {
            return PlanResult.failure(rejected(command));
        }
        if (selected.isEmpty()) {
            return PlanResult.failure(invalidState(command));
        }

        final Set<String> seenNormalizedNames = new HashSet<>();
        final List<PlannedScene> planned = new ArrayList<>(selected.size());
        for (final SceneEntry entry : selected) {
            final String baseName = sanitizeBaseName(entry.sceneName(), entry.guid());
            if (baseName == null) {
                return PlanResult.failure(rejected(command));
            }
            final String dedupeKey = baseName.toLowerCase(Locale.ROOT);
            if (!seenNormalizedNames.add(dedupeKey)) {
                return PlanResult.failure(rejected(command));
            }
            final Path outputPath;
            if (fileExtension != null && !fileExtension.isEmpty()) {
                outputPath = bundleRoot
                        .resolve(baseName + fileExtension)
                        .toAbsolutePath()
                        .normalize();
                if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, outputPath, command.overwritePolicy())
                        .allowed()) {
                    return PlanResult.failure(rejected(command));
                }
            } else {
                outputPath = bundleRoot.resolve(baseName).toAbsolutePath().normalize();
                if (!outputPath.startsWith(bundleRoot) || outputPath.equals(bundleRoot)) {
                    return PlanResult.failure(rejected(command));
                }
            }
            planned.add(new PlannedScene(
                    entry.sceneDoc(), entry.sceneSource(), entry.sceneName(), entry.guid(), baseName, outputPath));
        }
        return PlanResult.success(bundleRoot, List.copyOf(planned));
    }

    private static List<SceneEntry> enumerateScenes(
            final VerifiedEditorFileCommandOperations ops, final Object animationContent) {
        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(ops.resolver)) {
            final VerifiedMethodCallSite getSceneDocs = bundle.bind(ANIMATION_CONTENT_SCENE_DOCS);
            final VerifiedMethodCallSite getSceneSource = bundle.bind(SCENE_DOC_SCENE_SOURCE);
            final VerifiedMethodCallSite isExportMotionFile = bundle.bind(SCENE_SOURCE_IS_EXPORT_MOTION_FILE);
            final VerifiedMethodCallSite getSceneName = bundle.bind(SCENE_SOURCE_SCENE_NAME);
            final VerifiedMethodCallSite getGuid = bundle.bind(SCENE_SOURCE_GUID);
            final VerifiedMethodCallSite guidValue = bundle.bind(FILE_GUID_VALUE);

            final Object rawDocs = getSceneDocs.invoke(animationContent);
            if (!(rawDocs instanceof List<?> docs) || docs.isEmpty()) {
                return List.of();
            }
            final List<SceneEntry> entries = new ArrayList<>(docs.size());
            for (final Object doc : docs) {
                if (doc == null) {
                    continue;
                }
                final Object sceneSource = getSceneSource.invoke(doc);
                if (sceneSource == null) {
                    continue;
                }
                final Object rawName = getSceneName.invoke(sceneSource);
                final String sceneName = rawName instanceof String text ? text : "";
                final Object rawGuid = getGuid.invoke(sceneSource);
                final String guid;
                if (rawGuid instanceof String guidText) {
                    guid = guidText;
                } else if (rawGuid != null) {
                    final Object unwrapped = guidValue.invoke(rawGuid);
                    guid = unwrapped instanceof String guidText ? guidText : null;
                } else {
                    guid = null;
                }
                final boolean exportFlagged = Boolean.TRUE.equals(isExportMotionFile.invoke(sceneSource));
                entries.add(new SceneEntry(doc, sceneSource, sceneName, guid, exportFlagged));
            }
            return List.copyOf(entries);
        }
    }

    private static List<SceneEntry> selectScenes(final List<SceneEntry> allScenes, final EditorSceneExportScope scope) {
        return switch (scope.mode()) {
            case ACTIVE_SCENE -> List.of();
            case EXPORT_FLAGGED_SCENES -> {
                final List<SceneEntry> flagged = new ArrayList<>();
                for (final SceneEntry entry : allScenes) {
                    if (entry.exportFlagged()) {
                        flagged.add(entry);
                    }
                }
                yield flagged;
            }
            case EXPLICIT_SCENES -> {
                final Set<Object> seenDocs = Collections.newSetFromMap(new IdentityHashMap<>());
                final List<SceneEntry> matched =
                        new ArrayList<>(scope.sceneIdentifiers().size());
                for (final String identifier : scope.sceneIdentifiers()) {
                    final SceneEntry found = findByGuidOrName(allScenes, identifier);
                    if (found == null) {
                        yield null;
                    }
                    if (seenDocs.add(found.sceneDoc())) {
                        matched.add(found);
                    }
                }
                yield matched;
            }
        };
    }

    private static SceneEntry findByGuidOrName(final List<SceneEntry> allScenes, final String identifier) {
        for (final SceneEntry entry : allScenes) {
            if (entry.guid() != null && identifier.equals(entry.guid())) {
                return entry;
            }
        }
        for (final SceneEntry entry : allScenes) {
            if (identifier.equals(entry.sceneName())) {
                return entry;
            }
        }
        return null;
    }

    static String sanitizeBaseName(final String sceneName, final String guid) {
        final String raw = (sceneName != null && !sceneName.isBlank()) ? sceneName : guid;
        if (raw == null || raw.isBlank()) {
            return null;
        }
        final String trimmed = raw.trim();
        if (trimmed.equals(".") || trimmed.equals("..")) {
            return null;
        }
        final StringBuilder sanitized = new StringBuilder(trimmed.length());
        for (int i = 0; i < trimmed.length(); i++) {
            final char c = trimmed.charAt(i);
            if (c == '/' || c == '\\' || c == ':' || c == '*' || c == '?' || c == '"' || c == '<' || c == '>'
                    || c == '|' || c < 0x20 || c == 0x7F) {
                sanitized.append('_');
            } else {
                sanitized.append(c);
            }
        }
        String result = sanitized.toString().trim();
        while (result.endsWith(".")) {
            result = result.substring(0, result.length() - 1).trim();
        }
        if (result.isEmpty() || result.equals(".") || result.equals("..")) {
            return null;
        }
        return result;
    }

    private record SceneEntry(
            Object sceneDoc, Object sceneSource, String sceneName, String guid, boolean exportFlagged) {}

    record PlannedScene(
            Object sceneDoc,
            Object sceneSource,
            String sceneName,
            String guid,
            String sanitizedBaseName,
            Path outputPath) {}

    record PlanResult(Path bundleRoot, List<PlannedScene> scenes, EditorCommandResult failureResult) {
        static PlanResult success(final Path bundleRoot, final List<PlannedScene> scenes) {
            return new PlanResult(bundleRoot, scenes, null);
        }

        static PlanResult failure(final EditorCommandResult failureResult) {
            return new PlanResult(null, List.of(), failureResult);
        }

        boolean ok() {
            return failureResult == null;
        }
    }
}
