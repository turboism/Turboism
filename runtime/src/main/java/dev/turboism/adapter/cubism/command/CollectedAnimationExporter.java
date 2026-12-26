package dev.turboism.adapter.cubism.command;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.json.Json;
import dev.turboism.ui.host.EdtDispatch;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Native-equivalent, dialog-free collected animation exporter.
 *
 * <p>Clones the active {@code CAnimation} via {@code UUSerialize.INSTANCE.writeXml} / {@code readXml}
 * into an isolated in-memory copy, copies all linked files, {@code CResource_Linked_GuideImages}
 * directories, and {@code CResource_Linked_Moc3} sidecars ({@code .model3.json} and its referenced
 * textures/physics/pose/userdata/expressions/motions) into {@code <staging>/src/}, rewrites
 * {@code ACResource_File#setSrcFile} ONLY on the isolated copy, invokes
 * {@code CAnimation#saveAnimation(File, boolean)}, and publishes either a self-contained directory
 * bundle or a deterministic ZIP archive. The live open document is never mutated.</p>
 */
final class CollectedAnimationExporter {

    static final String ANIMATION_RESOURCE_MANAGER = "cubism.editor-command.file.animation.resource-manager";
    static final String ANIMATION_SAVE_ANIMATION = "cubism.editor-command.file.animation.save-animation";
    static final String ANIMATION_NAME = "cubism.editor-command.file.animation.name";
    static final String ANIMATION_FILE = "cubism.editor-command.file.animation.file";
    static final String RESOURCE_MANAGER_REF_LIST = "cubism.editor-command.file.resource-manager.ref-list";
    static final String RESOURCE_DATA_REF = "cubism.editor-command.file.resource-data.ref";
    static final String RESOURCE_GET_SRC_FILE = "cubism.editor-command.file.resource.get-src-file";
    static final String RESOURCE_LINKED_GUIDE_IMAGES = "cubism.editor-command.file.resource.linked-guide-images";
    static final String RESOURCE_LINKED_MOC3 = "cubism.editor-command.file.resource.linked-moc3";
    static final String SERIALIZE_INSTANCE = "cubism.editor-command.file.serialize.instance";
    static final String SERIALIZE_WRITE_XML = "cubism.editor-command.file.serialize.write-xml";
    static final String SERIALIZE_READ_XML = "cubism.editor-command.file.serialize.read-xml";

    static final String SNAPSHOT_EDT_LABEL = "Cubism collected animation snapshot";
    static final String SAVE_EDT_LABEL = "Cubism collected animation save";

    private static final String DEFAULT_ANIMATION_NAME = "animation";
    private static final FileTime DETERMINISTIC_ZIP_TIME = FileTime.fromMillis(0L);

    private final VerifiedMemberResolver resolver;
    private final String appInstanceAlias;

    CollectedAnimationExporter(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
    }

    EditorCommandResult export(final ResolvedEditorFileCommand command) {
        if (!EditorFileUsePointGuard.admit(command).allowed()) {
            return result(command, EditorCommandResult.Status.REJECTED);
        }
        final EditorCollectedAnimationExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorCollectedAnimationExportOptions typed)) {
                return result(command, EditorCommandResult.Status.REJECTED);
            }
            options = typed;
        } else {
            options = new EditorCollectedAnimationExportOptions(!command.bundleScoped(), true, true);
        }
        if (options.archiveAsZip() && command.bundleScoped()) {
            return result(command, EditorCommandResult.Status.REJECTED);
        }
        if (!options.archiveAsZip() && !command.bundleScoped()) {
            return result(command, EditorCommandResult.Status.REJECTED);
        }
        if (!hasRequiredAliases()) {
            return result(command, EditorCommandResult.Status.UNAVAILABLE);
        }

        final Path target = command.file().toAbsolutePath().normalize();
        if (options.archiveAsZip()
                && Files.exists(target)
                && command.overwritePolicy() == EditorOverwritePolicy.REJECT_EXISTING) {
            return result(command, EditorCommandResult.Status.REJECTED);
        }

        Path stagingDir = null;
        try {
            // Phase 1 (short EDT bracket): read live host state, clone an isolated CAnimation
            // snapshot, and derive the target .can3 file name.
            final AnimationSnapshot snapshot = EdtDispatch.call(
                    SNAPSHOT_EDT_LABEL, () -> captureSnapshotOnEdt(command, target, options.archiveAsZip()));
            if (snapshot.failure() != null) {
                return snapshot.failure();
            }

            // Phase 2 (off-EDT worker thread): stage and copy all linked resources, guide image
            // directories, and .model3.json dependencies, rewriting paths only on the clone.
            stagingDir = Files.createTempDirectory("turboism-collected-anim-")
                    .toAbsolutePath()
                    .normalize();
            final Path srcDir = stagingDir.resolve("src").normalize();
            Files.createDirectories(srcDir);

            final Path stagedCan3 = stagingDir.resolve(snapshot.can3FileName()).normalize();
            if (!stagedCan3.startsWith(stagingDir)) {
                return result(command, EditorCommandResult.Status.REJECTED);
            }

            if (!collectResourcesOnClone(snapshot.resourceManager(), srcDir, options)) {
                return result(command, EditorCommandResult.Status.FAILED);
            }

            // Phase 3 (bounded short EDT bracket): serialize the .can3 project file via
            // CAnimation#saveAnimation(File, boolean) without holding the EDT for asset I/O.
            final Object saveResult = EdtDispatch.call(
                    SAVE_EDT_LABEL,
                    () -> resolver.invoke(
                            ANIMATION_SAVE_ANIMATION, snapshot.clonedAnimation(), stagedCan3.toFile(), Boolean.FALSE));
            if (!Boolean.TRUE.equals(saveResult) || !Files.isRegularFile(stagedCan3)) {
                return result(command, EditorCommandResult.Status.FAILED);
            }

            // Phase 4 (off-EDT worker thread): publish deterministic ZIP or directory bundle.
            if (options.archiveAsZip()) {
                publishDeterministicZip(stagingDir, target, command.overwritePolicy());
            } else {
                final Path outputDir = resolveBundleOutputDir(target);
                publishDirectoryBundle(stagingDir, outputDir, snapshot.can3FileName(), command.overwritePolicy());
            }
            return result(command, EditorCommandResult.Status.EXECUTED);
        } catch (RejectedExportException rejected) {
            return result(command, EditorCommandResult.Status.REJECTED);
        } catch (IOException | RuntimeException failure) {
            return result(command, EditorCommandResult.Status.FAILED);
        } finally {
            deleteRecursivelyQuietly(stagingDir);
        }
    }

    private AnimationSnapshot captureSnapshotOnEdt(
            final ResolvedEditorFileCommand command, final Path target, final boolean archiveAsZip) {
        final Object liveAnimation = activeAnimation();
        if (liveAnimation == null) {
            return AnimationSnapshot.failed(result(command, EditorCommandResult.Status.INVALID_STATE));
        }
        final Object clonedAnimation = cloneAnimationIsolated(liveAnimation);
        if (clonedAnimation == null || clonedAnimation == liveAnimation) {
            return AnimationSnapshot.failed(result(command, EditorCommandResult.Status.FAILED));
        }
        final Object resourceManager = resolver.invoke(ANIMATION_RESOURCE_MANAGER, clonedAnimation);
        if (resourceManager == null) {
            return AnimationSnapshot.failed(result(command, EditorCommandResult.Status.FAILED));
        }
        final String can3FileName = deriveCan3FileName(liveAnimation, target, archiveAsZip);
        return AnimationSnapshot.ready(clonedAnimation, resourceManager, can3FileName);
    }

    private boolean hasRequiredAliases() {
        return hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                ANIMATION_RESOURCE_MANAGER,
                ANIMATION_SAVE_ANIMATION,
                ANIMATION_NAME,
                ANIMATION_FILE,
                RESOURCE_MANAGER_REF_LIST,
                RESOURCE_DATA_REF,
                VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE,
                RESOURCE_GET_SRC_FILE,
                VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE,
                RESOURCE_LINKED_GUIDE_IMAGES,
                RESOURCE_LINKED_MOC3,
                SERIALIZE_INSTANCE,
                SERIALIZE_WRITE_XML,
                SERIALIZE_READ_XML);
    }

    private boolean hasAll(final String... aliases) {
        for (String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private Object activeAnimation() {
        final Object app = resolver.invokeStatic(appInstanceAlias);
        if (app == null) {
            return null;
        }
        final Object viewContext =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null
                || !resolver.isInstance(
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT, viewContext)) {
            return null;
        }
        final Object sceneContent =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT, viewContext);
        if (sceneContent == null) {
            return null;
        }
        return resolver.invoke(VerifiedEditorFileCommandOperations.SCENE_ANIMATION, sceneContent);
    }

    private Object cloneAnimationIsolated(final Object liveAnimation) {
        final Object serializer = resolver.readStaticField(SERIALIZE_INSTANCE);
        if (serializer == null) {
            return null;
        }
        final Object xmlDoc = resolver.invoke(SERIALIZE_WRITE_XML, serializer, liveAnimation, new HashMap<>());
        if (xmlDoc == null) {
            return null;
        }
        return resolver.invoke(SERIALIZE_READ_XML, serializer, xmlDoc, new HashMap<>());
    }

    private boolean collectResourcesOnClone(
            final Object resourceManager, final Path srcDir, final EditorCollectedAnimationExportOptions options)
            throws IOException {
        final Object rawRefList = resolver.invoke(RESOURCE_MANAGER_REF_LIST, resourceManager);
        if (!(rawRefList instanceof Iterable<?> refList)) {
            return false;
        }
        final Map<Path, Path> copiedBySource = new LinkedHashMap<>();
        final Set<String> allocatedTopNames = new HashSet<>();
        for (Object resourceData : refList) {
            if (resourceData == null) {
                continue;
            }
            final Object ref = resolver.invoke(RESOURCE_DATA_REF, resourceData);
            if (ref == null || !resolver.isInstance(VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE, ref)) {
                continue;
            }
            final Object rawFile = resolver.invoke(RESOURCE_GET_SRC_FILE, ref);
            if (!(rawFile instanceof File srcFile)) {
                continue;
            }
            final Path normalizedSrc = srcFile.toPath().toAbsolutePath().normalize();
            if (!Files.exists(normalizedSrc)) {
                if (options.failOnMissingResources()) {
                    return false;
                }
                continue;
            }
            Path copiedTarget = copiedBySource.get(normalizedSrc);
            if (copiedTarget == null) {
                if (resolver.isInstance(RESOURCE_LINKED_GUIDE_IMAGES, ref) || Files.isDirectory(normalizedSrc)) {
                    copiedTarget = copyDirectoryIntoSrc(normalizedSrc, srcDir, allocatedTopNames);
                } else if (resolver.isInstance(RESOURCE_LINKED_MOC3, ref)) {
                    copiedTarget = copyMoc3WithSidecars(normalizedSrc, srcDir, allocatedTopNames);
                } else {
                    copiedTarget = copyRegularFileIntoSrc(normalizedSrc, srcDir, allocatedTopNames);
                }
                copiedBySource.put(normalizedSrc, copiedTarget);
            }
            resolver.invoke(VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE, ref, copiedTarget.toFile());
        }
        return true;
    }

    private Path copyRegularFileIntoSrc(
            final Path normalizedSrc, final Path srcDir, final Set<String> allocatedTopNames) throws IOException {
        final String fileName = sanitizeFileName(
                normalizedSrc.getFileName() == null
                        ? "resource"
                        : normalizedSrc.getFileName().toString());
        final String uniqueName = allocateUniqueName(fileName, allocatedTopNames);
        final Path dest = resolveWithin(srcDir, uniqueName);
        Files.copy(normalizedSrc, dest, StandardCopyOption.REPLACE_EXISTING);
        return dest;
    }

    private Path copyDirectoryIntoSrc(final Path sourceDir, final Path srcDir, final Set<String> allocatedTopNames)
            throws IOException {
        final String dirName = sanitizeFileName(
                sourceDir.getFileName() == null
                        ? "guide_images"
                        : sourceDir.getFileName().toString());
        final String uniqueName = allocateUniqueName(dirName, allocatedTopNames);
        final Path destRoot = resolveWithin(srcDir, uniqueName);
        Files.createDirectories(destRoot);
        Files.walkFileTree(sourceDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs)
                    throws IOException {
                final Path rel = sourceDir.relativize(dir);
                final Path targetDir = resolveWithin(destRoot, rel.toString());
                Files.createDirectories(targetDir);
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) throws IOException {
                if (Files.isSymbolicLink(file)) {
                    final Path realFile = file.toRealPath();
                    if (!realFile.startsWith(sourceDir.toRealPath())) {
                        throw new RejectedExportException("Symbolic link escapes guide image directory");
                    }
                }
                final Path rel = sourceDir.relativize(file);
                final Path targetFile = resolveWithin(destRoot, rel.toString());
                if (targetFile.getParent() != null) {
                    Files.createDirectories(targetFile.getParent());
                }
                Files.copy(file, targetFile, StandardCopyOption.REPLACE_EXISTING);
                return FileVisitResult.CONTINUE;
            }
        });
        return destRoot;
    }

    private Path copyMoc3WithSidecars(final Path mocOrModelJson, final Path srcDir, final Set<String> allocatedTopNames)
            throws IOException {
        final Path sourceParent = mocOrModelJson.getParent();
        final String primaryFileName = sanitizeFileName(
                mocOrModelJson.getFileName() == null
                        ? "model.moc3"
                        : mocOrModelJson.getFileName().toString());
        final String stem = stripMoc3Stem(primaryFileName);
        final String bundleDirName = allocateUniqueName(stem, allocatedTopNames);
        final Path destBundleDir = resolveWithin(srcDir, bundleDirName);
        Files.createDirectories(destBundleDir);

        final Path copiedPrimary = resolveWithin(destBundleDir, primaryFileName);
        Files.copy(mocOrModelJson, copiedPrimary, StandardCopyOption.REPLACE_EXISTING);

        if (sourceParent == null) {
            return copiedPrimary;
        }

        final Path model3Json;
        if (primaryFileName.toLowerCase(Locale.ROOT).endsWith(".model3.json")) {
            model3Json = mocOrModelJson;
        } else {
            final Path sibling = sourceParent.resolve(stem + ".model3.json").normalize();
            model3Json = Files.isRegularFile(sibling) ? sibling : null;
        }

        if (model3Json != null && Files.isRegularFile(model3Json)) {
            if (!model3Json.equals(mocOrModelJson)) {
                final String model3Name =
                        sanitizeFileName(model3Json.getFileName().toString());
                Files.copy(model3Json, resolveWithin(destBundleDir, model3Name), StandardCopyOption.REPLACE_EXISTING);
            }
            copyModel3ReferencedFiles(model3Json, sourceParent.toAbsolutePath().normalize(), destBundleDir);
        }
        return copiedPrimary;
    }

    private void copyModel3ReferencedFiles(final Path model3Json, final Path sourceBaseDir, final Path destBundleDir)
            throws IOException {
        final String rawJson = Files.readString(model3Json, StandardCharsets.UTF_8);
        final Map<String, ?> root;
        try {
            root = Json.parseObject(rawJson);
        } catch (RuntimeException invalidJson) {
            return;
        }
        final Object rawFileRefs = root.get("FileReferences");
        if (!(rawFileRefs instanceof Map<?, ?> fileRefs)) {
            return;
        }
        final List<String> relativePaths = new ArrayList<>();
        addStringField(fileRefs, "Moc", relativePaths);
        addStringField(fileRefs, "Physics", relativePaths);
        addStringField(fileRefs, "Pose", relativePaths);
        addStringField(fileRefs, "DisplayInfo", relativePaths);
        addStringField(fileRefs, "UserData", relativePaths);
        addStringArray(fileRefs.get("Textures"), relativePaths);
        addObjectFileArray(fileRefs.get("Expressions"), relativePaths);
        final Object rawMotions = fileRefs.get("Motions");
        if (rawMotions instanceof Map<?, ?> motionsMap) {
            for (Object value : motionsMap.values()) {
                addObjectFileArray(value, relativePaths);
            }
        }
        for (String relPath : relativePaths) {
            final String normalizedRel = validateSafeRelativePath(relPath);
            final Path srcFile = sourceBaseDir.resolve(normalizedRel).normalize();
            if (!srcFile.startsWith(sourceBaseDir)) {
                throw new RejectedExportException("model3.json reference escapes model directory: " + relPath);
            }
            if (!Files.isRegularFile(srcFile)) {
                continue;
            }
            final Path destFile = resolveWithin(destBundleDir, normalizedRel);
            if (destFile.getParent() != null) {
                Files.createDirectories(destFile.getParent());
            }
            Files.copy(srcFile, destFile, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void addStringField(final Map<?, ?> obj, final String key, final List<String> out) {
        final Object elem = obj.get(key);
        if (elem instanceof String value && !value.isBlank()) {
            out.add(value);
        }
    }

    private static void addStringArray(final Object elem, final List<String> out) {
        if (!(elem instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof String value && !value.isBlank()) {
                out.add(value);
            }
        }
    }

    private static void addObjectFileArray(final Object elem, final List<String> out) {
        if (!(elem instanceof List<?> list)) {
            return;
        }
        for (Object item : list) {
            if (item instanceof Map<?, ?> obj) {
                addStringField(obj, "File", out);
                addStringField(obj, "Sound", out);
            }
        }
    }

    private void publishDirectoryBundle(
            final Path stagingDir,
            final Path outputDir,
            final String can3FileName,
            final EditorOverwritePolicy overwritePolicy)
            throws IOException {
        final List<Path> relativeDirs = new ArrayList<>();
        final List<Path> relativeFiles = new ArrayList<>();
        Files.walkFileTree(stagingDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
                final Path rel = stagingDir.relativize(dir);
                if (!rel.toString().isEmpty()) {
                    resolveWithin(outputDir, rel.toString());
                    relativeDirs.add(rel);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                final Path rel = stagingDir.relativize(file);
                resolveWithin(outputDir, rel.toString());
                relativeFiles.add(rel);
                return FileVisitResult.CONTINUE;
            }
        });

        final Path targetCan3 = resolveWithin(outputDir, can3FileName);
        if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
            if (Files.exists(targetCan3)) {
                throw new RejectedExportException("Target .can3 file already exists");
            }
            for (Path rel : relativeFiles) {
                final Path targetFile = resolveWithin(outputDir, rel.toString());
                if (Files.exists(targetFile)) {
                    throw new RejectedExportException("Target file already exists: " + rel);
                }
            }
        }

        Files.createDirectories(outputDir);
        for (Path rel : relativeDirs) {
            Files.createDirectories(resolveWithin(outputDir, rel.toString()));
        }
        for (Path rel : relativeFiles) {
            final Path stagedFile = stagingDir.resolve(rel);
            final Path targetFile = resolveWithin(outputDir, rel.toString());
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
            moveOrCopy(stagedFile, targetFile);
        }
    }

    private static void moveOrCopy(final Path source, final Path target) throws IOException {
        try {
            Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (FileSystemException crossDeviceOrMoveFailure) {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private void publishDeterministicZip(
            final Path stagingDir, final Path targetZip, final EditorOverwritePolicy overwritePolicy)
            throws IOException {
        if (Files.exists(targetZip) && overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
            throw new RejectedExportException("Target ZIP already exists");
        }
        final Path parent = targetZip.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final List<Path> allFiles = new ArrayList<>();
        Files.walkFileTree(stagingDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                allFiles.add(file);
                return FileVisitResult.CONTINUE;
            }
        });
        allFiles.sort(
                Comparator.comparing(p -> stagingDir.relativize(p).toString().replace('\\', '/')));

        final Path tempZip = Files.createTempFile(parent != null ? parent : stagingDir, ".turboism-collected-", ".zip");
        try {
            try (OutputStream fileOut = Files.newOutputStream(tempZip);
                    ZipOutputStream zipOut = new ZipOutputStream(fileOut, StandardCharsets.UTF_8)) {
                for (Path file : allFiles) {
                    final String entryName =
                            stagingDir.relativize(file).toString().replace('\\', '/');
                    final ZipEntry entry = new ZipEntry(entryName);
                    entry.setLastModifiedTime(DETERMINISTIC_ZIP_TIME);
                    zipOut.putNextEntry(entry);
                    Files.copy(file, zipOut);
                    zipOut.closeEntry();
                }
            }
            Files.move(tempZip, targetZip, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException failure) {
            try {
                Files.deleteIfExists(tempZip);
            } catch (IOException ignored) {
                // Best-effort cleanup of temp zip.
            }
            throw failure;
        }
    }

    private String deriveCan3FileName(final Object liveAnimation, final Path target, final boolean archiveAsZip) {
        if (!archiveAsZip && !Files.isDirectory(target) && target.getFileName() != null) {
            final String targetName = target.getFileName().toString();
            if (targetName.toLowerCase(Locale.ROOT).endsWith(".can3")) {
                return sanitizeFileName(targetName);
            }
        }
        final Object rawName = resolver.invoke(ANIMATION_NAME, liveAnimation);
        String base = rawName instanceof String text && !text.isBlank() ? text : null;
        if (base == null) {
            final Object rawFile = resolver.invoke(ANIMATION_FILE, liveAnimation);
            if (rawFile instanceof File f && !f.getName().isBlank()) {
                base = f.getName();
            }
        }
        if (base == null || base.isBlank()) {
            base = DEFAULT_ANIMATION_NAME;
        }
        if (base.toLowerCase(Locale.ROOT).endsWith(".can3")) {
            base = base.substring(0, base.length() - ".can3".length());
        }
        return sanitizeFileName(base) + ".can3";
    }

    private static Path resolveBundleOutputDir(final Path target) {
        if (Files.isDirectory(target)) {
            return target;
        }
        if (target.getFileName() != null
                && target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".can3")
                && target.getParent() != null) {
            return target.getParent();
        }
        return target;
    }

    private static String validateSafeRelativePath(final String rawRelative) {
        final String normalized = rawRelative.replace('\\', '/').trim();
        if (normalized.isEmpty()
                || normalized.startsWith("/")
                || normalized.contains("..")
                || normalized.matches("^[A-Za-z]:.*")) {
            throw new RejectedExportException("Unsafe relative path: " + rawRelative);
        }
        return normalized;
    }

    private static Path resolveWithin(final Path baseDir, final String relative) {
        final Path resolved = baseDir.resolve(relative).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new RejectedExportException("Path traversal rejected: " + relative);
        }
        return resolved;
    }

    private static String sanitizeFileName(final String raw) {
        final String cleaned = raw.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return DEFAULT_ANIMATION_NAME;
        }
        return cleaned;
    }

    private static String stripMoc3Stem(final String fileName) {
        final String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".model3.json")) {
            return sanitizeFileName(fileName.substring(0, fileName.length() - ".model3.json".length()));
        }
        if (lower.endsWith(".moc3")) {
            return sanitizeFileName(fileName.substring(0, fileName.length() - ".moc3".length()));
        }
        final int dot = fileName.lastIndexOf('.');
        return sanitizeFileName(dot > 0 ? fileName.substring(0, dot) : fileName);
    }

    private static String allocateUniqueName(final String baseName, final Set<String> allocated) {
        final String key = baseName.toLowerCase(Locale.ROOT);
        if (allocated.add(key)) {
            return baseName;
        }
        final int dot = baseName.lastIndexOf('.');
        final String stem = dot > 0 ? baseName.substring(0, dot) : baseName;
        final String ext = dot > 0 ? baseName.substring(dot) : "";
        int suffix = 2;
        while (true) {
            final String candidate = stem + "-" + suffix + ext;
            if (allocated.add(candidate.toLowerCase(Locale.ROOT))) {
                return candidate;
            }
            suffix++;
        }
    }

    private static void deleteRecursivelyQuietly(final Path root) {
        if (root == null || !Files.exists(root)) {
            return;
        }
        try {
            Files.walkFileTree(root, new SimpleFileVisitor<>() {
                @Override
                public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                    try {
                        Files.deleteIfExists(file);
                    } catch (IOException ignored) {
                        // Best-effort cleanup.
                    }
                    return FileVisitResult.CONTINUE;
                }

                @Override
                public FileVisitResult postVisitDirectory(final Path dir, final IOException exc) {
                    try {
                        Files.deleteIfExists(dir);
                    } catch (IOException ignored) {
                        // Best-effort cleanup.
                    }
                    return FileVisitResult.CONTINUE;
                }
            });
        } catch (IOException ignored) {
            // Best-effort cleanup.
        }
    }

    private static EditorCommandResult result(
            final ResolvedEditorFileCommand command, final EditorCommandResult.Status status) {
        return new EditorCommandResult(status, command.commandId());
    }

    private record AnimationSnapshot(
            Object clonedAnimation, Object resourceManager, String can3FileName, EditorCommandResult failure) {
        static AnimationSnapshot ready(
                final Object clonedAnimation, final Object resourceManager, final String can3FileName) {
            return new AnimationSnapshot(clonedAnimation, resourceManager, can3FileName, null);
        }

        static AnimationSnapshot failed(final EditorCommandResult failure) {
            return new AnimationSnapshot(null, null, null, failure);
        }
    }

    private static final class RejectedExportException extends RuntimeException {
        RejectedExportException(final String message) {
            super(message);
        }
    }
}
