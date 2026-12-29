package dev.turboism.adapter.cubism.command.batch;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.export.EditorSceneExportScope;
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
import java.util.function.BiPredicate;
import java.util.function.Supplier;

/**
 * Planner for multi-scene batch animation exports.
 *
 * <p>Filters enumerated scenes by {@link EditorSceneExportScope}, sanitizes deterministic output
 * names, detects case-insensitive filename collisions, and validates every planned output path
 * through a caller-supplied bundle-write admission predicate before any directory creation or disk
 * write.</p>
 */
public final class BatchSceneExportPlanner {

    /** Verified host alias for {@code CSceneDocument.getSceneSource()}. */
    public static final String SCENE_DOC_SCENE_SOURCE = "cubism.editor-command.file.scene-doc.scene-source";

    /** Verified host alias for {@code CSceneSource.isExportMotionFile()}. */
    public static final String SCENE_SOURCE_IS_EXPORT_MOTION_FILE =
            "cubism.editor-command.file.scene-source.is-export-motion-file";

    private BatchSceneExportPlanner() {}

    /**
     * Enumerates all scenes from {@code CAnimationFileContent.getSceneDocs()} without mutating the
     * active scene.
     *
     * @param resolver verified call-site resolver
     * @param animationContent host {@code CAnimationFileContent} instance
     * @param sceneDocsAlias verified alias for {@code CAnimationFileContent.getSceneDocs()}
     * @param sceneNameAlias verified alias for {@code CSceneSource.getSceneName()}
     * @param guidAlias verified alias for {@code CSceneSource.getGuid()}
     * @param guidValueAlias verified alias for {@code CGuid.getValue()}
     * @return immutable list of enumerated scene entries
     */
    public static List<SceneEntry> enumerateScenes(
            final VerifiedMemberResolver resolver,
            final Object animationContent,
            final String sceneDocsAlias,
            final String sceneNameAlias,
            final String guidAlias,
            final String guidValueAlias) {
        if (animationContent == null) {
            return List.of();
        }
        try (VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle(resolver)) {
            final VerifiedMethodCallSite getSceneDocs = bundle.bind(sceneDocsAlias);
            final VerifiedMethodCallSite getSceneSource = bundle.bind(SCENE_DOC_SCENE_SOURCE);
            final VerifiedMethodCallSite isExportMotionFile = bundle.bind(SCENE_SOURCE_IS_EXPORT_MOTION_FILE);
            final VerifiedMethodCallSite getSceneName = bundle.bind(sceneNameAlias);
            final VerifiedMethodCallSite getGuid = bundle.bind(guidAlias);
            final VerifiedMethodCallSite guidValue = bundle.bind(guidValueAlias);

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

    /**
     * Resolves and preflights batch export targets inside the authorized bundle directory.
     *
     * @param bundleScoped whether the command grant is bundle-scoped
     * @param commandFile representative file path within the authorized bundle directory
     * @param scope multi-scene export scope
     * @param fileExtension output file extension (e.g. {@code ".motion3.json"}, {@code ".gif"}), or
     *     {@code null}/empty for per-scene subdirectories (PNG sequence)
     * @param sceneEnumerator supplier returning all scenes in the active animation document
     * @param bundleWriteAdmitter predicate validating {@code (bundleRoot, targetFile)} writes
     * @return planning outcome containing validated targets or a failure status
     */
    public static PlanOutcome resolveTargets(
            final boolean bundleScoped,
            final Path commandFile,
            final EditorSceneExportScope scope,
            final String fileExtension,
            final Supplier<List<SceneEntry>> sceneEnumerator,
            final BiPredicate<Path, Path> bundleWriteAdmitter) {
        Objects.requireNonNull(commandFile, "commandFile");
        Objects.requireNonNull(scope, "scope");
        Objects.requireNonNull(sceneEnumerator, "sceneEnumerator");
        Objects.requireNonNull(bundleWriteAdmitter, "bundleWriteAdmitter");
        if (!bundleScoped) {
            return PlanOutcome.failure(OutcomeStatus.REJECTED);
        }
        final Path rawBundleRoot = commandFile.getParent();
        if (rawBundleRoot == null) {
            return PlanOutcome.failure(OutcomeStatus.REJECTED);
        }
        final Path bundleRoot = rawBundleRoot.toAbsolutePath().normalize();
        if (!Files.isDirectory(bundleRoot, LinkOption.NOFOLLOW_LINKS) || Files.isSymbolicLink(bundleRoot)) {
            return PlanOutcome.failure(OutcomeStatus.REJECTED);
        }
        if (!Files.isWritable(bundleRoot)) {
            return PlanOutcome.failure(OutcomeStatus.FAILED);
        }

        final List<SceneEntry> allScenes = sceneEnumerator.get();
        if (allScenes == null || allScenes.isEmpty()) {
            return PlanOutcome.failure(OutcomeStatus.INVALID_STATE);
        }

        final List<SceneEntry> selected = selectScenes(allScenes, scope);
        if (selected == null) {
            return PlanOutcome.failure(OutcomeStatus.REJECTED);
        }
        if (selected.isEmpty()) {
            return PlanOutcome.failure(OutcomeStatus.INVALID_STATE);
        }

        final Set<String> seenNormalizedNames = new HashSet<>();
        final List<PlannedScene> planned = new ArrayList<>(selected.size());
        for (final SceneEntry entry : selected) {
            final String baseName = sanitizeBaseName(entry.sceneName(), entry.guid());
            if (baseName == null) {
                return PlanOutcome.failure(OutcomeStatus.REJECTED);
            }
            final String dedupeKey = baseName.toLowerCase(Locale.ROOT);
            if (!seenNormalizedNames.add(dedupeKey)) {
                return PlanOutcome.failure(OutcomeStatus.REJECTED);
            }
            final Path outputPath;
            if (fileExtension != null && !fileExtension.isEmpty()) {
                outputPath = bundleRoot
                        .resolve(baseName + fileExtension)
                        .toAbsolutePath()
                        .normalize();
                if (!bundleWriteAdmitter.test(bundleRoot, outputPath)) {
                    return PlanOutcome.failure(OutcomeStatus.REJECTED);
                }
            } else {
                outputPath = bundleRoot.resolve(baseName).toAbsolutePath().normalize();
                if (!outputPath.startsWith(bundleRoot) || outputPath.equals(bundleRoot)) {
                    return PlanOutcome.failure(OutcomeStatus.REJECTED);
                }
            }
            planned.add(new PlannedScene(
                    entry.sceneDoc(), entry.sceneSource(), entry.sceneName(), entry.guid(), baseName, outputPath));
        }
        return PlanOutcome.success(bundleRoot, List.copyOf(planned));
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

    /**
     * Sanitizes a scene name (or fallback GUID) into a safe single path segment.
     *
     * @param sceneName display name of the scene, may be {@code null} or blank
     * @param guid fallback scene GUID, may be {@code null} or blank
     * @return sanitized filename stem, or {@code null} if neither value produces a valid segment
     */
    public static String sanitizeBaseName(final String sceneName, final String guid) {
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

    /** Planning result status mapped by callers to {@code EditorCommandResult.Status}. */
    public enum OutcomeStatus {
        /** Targets were resolved and validated successfully. */
        OK,
        /** Request violated bundle, identifier, collision, or write-admission constraints. */
        REJECTED,
        /** Active animation document or target scene selection is empty/unavailable. */
        INVALID_STATE,
        /** Destination bundle root is not writable. */
        FAILED
    }

    /**
     * Enumerated host scene descriptor captured from {@code CAnimationFileContent.getSceneDocs()}.
     *
     * @param sceneDoc host {@code CSceneDocument} instance
     * @param sceneSource host {@code CSceneSource} instance
     * @param sceneName scene display name
     * @param guid scene GUID string, may be {@code null}
     * @param exportFlagged whether {@code CSceneSource.isExportMotionFile()} is {@code true}
     */
    public record SceneEntry(
            Object sceneDoc, Object sceneSource, String sceneName, String guid, boolean exportFlagged) {}

    /**
     * Validated batch export target for a single scene.
     *
     * @param sceneDoc host {@code CSceneDocument} instance
     * @param sceneSource host {@code CSceneSource} instance
     * @param sceneName original scene display name
     * @param guid original scene GUID, may be {@code null}
     * @param sanitizedBaseName sanitized filename stem
     * @param outputPath validated target file or scene subdirectory inside {@code bundleRoot}
     */
    public record PlannedScene(
            Object sceneDoc,
            Object sceneSource,
            String sceneName,
            String guid,
            String sanitizedBaseName,
            Path outputPath) {}

    /**
     * Result of planning a multi-scene batch export.
     *
     * @param status outcome status
     * @param bundleRoot normalized bundle root directory when {@code status == OK}
     * @param scenes immutable ordered list of planned scenes when {@code status == OK}
     */
    public record PlanOutcome(OutcomeStatus status, Path bundleRoot, List<PlannedScene> scenes) {
        /**
         * Validates that {@code status} is non-null and defensively copies {@code scenes}.
         *
         * @param status outcome status
         * @param bundleRoot normalized bundle root directory
         * @param scenes ordered list of planned scenes
         */
        public PlanOutcome {
            Objects.requireNonNull(status, "status");
            scenes = scenes == null ? List.of() : List.copyOf(scenes);
        }

        /**
         * Creates a successful planning outcome.
         *
         * @param bundleRoot normalized bundle root directory
         * @param scenes validated target scenes
         * @return successful outcome
         */
        public static PlanOutcome success(final Path bundleRoot, final List<PlannedScene> scenes) {
            return new PlanOutcome(OutcomeStatus.OK, bundleRoot, scenes);
        }

        /**
         * Creates a failed planning outcome.
         *
         * @param status non-OK failure status
         * @return failed outcome
         */
        public static PlanOutcome failure(final OutcomeStatus status) {
            return new PlanOutcome(status, null, List.of());
        }

        /**
         * Returns {@code true} if planning succeeded.
         *
         * @return {@code true} when {@link #status()} is {@link OutcomeStatus#OK}
         */
        public boolean ok() {
            return status == OutcomeStatus.OK;
        }
    }
}
