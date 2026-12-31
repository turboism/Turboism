package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.ui.host.EdtDispatch;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 * import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;
 *
 * /** Package-private executor for model part-package export, import, and inspection commands. */
final class VerifiedPartPackageCommandExecutor {

    private final VerifiedEditorFileCommandOperations ops;

    VerifiedPartPackageCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    EditorCommandResult exportModelPartPackage(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (command.options().isEmpty()
                || !(command.options().get() instanceof EditorModelPartPackageExportOptions options)) {
            return rejected(command);
        }
        if (!hasPartPackageExportSelectors()) {
            return unavailable(command);
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            return unavailable(command);
        }
        if (!hasExtension(command.file(), expectedExtension)) {
            return rejected(command);
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            return unavailable(command);
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        final Object compressFast = ops.callSites(ops.resolver)
                .filePartPackageSerializerCompressFastStaticField()
                .readStatic();
        final Object companion = ops.callSites(ops.resolver)
                .filePartPackageDataCompanionStaticField()
                .readStatic();
        if (serializer == null || compressFast == null || companion == null) {
            return unavailable(command);
        }
        final record PartPackageExportStage(EditorCommandResult earlyResult, Object exportData) {}
        final PartPackageExportStage staged = EdtDispatch.call(PART_PACKAGE_EXPORT_LABEL, () -> {
            final Object app = CommandAppInstanceRouting.invokeAppInstance(
                    ops.callSites(ops.resolver), ops.resolver, ops.appInstanceAlias);
            if (app == null) return new PartPackageExportStage(unavailable(command), null);
            final Object editMode = ops.callSites(ops.resolver)
                    .filePartPackageAppCurrentEditMode()
                    .invoke(app);
            if (!ops.callSites(ops.resolver).filePartPackageEditModeMainClass().isInstance(editMode)) {
                return new PartPackageExportStage(invalidState(command), null);
            }
            final Object modelSource = ops.activeModelSource();
            if (modelSource == null) return new PartPackageExportStage(invalidState(command), null);
            final Object rawParts =
                    ops.callSites(ops.resolver).fileModelAllParts().invoke(modelSource);
            if (!(rawParts instanceof List<?> allParts)) return new PartPackageExportStage(failed(command), null);
            final Map<String, Object> partsById = new LinkedHashMap<>();
            for (Object part : allParts) {
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(part);
                if (id != null) {
                    partsById.put(id.toString(), part);
                }
            }
            final java.util.LinkedHashSet<Object> targets = new java.util.LinkedHashSet<>();
            for (PartId requestedId : options.partIds()) {
                final Object part = partsById.get(requestedId.value());
                if (part == null) {
                    return new PartPackageExportStage(rejected(command), null);
                }
                if (options.includeDescendants()
                        && ops.callSites(ops.resolver)
                                .filePartPackagePartSourceClass()
                                .isInstance(part)) {
                    final Object rawDesc = ops.callSites(ops.resolver)
                            .filePartPackagePartAllDescendants()
                            .invoke(part, Boolean.TRUE);
                    if (rawDesc instanceof List<?> descendants && !descendants.isEmpty()) {
                        targets.addAll(descendants);
                    } else {
                        targets.add(part);
                    }
                } else {
                    targets.add(part);
                }
            }
            if (targets.isEmpty()) {
                return new PartPackageExportStage(rejected(command), null);
            }
            final Object exportData = ops.callSites(ops.resolver)
                    .filePartPackageCompanionExport()
                    .invoke(companion, editMode, modelSource, new ArrayList<>(targets));
            if (exportData == null) {
                return new PartPackageExportStage(failed(command), null);
            }
            return new PartPackageExportStage(null, exportData);
        });
        if (staged.earlyResult() != null) {
            return staged.earlyResult();
        }
        // Serialize, compress, and write the isolated PartExportData snapshot off the Swing EDT.
        try {
            final Object written = ops.callSites(ops.resolver)
                    .filePartPackageSerializerWriteFile()
                    .invoke(
                            serializer,
                            command.file().toFile(),
                            staged.exportData(),
                            Boolean.FALSE,
                            compressFast,
                            null,
                            new HashMap<String, Object>(),
                            Boolean.FALSE,
                            hostBuildVersion);
            return Boolean.TRUE.equals(written) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult importModelPartPackage(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final EditorModelPartPackageImportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorModelPartPackageImportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorModelPartPackageImportOptions.defaults();
        }
        if (!hasPartPackageImportSelectors()) {
            return unavailable(command);
        }
        if (options.targetParentPartId().isPresent() && !hasPartPackageSelectionSelectors()) {
            return unavailable(command);
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            return unavailable(command);
        }
        if (!hasExtension(command.file(), expectedExtension)) {
            return rejected(command);
        }
        if (!isReadablePartPackageFile(command.file())) {
            return rejected(command);
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            return unavailable(command);
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        final Object companion = ops.callSites(ops.resolver)
                .filePartPackageDataCompanionStaticField()
                .readStatic();
        if (serializer == null || companion == null) {
            return unavailable(command);
        }
        // Preflight XML format build version off the EDT before deserialization.
        // Fail closed when the header version is missing/unparseable or strictly newer than the host.
        final long fileBuildVersion = readPartPackageFormatBuildVersion(command.file());
        if (fileBuildVersion < 0L || fileBuildVersion > hostBuildVersion.longValue()) {
            return rejected(command);
        }
        final Object deserialized;
        try {
            // Pass showDialog = false so host deserialization never triggers a modal Swing dialog.
            deserialized = ops.callSites(ops.resolver)
                    .filePartPackageSerializerReadFile()
                    .invoke(
                            serializer,
                            command.file().toFile(),
                            new HashMap<String, Object>(),
                            hostBuildVersion,
                            Boolean.FALSE);
        } catch (RuntimeException failure) {
            return failed(command);
        }
        if (!ops.callSites(ops.resolver).filePartPackageDataClass().isInstance(deserialized)) {
            return rejected(command);
        }
        return EdtDispatch.call(PART_PACKAGE_IMPORT_LABEL, () -> {
            final Object app = CommandAppInstanceRouting.invokeAppInstance(
                    ops.callSites(ops.resolver), ops.resolver, ops.appInstanceAlias);
            if (app == null) return unavailable(command);
            final Object editMode = ops.callSites(ops.resolver)
                    .filePartPackageAppCurrentEditMode()
                    .invoke(app);
            if (!ops.callSites(ops.resolver).filePartPackageEditModeMainClass().isInstance(editMode)) {
                return invalidState(command);
            }
            final Object modelSource = ops.activeModelSource();
            if (modelSource == null) return invalidState(command);
            if (options.conflictPolicy() == EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT
                    && hasPartPackageIdConflict(modelSource, deserialized)) {
                return rejected(command);
            }
            Object targetParentPart = null;
            if (options.targetParentPartId().isPresent()) {
                targetParentPart = findPartById(
                        modelSource, options.targetParentPartId().get().value());
                if (targetParentPart == null) {
                    return rejected(command);
                }
            }
            final Object clipboardContext = ops.callSites(ops.resolver)
                    .newFilePartPackageClipboardContextCreate()
                    .construct();
            if (clipboardContext == null) {
                return failed(command);
            }
            Object selector = null;
            List<Object> priorSelection = null;
            if (targetParentPart != null) {
                if (!hasPartPackageSelectionSelectors()) {
                    return unavailable(command);
                }
                selector = ops.callSites(ops.resolver)
                        .filePartPackageEditModeSelector()
                        .invoke(editMode);
                if (selector == null) {
                    return failed(command);
                }
                final Object selected = ops.callSites(ops.resolver)
                        .filePartPackageSelectorSelectedObjects()
                        .invoke(selector);
                priorSelection = snapshotSelection(selected);
                if (priorSelection == null) {
                    return failed(command);
                }
                ops.callSites(ops.resolver).filePartPackageSelectorClear().invoke(selector);
                ops.callSites(ops.resolver).filePartPackageSelectorAdd().invoke(selector, targetParentPart, 0);
            }
            try {
                // PartExportData$a.a(...) natively wraps all merged parts, deformers, parameters,
                // textures, and brushes inside one GroupUndo transaction via editMode.beginEdit(...).
                ops.callSites(ops.resolver)
                        .filePartPackageCompanionImport()
                        .invoke(companion, editMode, modelSource, deserialized, clipboardContext);
                ops.callSites(ops.resolver)
                        .filePartPackageAppResetTextureInput()
                        .invoke(app);
                return executed(command);
            } finally {
                if (selector != null && priorSelection != null) {
                    try {
                        ops.callSites(ops.resolver)
                                .filePartPackageSelectorClear()
                                .invoke(selector);
                        for (Object item : priorSelection) {
                            ops.callSites(ops.resolver)
                                    .filePartPackageSelectorAdd()
                                    .invoke(selector, item, 0);
                        }
                    } catch (RuntimeException ignored) {
                        // Best-effort selection restoration after native import.
                    }
                }
            }
        });
    }

    /**
     * Performs a read-only, modal-free preflight inspection of a {@code .cmp3} part package file.
     *
     * @param file path to the authorized {@code .cmp3} file
     * @return preflight summary containing format build compatibility and packaged asset counts
     */
    PartPackageSummary inspectModelPartPackage(final Path file) {
        Objects.requireNonNull(file, "file");
        if (!hasPartPackageInspectSelectors()) {
            throw new UnsupportedOperationException("Part package inspection selectors are unavailable.");
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            throw new UnsupportedOperationException("Part package extension selector is unavailable.");
        }
        if (!hasExtension(file, expectedExtension)) {
            throw new IllegalArgumentException("Expected ." + expectedExtension + " part package file.");
        }
        if (!isReadablePartPackageFile(file)) {
            throw new IllegalArgumentException(
                    "Part package file is missing, unreadable, empty, or exceeds size limit.");
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            throw new UnsupportedOperationException("Host format build version is unavailable.");
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        if (serializer == null) {
            throw new UnsupportedOperationException("Part package serializer instance is unavailable.");
        }
        final long fileBuildVersion = readPartPackageFormatBuildVersion(file);
        final boolean compatible = fileBuildVersion >= 0L && fileBuildVersion <= hostBuildVersion.longValue();
        if (!compatible) {
            return new PartPackageSummary(
                    fileBuildVersion, hostBuildVersion, false, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of());
        }
        final Object deserialized = ops.callSites(ops.resolver)
                .filePartPackageSerializerReadFile()
                .invoke(serializer, file.toFile(), new HashMap<String, Object>(), hostBuildVersion, Boolean.FALSE);
        if (!ops.callSites(ops.resolver).filePartPackageDataClass().isInstance(deserialized)) {
            throw new IllegalArgumentException("File does not contain a valid Cubism PartExportData payload.");
        }
        return summarizePartExportData(deserialized, fileBuildVersion, hostBuildVersion);
    }

    private PartPackageSummary summarizePartExportData(
            final Object exportData, final long fileBuildVersion, final int hostBuildVersion) {
        final List<?> copyObjects = asList(
                ops.callSites(ops.resolver).filePartPackageDataCopyObjects().invoke(exportData));
        final List<?> paramsCopied = asList(
                ops.callSites(ops.resolver).filePartPackageDataParamsCopied().invoke(exportData));
        final List<?> targetDeformers = asList(
                ops.callSites(ops.resolver).filePartPackageDataTargetDeformers().invoke(exportData));
        final List<?> paramsDeformers = asList(
                ops.callSites(ops.resolver).filePartPackageDataParamsDeformers().invoke(exportData));
        final int modelImageCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataModelImages().invoke(exportData));
        final int rawImageCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataRawImages().invoke(exportData));
        final int textureAtlasCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataTextureAtlases().invoke(exportData));
        final int brushCount = asList(
                        ops.callSites(ops.resolver).filePartPackageDataBrushes().invoke(exportData))
                .size();

        final java.util.LinkedHashSet<PartId> partIds = new java.util.LinkedHashSet<>();
        int partCount = 0;
        for (Object obj : copyObjects) {
            if (ops.callSites(ops.resolver).filePartPackagePartSourceClass().isInstance(obj)) {
                partCount++;
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(obj);
                if (id != null && !id.toString().isBlank()) {
                    partIds.add(new PartId(id.toString()));
                }
            }
        }
        final java.util.LinkedHashSet<String> parameterIds = new java.util.LinkedHashSet<>();
        collectParameterIds(paramsCopied, parameterIds);
        collectParameterIds(paramsDeformers, parameterIds);
        return new PartPackageSummary(
                fileBuildVersion,
                hostBuildVersion,
                true,
                copyObjects.size(),
                partCount,
                targetDeformers.size(),
                parameterIds.size(),
                modelImageCount,
                rawImageCount,
                textureAtlasCount,
                brushCount,
                List.copyOf(partIds),
                List.copyOf(parameterIds));
    }

    private void collectParameterIds(final List<?> params, final Set<String> out) {
        for (Object param : params) {
            final Object id = ops.callSites(ops.resolver).fileParamGetId().invoke(param);
            if (id != null && !id.toString().isBlank()) {
                out.add(id.toString());
            }
        }
    }

    private boolean hasPartPackageIdConflict(final Object modelSource, final Object exportData) {
        final java.util.HashSet<String> existingPartIds = new java.util.HashSet<>();
        final Object rawParts = ops.callSites(ops.resolver).fileModelAllParts().invoke(modelSource);
        if (rawParts instanceof List<?> parts) {
            for (Object part : parts) {
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(part);
                if (id != null) existingPartIds.add(id.toString());
            }
        }
        for (Object obj : asList(
                ops.callSites(ops.resolver).filePartPackageDataCopyObjects().invoke(exportData))) {
            if (ops.callSites(ops.resolver).filePartPackagePartSourceClass().isInstance(obj)) {
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(obj);
                if (id != null && existingPartIds.contains(id.toString())) {
                    return true;
                }
            }
        }
        final java.util.HashSet<String> existingParamIds = new java.util.HashSet<>();
        final Object rawParams =
                ops.callSites(ops.resolver).fileModelAllParameters().invoke(modelSource);
        if (rawParams instanceof List<?> params) {
            for (Object param : params) {
                final Object id = ops.callSites(ops.resolver).fileParamGetId().invoke(param);
                if (id != null) existingParamIds.add(id.toString());
            }
        }
        final java.util.LinkedHashSet<String> incomingParams = new java.util.LinkedHashSet<>();
        collectParameterIds(
                asList(ops.callSites(ops.resolver)
                        .filePartPackageDataParamsCopied()
                        .invoke(exportData)),
                incomingParams);
        collectParameterIds(
                asList(ops.callSites(ops.resolver)
                        .filePartPackageDataParamsDeformers()
                        .invoke(exportData)),
                incomingParams);
        for (String paramId : incomingParams) {
            if (existingParamIds.contains(paramId)) {
                return true;
            }
        }
        return false;
    }

    private Object findPartById(final Object modelSource, final String partId) {
        final Object rawParts = ops.callSites(ops.resolver).fileModelAllParts().invoke(modelSource);
        if (!(rawParts instanceof List<?> parts)) {
            return null;
        }
        for (Object part : parts) {
            final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(part);
            if (id != null && partId.equals(id.toString())) {
                return part;
            }
        }
        return null;
    }

    private String resolvePartPackageExtension() {
        final Object constants = ops.callSites(ops.resolver)
                .filePartPackageConstantsInstanceStaticField()
                .readStatic();
        if (constants == null) return null;
        final Object ext =
                ops.callSites(ops.resolver).filePartPackageFileExtension().invoke(constants);
        return ext == null ? null : ext.toString().toLowerCase(Locale.ROOT);
    }

    private Integer resolveHostFormatBuildVersion() {
        final Object constants = ops.callSites(ops.resolver)
                .filePartPackageConstantsInstanceStaticField()
                .readStatic();
        if (constants == null) return null;
        final Object ver =
                ops.callSites(ops.resolver).filePartPackageFormatVersion().invoke(constants);
        return ver instanceof Number number ? number.intValue() : null;
    }

    private long readPartPackageFormatBuildVersion(final Path file) {
        if (!ops.hasAll(
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY)) {
            return -1L;
        }
        Object archiveReader = null;
        try {
            final Object archiveFormat = ops.callSites(ops.resolver)
                    .filePartPackageArchiveFormatInstanceStaticField()
                    .readStatic();
            if (archiveFormat == null) return -1L;
            final Object rawTag = ops.callSites(ops.resolver)
                    .filePartPackageArchiveFormatTagMainXml()
                    .invoke(archiveFormat);
            if (!(rawTag instanceof String mainXmlTag) || mainXmlTag.isBlank()) return -1L;

            final Object serializeDef = ops.callSites(ops.resolver)
                    .filePartPackageSerializeDefInstanceStaticField()
                    .readStatic();
            if (serializeDef == null) return -1L;
            final Object rawKey = ops.callSites(ops.resolver)
                    .filePartPackageSerializeDefVersionKey()
                    .invoke(serializeDef);
            if (!(rawKey instanceof String attrKey) || attrKey.isBlank()) return -1L;

            archiveReader = ops.callSites(ops.resolver)
                    .newFilePartPackageArchiveReaderCreate()
                    .construct(file.toFile());
            if (archiveReader == null) return -1L;
            final Object rawXml = ops.callSites(ops.resolver)
                    .filePartPackageArchiveReaderFirstByTag()
                    .invoke(archiveReader, mainXmlTag);
            if (!(rawXml instanceof byte[] xmlBytes) || xmlBytes.length == 0) return -1L;
            return parseXmlRootBuildVersion(xmlBytes, attrKey);
        } catch (RuntimeException ignored) {
            return -1L;
        } finally {
            if (archiveReader != null) {
                try {
                    ops.callSites(ops.resolver)
                            .filePartPackageArchiveReaderClose()
                            .invoke(archiveReader);
                } catch (RuntimeException ignored) {
                    // Best-effort archive reader close.
                }
            }
        }
    }

    private static long parseXmlRootBuildVersion(final byte[] xmlBytes, final String versionAttrKey) {
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.FALSE);
        XMLStreamReader xmlReader = null;
        try {
            xmlReader = factory.createXMLStreamReader(new ByteArrayInputStream(xmlBytes));
            while (xmlReader.hasNext()) {
                if (xmlReader.next() == XMLStreamConstants.START_ELEMENT) {
                    final String rawValue = xmlReader.getAttributeValue(null, versionAttrKey);
                    if (rawValue == null || rawValue.isBlank()) {
                        return -1L;
                    }
                    final long parsed = Long.parseLong(rawValue.trim());
                    return parsed >= 0L ? parsed : -1L;
                }
            }
            return -1L;
        } catch (XMLStreamException | NumberFormatException ignored) {
            return -1L;
        } finally {
            if (xmlReader != null) {
                try {
                    xmlReader.close();
                } catch (XMLStreamException ignored) {
                    // Best-effort StAX reader close.
                }
            }
        }
    }

