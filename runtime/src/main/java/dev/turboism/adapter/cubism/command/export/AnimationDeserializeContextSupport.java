package dev.turboism.adapter.cubism.command.export;

import dev.turboism.mapping.verification.resolver.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.sdk.cubism.command.EditorSceneImportOptions;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Shared synchronous helpers for non-interactive {@code .can3} animation deserialization contexts
 * ({@code UUSerialize.readXml} {@code clientProperty} map), archive {@code fileFormatVersion}
 * extraction, and atomic scene-import resource/scene rollback and Undo/Redo bookkeeping.
 *
 * <p>All host types, methods, and property keys are resolved strictly through externalized verified
 * selectors so no obfuscated host symbol or property key literal is ever hardcoded in Java.</p>
 */
public final class AnimationDeserializeContextSupport {

    /** Alias for constructing the host animation file resolver instance. */
    public static final String ANIMATION_FILE_RESOLVER_CREATE =
            "cubism.editor-command.file.animation.file-resolver.create";

    /** Alias for reading the host animation file resolver companion object. */
    public static final String ANIMATION_FILE_RESOLVER_COMPANION =
            "cubism.editor-command.file.animation.file-resolver.companion";

    /** Alias for reading the {@code clientProperty} map key from the file resolver companion. */
    public static final String ANIMATION_FILE_RESOLVER_KEY = "cubism.editor-command.file.animation.file-resolver.key";

    /** Alias for binding the saved {@code .can3} file on the host file resolver. */
    public static final String ANIMATION_FILE_RESOLVER_SET_SAVED_FILE =
            "cubism.editor-command.file.animation.file-resolver.set-saved-file";

    /** Alias for binding the current {@code .can3} file on the host file resolver. */
    public static final String ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE =
            "cubism.editor-command.file.animation.file-resolver.set-current-file";

    /** Alias for enabling non-interactive skip-all resolution on the host file resolver. */
    public static final String ANIMATION_FILE_RESOLVER_SET_SKIP_ALL =
            "cubism.editor-command.file.animation.file-resolver.set-skip-all";

    /** Alias for toggling interactive prompt resolution on the host file resolver. */
    public static final String ANIMATION_FILE_RESOLVER_SET_INTERACTIVE =
            "cubism.editor-command.file.animation.file-resolver.set-interactive";

    /** Alias for invoking {@code CAnimation.setup()} after XML deserialization. */
    public static final String ANIMATION_SETUP = "cubism.editor-command.file.animation.setup";

    /** Alias for invoking {@code CAnimation.verify$default} on Cubism Editor 5.3.00+. */
    public static final String ANIMATION_VERIFY_DEFAULT = "cubism.editor-command.file.animation.verify-default";

    /** Alias for reading the child entries of a {@code CResourceGroup}. */
    public static final String RESOURCE_GROUP_CHILDREN = "cubism.editor-command.file.resource-group.children";

    /** Alias for inserting an {@code ACResourceEntry} into a {@code CResourceGroup}. */
    public static final String RESOURCE_GROUP_ADD_ENTRY = "cubism.editor-command.file.resource-group.add-entry";

    /** Alias for removing an {@code ACResourceEntry} from a {@code CResourceGroup}. */
    public static final String RESOURCE_GROUP_REMOVE = "cubism.editor-command.file.resource-group.remove";

    private AnimationDeserializeContextSupport() {}

