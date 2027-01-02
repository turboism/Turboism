package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.export.AnimationDeserializeContextSupport;
import dev.turboism.core.io.RecursiveDeletes;
import dev.turboism.core.io.TempFiles;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCollectedAnimationExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.json.Json;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileSystemException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Native-equivalent, dialog-free collected animation exporter.
 *
 * <p>Clones the active {@code CAnimation} via {@code UUSerialize.INSTANCE.writeXml} / {@code readXml}
 * into an isolated in-memory copy, copies all linked files, {@code CResource_Linked_GuideImages}
 * directories, and {@code CResource_Linked_Moc3} sidecars ({@code .model3.json} and its referenced
 * textures/physics/pose/userdata/expressions/motions/MotionSync/TrackCursorInfo) into {@code <staging>/src/}, rewrites
 * {@code ACResource_File#setSrcFile} ONLY on the isolated copy, invokes
 * {@code CAnimation#saveAnimation(File, boolean)}, and publishes either a self-contained directory
 * bundle or a deterministic ZIP archive. The live open document is never mutated.</p>
 */
final class CollectedAnimationExporter implements AutoCloseable {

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

    private static final String DEFAULT_ANIMATION_NAME = "animation";
    private static final String STAGING_DIR_PREFIX = ".turboism-collected-anim-";
    private static final int ZIP_BUFFER_BYTES = 64 * 1024;
    private static final FileTime DETERMINISTIC_ZIP_TIME = FileTime.fromMillis(0L);
    private static final Set<String> PRECOMPRESSED_ZIP_EXTENSIONS =
            Set.of(".can3", ".cmo3", ".png", ".jpg", ".jpeg", ".webp", ".mp3", ".ogg", ".aac", ".m4a", ".zip");
    private static final FileMover DEFAULT_FILE_MOVER =
            (source, target) -> Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);

    private final VerifiedMemberResolver resolver;
    private final GeneratedCommandCallSites callSites;
    private final ActiveSceneContextResolver sceneContext;
    private final FileMover fileMover;

    @FunctionalInterface
    interface FileMover {
        void move(Path source, Path target) throws IOException;
    }

    CollectedAnimationExporter(final VerifiedMemberResolver resolver, final String appInstanceAlias) {
        this(resolver, appInstanceAlias, DEFAULT_FILE_MOVER);
    }

    CollectedAnimationExporter(
            final VerifiedMemberResolver resolver, final String appInstanceAlias, final FileMover fileMover) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.callSites = GeneratedCommandCallSites.bind(this.resolver);
        this.sceneContext = new ActiveSceneContextResolver(
                this.resolver, Objects.requireNonNull(appInstanceAlias, "appInstanceAlias"));
        this.fileMover = Objects.requireNonNull(fileMover, "fileMover");
    }

    record CollectedAnimationStaging(
            EditorCommandResult immediateResult,
            Object serializer,
            Object xmlSnapshot,
            File sourceAnimationFile,
            Path target,
            String can3FileName,
            EditorCollectedAnimationExportOptions options) {
        static CollectedAnimationStaging immediate(final EditorCommandResult result) {
            return new CollectedAnimationStaging(result, null, null, null, null, null, null);
        }
    }

    EditorCommandResult export(final ResolvedEditorFileCommand command) {
        final CollectedAnimationStaging staging = prepareOnEdt(command);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return executeOffEdt(command, staging);
    }

    /**
     * Captures a detached in-memory XML snapshot of the active animation and target filename
     * metadata on the Swing EDT so that XML deserialization ({@code UUSerialize.readXml}),
     * resource collection, {@code .can3} saving, ZIP archiving, and cleanup all run off the UI
     * thread.
     *
     * @param command the resolved collected-animation export command
     * @return staging state containing either an immediate failure/rejection result or the detached
     *     XML snapshot and export metadata
     */
    CollectedAnimationStaging prepareOnEdt(final ResolvedEditorFileCommand command) {
        if (!EditorFileUsePointGuard.admit(command).allowed()) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.REJECTED));
        }
        final EditorCollectedAnimationExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorCollectedAnimationExportOptions typed)) {
                return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.REJECTED));
            }
            options = typed;
        } else {
            options = new EditorCollectedAnimationExportOptions(!command.bundleScoped(), true, true);
        }
        if (options.archiveAsZip() && command.bundleScoped()) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.REJECTED));
        }
        if (!options.archiveAsZip() && !command.bundleScoped()) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.REJECTED));
        }
        if (!hasRequiredAliases()) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.UNAVAILABLE));
        }

        final Object liveAnimation = activeAnimation();
        if (liveAnimation == null) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.INVALID_STATE));
        }

        final Path target = command.file().toAbsolutePath().normalize();
        try {
            final Object serializer =
                    callSites.fileSerializeInstanceStaticField().readStatic();
            if (serializer == null) {
                return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.FAILED));
            }
            final Object xmlSnapshot = captureAnimationXmlSnapshot(serializer, liveAnimation);
            if (xmlSnapshot == null || xmlSnapshot == liveAnimation) {
                return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.FAILED));
            }

            final Object rawSourceFile = callSites.fileAnimationFile().invoke(liveAnimation);
            final File sourceAnimationFile = rawSourceFile instanceof File file ? file : null;
            final String can3FileName = deriveCan3FileName(liveAnimation, target, options.archiveAsZip());
            return new CollectedAnimationStaging(
                    null, serializer, xmlSnapshot, sourceAnimationFile, target, can3FileName, options);
        } catch (RejectedExportException rejected) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.REJECTED));
        } catch (RuntimeException failure) {
            return CollectedAnimationStaging.immediate(result(command, EditorCommandResult.Status.FAILED));
        }
    }

    /**
     * Performs target overwrite pre-checks, off-EDT XML deserialization ({@code UUSerialize.readXml}),
     * temporary staging, resource collection on the isolated clone, {@code CAnimation#saveAnimation},
     * directory/ZIP publication, and cleanup off the EDT.
     *
     * @param command the resolved collected-animation export command
     * @param staging the detached XML snapshot and metadata prepared on the EDT
     * @return the resulting editor command execution status
     */
    EditorCommandResult executeOffEdt(
            final ResolvedEditorFileCommand command, final CollectedAnimationStaging staging) {
        Objects.requireNonNull(command, "command");
        Objects.requireNonNull(staging, "staging");
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        final Path target = staging.target();
        final EditorCollectedAnimationExportOptions options = staging.options();
        if (options.archiveAsZip()
                && Files.exists(target)
                && command.overwritePolicy() == EditorOverwritePolicy.REJECT_EXISTING) {
            return result(command, EditorCommandResult.Status.REJECTED);
        }

        Path stagingDir = null;
        try {
            final Object clonedAnimation =
                    deserializeAnimation(staging.serializer(), staging.xmlSnapshot(), staging.sourceAnimationFile());
            if (clonedAnimation == null) {
                return result(command, EditorCommandResult.Status.FAILED);
            }
            final Object resourceManager =
                    callSites.fileAnimationResourceManager().invoke(clonedAnimation);
            if (resourceManager == null) {
                return result(command, EditorCommandResult.Status.FAILED);
            }

            final Path outputDir = options.archiveAsZip() ? null : resolveBundleOutputDir(target);
            stagingDir = createStagingDirectory(options.archiveAsZip(), outputDir);
            final Path srcDir = stagingDir.resolve("src").normalize();
            Files.createDirectories(srcDir);

            final String can3FileName = staging.can3FileName();
            final Path stagedCan3 = stagingDir.resolve(can3FileName).normalize();
            if (!stagedCan3.startsWith(stagingDir)) {
                return result(command, EditorCommandResult.Status.REJECTED);
            }

            if (!collectResourcesOnClone(resourceManager, srcDir, options)) {
                return result(command, EditorCommandResult.Status.FAILED);
            }

            final Object saveResult =
                    callSites.fileAnimationSaveAnimation().invoke(clonedAnimation, stagedCan3.toFile(), Boolean.FALSE);
            if (!Boolean.TRUE.equals(saveResult) || !Files.isRegularFile(stagedCan3)) {
                return result(command, EditorCommandResult.Status.FAILED);
            }

            if (options.archiveAsZip()) {
                publishDeterministicZip(stagingDir, target, command.overwritePolicy());
            } else {
                publishDirectoryBundle(stagingDir, outputDir, can3FileName, command.overwritePolicy());
            }
            return result(command, EditorCommandResult.Status.EXECUTED);
        } catch (RejectedExportException rejected) {
            return result(command, EditorCommandResult.Status.REJECTED);
        } catch (IOException | RuntimeException failure) {
            return result(command, EditorCommandResult.Status.FAILED);
        } finally {
            RecursiveDeletes.deleteQuietly(stagingDir);
        }
    }

    private boolean hasRequiredAliases() {
        return sceneContext.hasSceneAnimationAliases()
                && AnimationDeserializeContextSupport.hasRequiredAliases(resolver)
                && hasAll(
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
        return sceneContext.activeAnimation();
    }

    private Object captureAnimationXmlSnapshot(final Object serializer, final Object liveAnimation) {
        return callSites.fileSerializeWriteXml().invoke(serializer, liveAnimation, new HashMap<>());
    }

    private Object deserializeAnimation(
            final Object serializer, final Object xmlSnapshot, final File sourceAnimationFile) {
        final HashMap<Object, Object> clientProperty = AnimationDeserializeContextSupport.buildClientProperty(
                callSites.fileAnimationFileResolverCompanionStaticField(),
                callSites.fileAnimationFileResolverKey(),
                callSites.fileAnimationFileResolverCreate(),
                callSites.fileAnimationFileResolverSetSkipAll(),
                callSites.fileAnimationFileResolverSetInteractive(),
                callSites.fileAnimationFileResolverSetSavedFile(),
                callSites.fileAnimationFileResolverSetCurrentFile(),
                sourceAnimationFile);
        final Object cloned = callSites.fileSerializeReadXml().invoke(serializer, xmlSnapshot, clientProperty);
        if (cloned == null) {
            return null;
        }
        AnimationDeserializeContextSupport.setupAnimation(callSites.fileAnimationSetup(), cloned);
        return cloned;
    }

    private static Path createStagingDirectory(final boolean archiveAsZip, final Path outputDir) throws IOException {
        if (!archiveAsZip && outputDir != null) {
            final Path preferredParent = findExistingAncestorDirectory(outputDir.getParent());
            if (preferredParent != null) {
                try {
                    return Files.createTempDirectory(preferredParent, STAGING_DIR_PREFIX)
                            .toAbsolutePath()
                            .normalize();
                } catch (IOException | SecurityException unwritable) {
                    // Fall back to system temporary directory when target parent is not writable.
                }
            }
        }
        return Files.createTempDirectory(STAGING_DIR_PREFIX).toAbsolutePath().normalize();
    }

    private static Path findExistingAncestorDirectory(final Path candidate) {
        Path current = candidate;
        while (current != null) {
            if (Files.isDirectory(current)) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private boolean collectResourcesOnClone(
            final Object resourceManager, final Path srcDir, final EditorCollectedAnimationExportOptions options)
            throws IOException {
        final Object rawRefList = callSites.fileResourceManagerRefList().invoke(resourceManager);
        if (!(rawRefList instanceof Iterable<?> refList)) {
            return false;
        }
        final Map<Path, Path> copiedBySource = new LinkedHashMap<>();
        final Set<String> allocatedTopNames = new HashSet<>();
        for (Object resourceData : refList) {
            if (resourceData == null) {
                continue;
            }
            final Object ref = callSites.fileResourceDataRef().invoke(resourceData);
            if (ref == null || !callSites.fileResourceFileBaseClass().isInstance(ref)) {
                continue;
            }
            final Object rawFile = callSites.fileResourceGetSrcFile().invoke(ref);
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
                if (callSites.fileResourceLinkedGuideImagesClass().isInstance(ref)
                        || Files.isDirectory(normalizedSrc)) {
                    copiedTarget = copyDirectoryIntoSrc(normalizedSrc, srcDir, allocatedTopNames);
                } else if (callSites.fileResourceLinkedMoc3Class().isInstance(ref)) {
                    copiedTarget = copyMoc3WithSidecars(normalizedSrc, srcDir, allocatedTopNames);
                } else {
                    copiedTarget = copyRegularFileIntoSrc(normalizedSrc, srcDir, allocatedTopNames);
                }
                copiedBySource.put(normalizedSrc, copiedTarget);
            }
            callSites.fileResourceSetSrcFile().invoke(ref, copiedTarget.toFile());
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
        addStringField(fileRefs, "MotionSync", relativePaths);
        addStringField(fileRefs, "TrackCursorInfo", relativePaths);
        addStringArray(fileRefs.get("Textures"), relativePaths);
        addObjectFileArray(fileRefs.get("Expressions"), relativePaths);
        final Object rawMotions = fileRefs.get("Motions");
        if (rawMotions instanceof Map<?, ?> motionsMap) {
            for (Object value : motionsMap.values()) {
                addObjectFileArray(value, relativePaths);
            }
        }
        final Path realSourceBaseDir = sourceBaseDir.toRealPath();
        for (String relPath : relativePaths) {
            final String normalizedRel = validateSafeRelativePath(relPath);
            final Path srcFile = sourceBaseDir.resolve(normalizedRel).normalize();
            if (!srcFile.startsWith(sourceBaseDir)) {
                throw new RejectedExportException("model3.json reference escapes model directory: " + relPath);
            }
            for (Path current = srcFile;
                    current != null && !current.equals(sourceBaseDir);
                    current = current.getParent()) {
                if (Files.isSymbolicLink(current)) {
                    throw new RejectedExportException("model3.json reference traverses symbolic link: " + relPath);
                }
            }
            if (!Files.isRegularFile(srcFile, LinkOption.NOFOLLOW_LINKS)) {
                continue;
            }
            final Path realSrcFile = srcFile.toRealPath();
            if (!realSrcFile.startsWith(realSourceBaseDir)) {
                throw new RejectedExportException("model3.json reference escapes model directory: " + relPath);
            }
            final Path destFile = resolveWithin(destBundleDir, normalizedRel);
            if (destFile.getParent() != null) {
                Files.createDirectories(destFile.getParent());
            }
            Files.copy(realSrcFile, destFile, StandardCopyOption.REPLACE_EXISTING);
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
        final List<Path> stagedDirs = new ArrayList<>();
        final List<Path> stagedFiles = new ArrayList<>();
        Files.walkFileTree(stagingDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(final Path dir, final BasicFileAttributes attrs) {
                if (!dir.equals(stagingDir)) {
                    stagedDirs.add(dir);
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(final Path file, final BasicFileAttributes attrs) {
                stagedFiles.add(file);
                return FileVisitResult.CONTINUE;
            }
        });

        final Path targetCan3 = resolveWithin(outputDir, can3FileName);
        if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
            if (Files.exists(targetCan3)) {
                throw new RejectedExportException("Target .can3 file already exists");
            }
            for (Path file : stagedFiles) {
                final Path rel = stagingDir.relativize(file);
                final Path targetFile = resolveWithin(outputDir, rel.toString());
                if (Files.exists(targetFile)) {
                    throw new RejectedExportException("Target file already exists: " + rel);
                }
            }
        }

        Files.createDirectories(outputDir);
        for (Path dir : stagedDirs) {
            final Path rel = stagingDir.relativize(dir);
            final Path targetSubDir = resolveWithin(outputDir, rel.toString());
            Files.createDirectories(targetSubDir);
        }
        for (Path file : stagedFiles) {
            final Path rel = stagingDir.relativize(file);
            final Path targetFile = resolveWithin(outputDir, rel.toString());
            if (targetFile.getParent() != null) {
                Files.createDirectories(targetFile.getParent());
            }
            moveOrCopyFile(file, targetFile);
        }
    }

    private void moveOrCopyFile(final Path source, final Path target) throws IOException {
        try {
            fileMover.move(source, target);
        } catch (AtomicMoveNotSupportedException ex) {
            Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (FileSystemException ex) {
            if (isCrossDeviceMoveFailure(source, target, ex)) {
                Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                throw ex;
            }
        }
    }

    private static boolean isCrossDeviceMoveFailure(
            final Path source, final Path target, final FileSystemException ex) {
        final String reason = ex.getReason();
        if (reason != null && !reason.isBlank()) {
            final String lower = reason.toLowerCase(Locale.ROOT);
            return lower.contains("cross-device")
                    || lower.contains("exdev")
                    || lower.contains("different disk")
                    || lower.contains("not same device");
        }
        final Path sourceParent = source.getParent();
        final Path targetParent = target.getParent();
        if (sourceParent != null && targetParent != null && Files.exists(sourceParent) && Files.exists(targetParent)) {
            try {
                return !Objects.equals(Files.getFileStore(sourceParent), Files.getFileStore(targetParent));
            } catch (IOException ignored) {
                return false;
            }
        }
        return false;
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

        try (TempFiles.Handle tempZip =
                TempFiles.createIn(parent != null ? parent : stagingDir, ".turboism-collected-", ".zip")) {
            try (OutputStream fileOut = Files.newOutputStream(tempZip.path());
                    BufferedOutputStream bufferedOut = new BufferedOutputStream(fileOut, ZIP_BUFFER_BYTES);
                    ZipOutputStream zipOut = new ZipOutputStream(bufferedOut, StandardCharsets.UTF_8)) {
                zipOut.setLevel(Deflater.BEST_SPEED);
                final byte[] ioBuffer = new byte[ZIP_BUFFER_BYTES];
                for (Path file : allFiles) {
                    final String entryName =
                            stagingDir.relativize(file).toString().replace('\\', '/');
                    writeDeterministicZipEntry(zipOut, file, entryName, ioBuffer);
                }
            }
            Files.move(tempZip.path(), targetZip, StandardCopyOption.REPLACE_EXISTING);
            tempZip.retain();
        }
    }

    private static void writeDeterministicZipEntry(
            final ZipOutputStream zipOut, final Path file, final String entryName, final byte[] ioBuffer)
            throws IOException {
        final ZipEntry entry = new ZipEntry(entryName);
        entry.setLastModifiedTime(DETERMINISTIC_ZIP_TIME);
        if (isPrecompressedExtension(entryName)) {
            final StoredEntryMetadata metadata = computeStoredMetadata(file, ioBuffer);
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(metadata.size());
            entry.setCompressedSize(metadata.size());
            entry.setCrc(metadata.crc32());
        } else {
            entry.setMethod(ZipEntry.DEFLATED);
        }
        zipOut.putNextEntry(entry);
        copyFileToStream(file, zipOut, ioBuffer);
        zipOut.closeEntry();
    }

    private static boolean isPrecompressedExtension(final String entryName) {
        final int lastDot = entryName.lastIndexOf('.');
        final int lastSlash = entryName.lastIndexOf('/');
        if (lastDot <= lastSlash) {
            return false;
        }
        final String ext = entryName.substring(lastDot).toLowerCase(Locale.ROOT);
        return PRECOMPRESSED_ZIP_EXTENSIONS.contains(ext);
    }

    private static StoredEntryMetadata computeStoredMetadata(final Path file, final byte[] ioBuffer)
            throws IOException {
        final CRC32 crc = new CRC32();
        long size = 0L;
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(ioBuffer)) != -1) {
                crc.update(ioBuffer, 0, read);
                size += read;
            }
        }
        return new StoredEntryMetadata(size, crc.getValue());
    }

    private static void copyFileToStream(final Path file, final OutputStream out, final byte[] ioBuffer)
            throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            int read;
            while ((read = in.read(ioBuffer)) != -1) {
                out.write(ioBuffer, 0, read);
            }
        }
    }

    private record StoredEntryMetadata(long size, long crc32) {}

    private String deriveCan3FileName(final Object liveAnimation, final Path target, final boolean archiveAsZip) {
        if (!archiveAsZip && !Files.isDirectory(target) && target.getFileName() != null) {
            final String targetName = target.getFileName().toString();
            if (targetName.toLowerCase(Locale.ROOT).endsWith(".can3")) {
                return sanitizeFileName(targetName);
            }
        }
        final Object rawName = callSites.fileAnimationName().invoke(liveAnimation);
        String base = rawName instanceof String text && !text.isBlank() ? text : null;
        if (base == null) {
            final Object rawFile = callSites.fileAnimationFile().invoke(liveAnimation);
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

    private static EditorCommandResult result(
            final ResolvedEditorFileCommand command, final EditorCommandResult.Status status) {
        return new EditorCommandResult(status, command.commandId());
    }

    private static final class RejectedExportException extends RuntimeException {
        RejectedExportException(final String message) {
            super(message);
        }
    }

    @Override
    public void close() {
        callSites.close();
    }
}