    private static List<Object> snapshotSelection(final Object selected) {
        if (selected == null) {
            return List.of();
        }
        if (selected instanceof Collection<?> collection) {
            return new ArrayList<>(collection);
        }
        if (selected instanceof Iterable<?> iterable) {
            final List<Object> copy = new ArrayList<>();
            for (Object item : iterable) {
                copy.add(item);
            }
            return copy;
        }
        if (selected instanceof Object[] array) {
            final List<Object> copy = new ArrayList<>(array.length);
            for (Object item : array) {
                copy.add(item);
            }
            return copy;
        }
        return null;
    }

    private boolean hasPartPackageSelectionSelectors() {
        return ops.hasAll(
                PART_PACKAGE_EDIT_MODE_SELECTOR,
                PART_PACKAGE_SELECTOR_SELECTED_OBJECTS,
                PART_PACKAGE_SELECTOR_CLEAR,
                PART_PACKAGE_SELECTOR_ADD);
    }

    private boolean hasPartPackageExportSelectors() {
        return ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARTS,
                OBJECT_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                PART_PACKAGE_EDIT_MODE_MAIN,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_PART_ALL_DESCENDANTS,
                PART_PACKAGE_DATA_COMPANION,
                PART_PACKAGE_COMPANION_EXPORT,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_COMPRESS_FAST,
                PART_PACKAGE_SERIALIZER_WRITE_FILE);
    }

    private boolean hasPartPackageImportSelectors() {
        return ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARTS,
                MODEL_ALL_PARAMETERS,
                OBJECT_GET_ID,
                PARAM_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                PART_PACKAGE_APP_RESET_TEXTURE_INPUT,
                PART_PACKAGE_EDIT_MODE_MAIN,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_DATA_CLASS,
                PART_PACKAGE_DATA_COMPANION,
                PART_PACKAGE_DATA_COPY_OBJECTS,
                PART_PACKAGE_DATA_PARAMS_COPIED,
                PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                PART_PACKAGE_COMPANION_IMPORT,
                PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_READ_FILE,
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY);
    }

    private boolean hasPartPackageInspectSelectors() {
        return ops.hasAll(
                OBJECT_GET_ID,
                PARAM_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_DATA_CLASS,
                PART_PACKAGE_DATA_COPY_OBJECTS,
                PART_PACKAGE_DATA_PARAMS_COPIED,
                PART_PACKAGE_DATA_TARGET_DEFORMERS,
                PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                PART_PACKAGE_DATA_MODEL_IMAGES,
                PART_PACKAGE_DATA_RAW_IMAGES,
                PART_PACKAGE_DATA_TEXTURE_ATLASES,
                PART_PACKAGE_DATA_BRUSHES,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_READ_FILE,
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY);
    }

    private static boolean hasExtension(final Path file, final String expectedExt) {
        final Path fileName = file.getFileName();
        if (fileName == null) return false;
        final String lower = fileName.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith("." + expectedExt.toLowerCase(Locale.ROOT));
    }

    private static boolean isReadablePartPackageFile(final Path file) {
        try {
            if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
                return false;
            }
            final long size = Files.size(file);
            return size > 0 && size <= MAX_PART_PACKAGE_BYTES;
        } catch (IOException failure) {
            return false;
        }
    }

    private static List<?> asList(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static int mapSize(final Object value) {
        return value instanceof Map<?, ?> map ? map.size() : 0;
    }
}