    /**
     * Checks whether all required non-interactive {@code .can3} deserialization aliases are bound.
     *
     * @param resolver the verified member resolver
     * @return {@code true} if all required file-resolver and {@code CAnimation.setup()} aliases are present
     */
    public static boolean hasRequiredAliases(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        return resolver.hasAlias(ANIMATION_FILE_RESOLVER_CREATE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_COMPANION)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_KEY)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_SAVED_FILE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_CURRENT_FILE)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_SKIP_ALL)
                && resolver.hasAlias(ANIMATION_FILE_RESOLVER_SET_INTERACTIVE)
                && resolver.hasAlias(ANIMATION_SETUP);
    }

    /**
     * Builds the non-interactive {@code clientProperty} map required by {@code UUSerialize.readXml}
     * when deserializing a {@code .can3} animation with linked {@code ACResource_File} entries.
     *
     * @param companionField static field handle for the file-resolver companion
     * @param keyMethod method call site returning the {@code clientProperty} key string
     * @param resolverCtor constructor call site for the host file resolver
     * @param setSkipAllMethod setter enabling skip-all recovery short-circuit
     * @param setInteractiveMethod setter disabling interactive recovery prompts
     * @param setSavedFileMethod setter binding the saved source {@code .can3} file
     * @param setCurrentFileMethod setter binding the current source {@code .can3} file
     * @param sourceFile optional source {@code .can3} file to bind for relative path resolution
     * @return populated {@code clientProperty} map containing the configured host file resolver
     */
    public static HashMap<Object, Object> buildClientProperty(
            final VerifiedFieldHandle companionField,
            final VerifiedMethodCallSite keyMethod,
            final VerifiedConstructorCallSite resolverCtor,
            final VerifiedMethodCallSite setSkipAllMethod,
            final VerifiedMethodCallSite setInteractiveMethod,
            final VerifiedMethodCallSite setSavedFileMethod,
            final VerifiedMethodCallSite setCurrentFileMethod,
            final File sourceFile) {
        Objects.requireNonNull(companionField, "companionField");
        Objects.requireNonNull(keyMethod, "keyMethod");
        Objects.requireNonNull(resolverCtor, "resolverCtor");
        Objects.requireNonNull(setSkipAllMethod, "setSkipAllMethod");
        Objects.requireNonNull(setInteractiveMethod, "setInteractiveMethod");
        Objects.requireNonNull(setSavedFileMethod, "setSavedFileMethod");
        Objects.requireNonNull(setCurrentFileMethod, "setCurrentFileMethod");
        final Object companion = companionField.readStatic();
        if (companion == null) {
            throw new IllegalStateException("Animation file resolver companion returned null");
        }
        final Object rawKey = keyMethod.invoke(companion);
        if (!(rawKey instanceof String resolverKey) || resolverKey.isBlank()) {
            throw new IllegalStateException("Animation file resolver key was null or blank");
        }
        final Object fileResolver = resolverCtor.construct();
        if (fileResolver == null) {
            throw new IllegalStateException("Animation file resolver constructor returned null");
        }
        // Configure non-interactive resolution: skip recovery prompts and disable interactive mode.
        setSkipAllMethod.invoke(fileResolver, Boolean.TRUE);
        setInteractiveMethod.invoke(fileResolver, Boolean.FALSE);
        if (sourceFile != null) {
            setSavedFileMethod.invoke(fileResolver, sourceFile);
            setCurrentFileMethod.invoke(fileResolver, sourceFile);
        }
        final HashMap<Object, Object> clientProperty = new HashMap<>(2);
        clientProperty.put(resolverKey, fileResolver);
        return clientProperty;
    }

    /**
     * Invokes {@code CAnimation.setup()} on a freshly deserialized animation object.
     *
     * @param setupMethod verified call site for {@code CAnimation.setup()}
     * @param animation the deserialized {@code CAnimation} instance
     */
    public static void setupAnimation(final VerifiedMethodCallSite setupMethod, final Object animation) {
        Objects.requireNonNull(setupMethod, "setupMethod");
        Objects.requireNonNull(animation, "animation");
        setupMethod.invoke(animation);
    }

    /**
     * Resolves the host Cubism Editor build format version via externalized constants selectors.
     *
     * @param constantsInstance static field handle for host constants
     * @param formatVersionMethod method call site returning the host format version number
     * @return the host format version as an integer, or {@code null} if unavailable
     */
    public static Integer resolveHostFormatVersion(
            final VerifiedFieldHandle constantsInstance, final VerifiedMethodCallSite formatVersionMethod) {
        final Object constants = constantsInstance.readStatic();
        if (constants == null) {
            return null;
        }
        final Object version = formatVersionMethod.invoke(constants);
        return version instanceof Number number ? number.intValue() : null;
    }

    /**
     * Reads the root XML {@code fileFormatVersion} build number from a {@code .can3} archive.
     *
     * <p><strong>Fail-open contract for unknown versions:</strong> if the archive cannot be opened
     * or has no main XML payload, this method throws {@link IllegalStateException} (fail-closed).
     * Once the main XML payload is extracted, a missing, blank, negative, or unparseable
     * {@code fileFormatVersion} attribute (or malformed XML) intentionally returns {@code -1L} so
     * callers comparing {@code sourceFormatVersion > hostFormatVersion} fail open and delegate full
     * validation to {@code UUSerialize.readXml}. This mirrors
     * {@code VerifiedPartPackageCommandExecutor} and preserves compatibility with legacy or
     * third-party archives that omit or vary the build-version attribute.</p>
     *
     * @param archiveFormatInstance static field handle for {@code ArchiveFormat}
     * @param archiveFormatTagMainXml method call site returning the main XML tag name
     * @param serializeDefInstance static field handle for {@code SerializeDef}
     * @param serializeDefVersionKey method call site returning the format-version attribute name
     * @param archiveReaderCreate constructor call site for {@code ArchiveReader(File)}
     * @param archiveReaderFirstByTag method call site reading the first archive entry by tag
     * @param archiveReaderClose method call site closing {@code ArchiveReader}
     * @param file path to the {@code .can3} archive
     * @return parsed non-negative build format version, or {@code -1L} when the version attribute
     *     is missing or unparseable (intentional fail-open sentinel for version gates)
     */
    public static long readCan3FormatBuildVersion(
            final VerifiedFieldHandle archiveFormatInstance,
            final VerifiedMethodCallSite archiveFormatTagMainXml,
            final VerifiedFieldHandle serializeDefInstance,
            final VerifiedMethodCallSite serializeDefVersionKey,
            final VerifiedConstructorCallSite archiveReaderCreate,
            final VerifiedMethodCallSite archiveReaderFirstByTag,
            final VerifiedMethodCallSite archiveReaderClose,
            final Path file) {
        final Object archiveFormat = archiveFormatInstance.readStatic();
        if (archiveFormat == null) {
            throw new IllegalStateException("ArchiveFormat instance returned null");
        }
        final Object rawTag = archiveFormatTagMainXml.invoke(archiveFormat);
        if (!(rawTag instanceof String mainXmlTag) || mainXmlTag.isBlank()) {
            throw new IllegalStateException("ArchiveFormat main XML tag was null or blank");
        }
        final Object serializeDef = serializeDefInstance.readStatic();
        if (serializeDef == null) {
            throw new IllegalStateException("SerializeDef instance returned null");
        }
        final Object rawKey = serializeDefVersionKey.invoke(serializeDef);
        if (!(rawKey instanceof String versionAttrKey) || versionAttrKey.isBlank()) {
            throw new IllegalStateException("SerializeDef file format version key was null or blank");
        }
        Object archiveReader = null;
        try {
            archiveReader = archiveReaderCreate.construct(file.toFile());
            if (archiveReader == null) {
                throw new IllegalStateException("ArchiveReader constructor returned null");
            }
            final Object rawXml = archiveReaderFirstByTag.invoke(archiveReader, mainXmlTag);
            if (!(rawXml instanceof byte[] xmlBytes) || xmlBytes.length == 0) {
                throw new IllegalStateException("Archive did not contain main XML bytes");
            }
            return parseXmlRootBuildVersion(xmlBytes, versionAttrKey);
        } finally {
            if (archiveReader != null) {
                try {
                    archiveReaderClose.invoke(archiveReader);
                } catch (RuntimeException ignored) {
                    // Best-effort archive reader close.
                }
            }
        }
    }

    /**
     * Parses the numeric build-version attribute from the root element of an XML payload using
     * hardened StAX (DTD and external entities disabled).
     *
     * <p>Intentionally returns {@code -1L} when the attribute is absent, blank, negative, or
     * non-numeric, or when XML parsing fails, so downstream version gates
     * ({@code sourceVersion > hostVersion}) fail open for unknown versions and let the host
     * deserializer perform authoritative validation.</p>
     *
     * @param xmlBytes raw XML bytes
     * @param versionAttrKey attribute name on the root XML element
     * @return parsed non-negative build version, or {@code -1L} if absent or unparseable
     */
    public static long parseXmlRootBuildVersion(final byte[] xmlBytes, final String versionAttrKey) {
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

    /**
     * Snapshots the current identity set of child elements returned by a list-producing host getter.
     *
     * @param childrenGetter verified call site returning a {@link List} of children
     * @param owner host receiver object
     * @return identity-based snapshot set of current elements
     */
    public static Set<Object> snapshotIdentityList(final VerifiedMethodCallSite childrenGetter, final Object owner) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawChildren = childrenGetter.invoke(owner);
        if (rawChildren instanceof List<?> children) {
            snapshot.addAll(children);
        }
        return snapshot;
    }

    /**
     * Collects elements currently present in a host list that were not in the pre-mutation snapshot.
     *
     * @param childrenGetter verified call site returning a {@link List} of children
     * @param owner host receiver object
     * @param existingEntries identity snapshot captured before mutation
     * @return list of newly added elements in iteration order
     */
    public static List<Object> collectAddedEntries(
            final VerifiedMethodCallSite childrenGetter, final Object owner, final Set<Object> existingEntries) {
        final Object rawChildren = childrenGetter.invoke(owner);
        if (!(rawChildren instanceof List<?> currentChildren)) {
            return List.of();
        }
        final List<Object> added = new ArrayList<>();
        for (final Object entry : currentChildren) {
            if (entry != null && !existingEntries.contains(entry)) {
                added.add(entry);
            }
        }
        return added;
    }

    /**
     * Removes a list of added {@code ACResourceEntry} objects from a {@code CResourceGroup} in
     * reverse order and refreshes the resource manager map.
     *
     * @param removeMethod call site for {@code CResourceGroup.remove(ACResourceEntry)}
     * @param updateMapMethod call site for {@code CResourceManager.updateMap()}
     * @param resourceManager target {@code CResourceManager}
     * @param rootGroup target {@code CResourceGroup}
     * @param addedResources entries to remove
     */
    public static void removeResourceEntries(
            final VerifiedMethodCallSite removeMethod,
            final VerifiedMethodCallSite updateMapMethod,
            final Object resourceManager,
            final Object rootGroup,
            final List<Object> addedResources) {
        for (int i = addedResources.size() - 1; i >= 0; i--) {
            removeMethod.invoke(rootGroup, addedResources.get(i));
        }
        if (!addedResources.isEmpty()) {
            updateMapMethod.invoke(resourceManager);
        }
    }

    /**
     * Restores previously removed {@code ACResourceEntry} objects into a {@code CResourceGroup}
     * and refreshes the resource manager map.
     *
     * @param addEntryMethod call site for {@code CResourceGroup.add(ACResourceEntry, int)}
     * @param updateMapMethod call site for {@code CResourceManager.updateMap()}
     * @param resourceManager target {@code CResourceManager}
     * @param rootGroup target {@code CResourceGroup}
     * @param addedResources entries to re-insert
     */
    public static void restoreResourceEntries(
            final VerifiedMethodCallSite addEntryMethod,
            final VerifiedMethodCallSite updateMapMethod,
            final Object resourceManager,
            final Object rootGroup,
            final List<Object> addedResources) {
        for (final Object addedResource : addedResources) {
            addEntryMethod.invoke(rootGroup, addedResource, Integer.valueOf(-1));
        }
        if (!addedResources.isEmpty()) {
            updateMapMethod.invoke(resourceManager);
        }
    }

    /**
     * Best-effort rollback of any {@code ACResourceEntry} objects added since the snapshot.
     *
     * @param childrenGetter call site for {@code CResourceGroup.getChildren()}
     * @param removeMethod call site for {@code CResourceGroup.remove(ACResourceEntry)}
     * @param updateMapMethod call site for {@code CResourceManager.updateMap()}
     * @param resourceManager target {@code CResourceManager}
     * @param rootGroup target {@code CResourceGroup}
     * @param existingEntries identity snapshot captured before mutation
     */
    public static void rollbackAddedResourceEntries(
            final VerifiedMethodCallSite childrenGetter,
            final VerifiedMethodCallSite removeMethod,
            final VerifiedMethodCallSite updateMapMethod,
            final Object resourceManager,
            final Object rootGroup,
            final Set<Object> existingEntries) {
        try {
            final List<Object> added = collectAddedEntries(childrenGetter, rootGroup, existingEntries);
            removeResourceEntries(removeMethod, updateMapMethod, resourceManager, rootGroup, added);
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    /**
     * Best-effort rollback of any scene documents added since the snapshot.
     *
     * @param sceneDocsGetter call site for {@code CAnimationContent.getSceneDocs()}
     * @param deleteSceneMethod call site for {@code CAnimationContent.deleteScene(...)}
     * @param content target {@code CAnimationContent}
     * @param existingSceneDocs identity snapshot captured before mutation
     */
    public static void rollbackAddedSceneDocs(
            final VerifiedMethodCallSite sceneDocsGetter,
            final VerifiedMethodCallSite deleteSceneMethod,
            final Object content,
            final Set<Object> existingSceneDocs) {
        try {
            final List<Object> addedDocs = collectAddedEntries(sceneDocsGetter, content, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                deleteSceneMethod.invoke(content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    /**
     * Filters source animation scenes according to requested scene names and/or GUIDs.
     *
     * @param sceneNameMethod call site for scene name getter
     * @param sceneGuidMethod call site for scene GUID getter
     * @param guidValueMethod call site unwrapping the GUID string value
     * @param sourceScenes all scenes from the source animation
     * @param options scene import filtering options
     * @return immutable list of matching scenes, or {@code null} if any requested name/GUID was missing
     */
    public static List<Object> filterScenesForImport(
            final VerifiedMethodCallSite sceneNameMethod,
            final VerifiedMethodCallSite sceneGuidMethod,
            final VerifiedMethodCallSite guidValueMethod,
            final List<Object> sourceScenes,
            final EditorSceneImportOptions options) {
        final Set<String> requestedNames = new LinkedHashSet<>(options.sceneNames());
        final Set<String> requestedGuids = new LinkedHashSet<>(options.sceneGuids());
        if (requestedNames.isEmpty() && requestedGuids.isEmpty()) {
            return sourceScenes;
        }
        final Set<String> matchedNames = new LinkedHashSet<>();
        final Set<String> matchedGuids = new LinkedHashSet<>();
        final List<Object> selected = new ArrayList<>();
        for (final Object scene : sourceScenes) {
            boolean matched = false;
            if (!requestedNames.isEmpty()) {
                final Object rawName = sceneNameMethod.invoke(scene);
                if (rawName instanceof String name && requestedNames.contains(name)) {
                    matchedNames.add(name);
                    matched = true;
                }
            }
            if (!requestedGuids.isEmpty()) {
                final Object rawGuid = sceneGuidMethod.invoke(scene);
                final Object unwrapped = rawGuid != null ? guidValueMethod.invoke(rawGuid) : null;
                if (unwrapped instanceof String guid && requestedGuids.contains(guid)) {
                    matchedGuids.add(guid);
                    matched = true;
                }
            }
            if (matched) {
                selected.add(scene);
            }
        }
        if (selected.isEmpty()
                || !matchedNames.containsAll(requestedNames)
                || !matchedGuids.containsAll(requestedGuids)) {
            return null;
        }
        return List.copyOf(selected);
    }

    /**
     * Appends an optional tag suffix to a copied scene when requested.
     *
     * @param getTagMethod call site for reading the scene tag
     * @param setTagMethod call site for updating the scene tag
     * @param copiedScene copied scene instance
     * @param tagSuffix optional suffix to append
     */
    public static void applySceneTagSuffixIfPresent(
            final VerifiedMethodCallSite getTagMethod,
            final VerifiedMethodCallSite setTagMethod,
            final Object copiedScene,
            final Optional<String> tagSuffix) {
        if (tagSuffix.isEmpty()) {
            return;
        }
        final String suffix = tagSuffix.get();
        final Object rawTag = getTagMethod.invoke(copiedScene);
        final String existingTag = rawTag instanceof String tag ? tag : "";
        final String updatedTag = existingTag.isBlank() ? suffix : existingTag + " " + suffix;
        setTagMethod.invoke(copiedScene, updatedTag);
    }
}
