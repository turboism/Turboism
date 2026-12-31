package dev.turboism.adapter.cubism.workspace;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.lifecycle.ProjectContentIdentity;
import dev.turboism.adapter.ui.AdapterHostException;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.MethodHandleCache;
import dev.turboism.diagnostics.SafeModeDiagnostic;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.ProjectWorkspaceAliases;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectResourceSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.ResourceKind;
import dev.turboism.sdk.cubism.WorkspaceSnapshot;
import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;

/** Project/workspace HostOperations backed only by exact verified selectors and reviewed host types. */
public final class VerifiedProjectWorkspaceHostOperations implements ProjectWorkspaceAdapter.HostOperations {

    static final EditorCallSiteScope<GeneratedProjectWorkspaceCallSites> WORKSPACE_CALL_SITES =
            new EditorCallSiteScope<>(
                    GeneratedProjectWorkspaceCallSites::bind,
                    GeneratedProjectWorkspaceCallSites::isClosed,
                    GeneratedProjectWorkspaceCallSites::close);
    static final EditorCallSiteScope<GeneratedWorkspacePanelCallSites> PANEL_CALL_SITES = new EditorCallSiteScope<>(
            GeneratedWorkspacePanelCallSites::bind,
            GeneratedWorkspacePanelCallSites::isClosed,
            GeneratedWorkspacePanelCallSites::close);
    /** Host obfuscated names loaded once from the reviewed host-symbols table. */
    private static final String HOST_DOCUMENT_CONTENT_GETTER = hostSymbol("documentContentGetter");

    private static final String HOST_OPENED_DOCUMENT_CONTENT_GETTER = hostSymbol("openedDocumentContentGetter");
    private static final String MODELING_DOCUMENT_CLASS = "com.live2d.cubism.doc.modeling.CModelingDocument";
    private static final String ANIMATION_SCENE_DOCUMENT_CLASS = "com.live2d.cubism.doc.animation.CSceneDocument";
    private static final String ANIMATION_CONTENT_CLASS = "com.live2d.cubism.doc.animation.CAnimationFileContent";
    private static final String GAME_DATA_DOCUMENT_CLASS = "com.live2d.cubism.doc.gameData.CGameDataDocument";
    private static final String PHYSICS_SETTINGS_DOCUMENT_CLASS =
            "com.live2d.cubism.doc.gameData.physics.CPhysicsSettingsDocument";
    private static final Pattern SEGMENT_DISALLOWED = Pattern.compile("[^A-Za-z0-9._-]");
    private static final Pattern SEGMENT_DASHES = Pattern.compile("-+");
    private static final Pattern SEGMENT_EDGES = Pattern.compile("^[-.]+|[-.]+$");

    private static final String IMAGE_DOCUMENT_CLASS = hostSymbol("imageDocumentClass");
    private static final String IMAGE_PROJECT_ENTRY_CLASS =
            "com.live2d.cubism.doc.resources.CImageDocumentProjectEntry";
    private static final String LAYERED_IMAGE_CLASS = "com.live2d.cubism.doc.resources.CLayeredImage";
    private static final String FILE_CONTENT_CLASS = "com.live2d.cubism.doc.IFileContent";

    private static final java.util.Set<String> METHOD_ALIASES_USED = java.util.Set.of(
            ProjectWorkspaceAliases.APP_CONTROLLER_INSTANCE,
            ProjectWorkspaceAliases.APP_CONTROLLER_CURRENT_PROJECT,
            ProjectWorkspaceAliases.APP_CONTROLLER_CURRENT_DOCUMENT,
            ProjectWorkspaceAliases.APP_CONTROLLER_MAIN_FRAME,
            ProjectWorkspaceAliases.PROJECT_DOCUMENTS,
            ProjectWorkspaceAliases.DOCUMENT_FILE_CONTENT,
            ProjectWorkspaceAliases.FILE_CONTENT_FILE,
            ProjectWorkspaceAliases.MAIN_FRAME_DOCK_MANAGER,
            ProjectWorkspaceAliases.DOCK_WRAPPER_LAST_WORKSPACE,
            ProjectWorkspaceAliases.WORKSPACE_ID,
            ProjectWorkspaceAliases.WORKSPACE_NAME,
            ProjectWorkspaceAliases.WORKSPACE_GUID,
            ProjectWorkspaceAliases.ID_VALUE,
            ProjectWorkspaceAliases.GUID_VALUE);
    private static final java.util.Set<String> CLASS_ALIASES_REQUIRED = java.util.Set.of(
            ProjectWorkspaceAliases.APP_CONTROLLER_CLASS,
            ProjectWorkspaceAliases.PROJECT_CLASS,
            ProjectWorkspaceAliases.DOCUMENT_CLASS,
            ProjectWorkspaceAliases.FILE_CONTENT_CLASS,
            ProjectWorkspaceAliases.MAIN_FRAME_CLASS,
            ProjectWorkspaceAliases.DOCK_WRAPPER_CLASS,
            ProjectWorkspaceAliases.WORKSPACE_CLASS,
            ProjectWorkspaceAliases.ID_CLASS,
            ProjectWorkspaceAliases.GUID_CLASS);
    /** Required aliases. */
    public static final java.util.Set<String> REQUIRED_ALIASES = requiredAliases();

    private static java.util.Set<String> requiredAliases() {
        final java.util.Set<String> aliases = new java.util.HashSet<>(METHOD_ALIASES_USED);
        aliases.addAll(CLASS_ALIASES_REQUIRED);
        return java.util.Set.copyOf(aliases);
    }

    /**
     * The method selector aliases this slice invokes on the host.
     *
     * <p>Used by mapping verification to prove that every host member this class reaches for is
     * covered by reviewed evidence. Class-level aliases are not included; {@code REQUIRED_ALIASES} is
     * the union of both.
     *
     * @return the immutable alias set; never null and never modified at runtime
     */
    public static java.util.Set<String> methodAliasesUsed() {
        return METHOD_ALIASES_USED;
    }

    private final VerifiedMemberResolver resolver;
    private final String hostVersion;
    private final HostSessionIdentityRegistry identities = new HostSessionIdentityRegistry();
    private final Optional<Class<?>> modelingDocumentType;
    private final Optional<Class<?>> animationSceneDocumentType;
    private final Optional<Class<?>> animationContentType;
    private final Optional<Class<?>> gameDataDocumentType;
    private final Optional<Class<?>> physicsSettingsDocumentType;
    private final Optional<Class<?>> imageDocumentType;
    private final Optional<Class<?>> imageProjectEntryType;
    private final Optional<Class<?>> layeredImageType;
    private final Optional<Class<?>> fileContentType;

    /**
     * Creates a new {@code VerifiedProjectWorkspaceHostOperations} instance.
     *
     * @param resolver the resolver
     * @param hostVersion the host version
     */
    public VerifiedProjectWorkspaceHostOperations(final VerifiedMemberResolver resolver, final String hostVersion) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.hostVersion = Requirements.text(hostVersion, "hostVersion");
        final ClassLoader hostClassLoader = resolver.hostClassLoader();
        this.modelingDocumentType = hostClass(hostClassLoader, MODELING_DOCUMENT_CLASS);
        this.animationSceneDocumentType = hostClass(hostClassLoader, ANIMATION_SCENE_DOCUMENT_CLASS);
        this.animationContentType = hostClass(hostClassLoader, ANIMATION_CONTENT_CLASS);
        this.gameDataDocumentType = hostClass(hostClassLoader, GAME_DATA_DOCUMENT_CLASS);
        this.physicsSettingsDocumentType = hostClass(hostClassLoader, PHYSICS_SETTINGS_DOCUMENT_CLASS);
        this.imageDocumentType = hostClass(hostClassLoader, IMAGE_DOCUMENT_CLASS);
        this.imageProjectEntryType = hostClass(hostClassLoader, IMAGE_PROJECT_ENTRY_CLASS);
        this.layeredImageType = hostClass(hostClassLoader, LAYERED_IMAGE_CLASS);
        this.fileContentType = hostClass(hostClassLoader, FILE_CONTENT_CLASS);
    }

    @Override
    public String hostVersion() {
        return hostVersion;
    }

    @Override
    public boolean supportsProjectWorkspaceRead() {
        // The adapter serves both readings behind one probe, so a withheld capability on
        // either side must withhold the pair: a granted reading alone cannot prove the pair.
        final java.util.Set<String> unavailable = resolver.unavailableCapabilities();
        return !unavailable.contains(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID)
                && !unavailable.contains(ProjectWorkspaceAdapter.WORKSPACE_CAPABILITY_ID);
    }

    @Override
    public Optional<ProjectSnapshot> activeProject() {
        try {
            final Object appController = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                    resolver, GeneratedProjectWorkspaceCallSites::instance);
            if (appController == null) return Optional.empty();
            final Object currentDocument = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::currentDocument, appController);
            return projectSnapshot(appController, currentDocument);
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw mappingFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
            }
            throw validationFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
        } catch (RuntimeException exception) {
            throw validationFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
        }
    }

    @Override
    public Optional<String> activeProjectId() {
        try {
            final Object appController = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                    resolver, GeneratedProjectWorkspaceCallSites::instance);
            if (appController == null) return Optional.empty();
            final Object project = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::currentProject, appController);
            return project == null ? Optional.empty() : Optional.of(identities.idFor(project, "project"));
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw mappingFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
            }
            throw validationFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
        } catch (RuntimeException exception) {
            throw validationFailure(ProjectWorkspaceAdapter.PROJECT_CAPABILITY_ID);
        }
    }

    @Override
    public Optional<DocumentSnapshot> activeDocument() {
        try {
            final Object appController = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                    resolver, GeneratedProjectWorkspaceCallSites::instance);
            if (appController == null) return Optional.empty();
            final Object currentDocument = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::currentDocument, appController);
            return currentDocument == null
                    ? Optional.empty()
                    : Optional.of(document(currentDocument).snapshot());
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw mappingFailure(ProjectWorkspaceAdapter.DOCUMENT_CAPABILITY_ID);
            }
            throw validationFailure(ProjectWorkspaceAdapter.DOCUMENT_CAPABILITY_ID);
        } catch (RuntimeException exception) {
            throw validationFailure(ProjectWorkspaceAdapter.DOCUMENT_CAPABILITY_ID);
        }
    }

    @Override
    public boolean controlModelTab(
            String expectedId, String targetId, dev.turboism.sdk.cubism.CubismFacade.ModelTabAction action) {
        return ModelTabOperations.control(
                resolver, identities, modelingDocumentType, hostVersion, expectedId, targetId, action);
    }

    @Override
    public List<dev.turboism.sdk.cubism.CanvasHintSnapshot> activeCanvasHints() {
        try {
            return CanvasHintReader.read(resolver);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    @Override
    public ProjectWorkspaceAdapter.ActiveProjectDocument activeProjectAndDocument() {
        final Object appController;
        final Object currentDocument;
        try {
            appController = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                    resolver, GeneratedProjectWorkspaceCallSites::instance);
            currentDocument = appController == null
                    ? null
                    : VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                            resolver, GeneratedProjectWorkspaceCallSites::currentDocument, appController);
        } catch (RuntimeException failure) {
            return new ProjectWorkspaceAdapter.ActiveProjectDocument(Optional.empty(), Optional.empty());
        }
        if (appController == null) {
            return new ProjectWorkspaceAdapter.ActiveProjectDocument(Optional.empty(), Optional.empty());
        }
        DocumentBuild activeBuild = null;
        if (currentDocument != null) {
            try {
                activeBuild = document(currentDocument);
            } catch (RuntimeException failure) {
                activeBuild = null;
            }
        }
        Optional<ProjectSnapshot> project;
        try {
            project = projectSnapshot(appController, currentDocument, activeBuild);
        } catch (RuntimeException failure) {
            project = Optional.empty();
        }
        return new ProjectWorkspaceAdapter.ActiveProjectDocument(
                project, Optional.ofNullable(activeBuild).map(DocumentBuild::snapshot));
    }

    private Optional<ProjectSnapshot> projectSnapshot(final Object appController, final Object currentDocument) {
        return projectSnapshot(appController, currentDocument, null);
    }

    /**
     * Builds the project snapshot from an already-resolved controller/current document. When the
     * caller already built the current document's snapshot ({@code resolvedActive}) it is reused
     * verbatim instead of resolving the same host document twice.
     */
    private Optional<ProjectSnapshot> projectSnapshot(
            final Object appController, final Object currentDocument, final DocumentBuild resolvedActive) {
        final Object project = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::currentProject, appController);
        if (project == null) return Optional.empty();
        final String projectId = identities.idFor(project, "project");
        final List<DocumentSnapshot> documents = new ArrayList<>();
        DocumentBuild active = resolvedActive;
        final Object rawDocuments = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::documents, project);
        if (rawDocuments instanceof Iterable<?> iterable) {
            for (Object document : iterable) {
                if (document == null) continue;
                final DocumentBuild build =
                        document == currentDocument && resolvedActive != null ? resolvedActive : document(document);
                documents.add(build.snapshot());
                if (document == currentDocument) active = build;
            }
        }
        if (currentDocument != null && active == null) {
            active = document(currentDocument);
        }
        final DocumentBuild activeBuild = active;
        if (activeBuild != null
                && documents.stream()
                        .noneMatch(existing -> existing.documentId()
                                .equals(activeBuild.snapshot().documentId()))) {
            documents.add(activeBuild.snapshot());
        }
        final List<ProjectContentSnapshot> contents =
                contents(invokePublic(project, "getChildren").orElse(List.of()), documents);
        if (documents.isEmpty() && contents.isEmpty()) return Optional.empty();
        final File activeFile = activeBuild == null ? null : activeBuild.file();
        return Optional.of(new ProjectSnapshot(
                projectId,
                projectDisplayName(activeFile, currentDocument != null, documents),
                Optional.empty(),
                documents,
                contents));
    }

    @Override
    public Optional<WorkspaceSnapshot> workspace() {
        try {
            final Object appController = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.callStatic(
                    resolver, GeneratedProjectWorkspaceCallSites::instance);
            if (appController == null) return Optional.empty();
            final Object mainFrame = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::mainFrame, appController);
            if (mainFrame == null) return Optional.empty();
            final Object dockManager = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::dockManager, mainFrame);
            if (dockManager == null) return Optional.empty();
            final Object workspace = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::lastWorkspace, dockManager);
            if (workspace == null) return Optional.empty();
            final Object id = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::id, workspace);
            final String idValue = id == null
                    ? ""
                    : text(
                            VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                    resolver, GeneratedProjectWorkspaceCallSites::valueMethod, id),
                            "");
            final String displayName = text(
                    VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                            resolver, GeneratedProjectWorkspaceCallSites::nameMethod, workspace),
                    "Workspace");
            final Object guid = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::guidMethod, workspace);
            final String guidValue = guid == null
                    ? ""
                    : text(
                            VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                    resolver, GeneratedProjectWorkspaceCallSites::value, guid),
                            "");
            if (idValue.isBlank() && guidValue.isBlank()) return Optional.empty();
            final String stableWorkspaceId = idValue.isBlank() ? "workspace-" + safeSegment(guidValue) : idValue;
            return Optional.of(new WorkspaceSnapshot(
                    stableWorkspaceId, displayName, "layouts/" + safeSegment(stableWorkspaceId), List.of()));
        } catch (VerifiedAccessException exception) {
            if (exception.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                throw mappingFailure(ProjectWorkspaceAdapter.WORKSPACE_CAPABILITY_ID);
            }
            throw validationFailure(ProjectWorkspaceAdapter.WORKSPACE_CAPABILITY_ID);
        } catch (RuntimeException exception) {
            throw validationFailure(ProjectWorkspaceAdapter.WORKSPACE_CAPABILITY_ID);
        }
    }

    private String projectDisplayName(
            final File currentFile, final boolean hasCurrentDocument, final List<DocumentSnapshot> documents) {
        if (hasCurrentDocument) {
            return currentFile != null && !currentFile.getName().isBlank() ? currentFile.getName() : "Untitled";
        }
        return documents.isEmpty() ? "Untitled" : documents.get(0).name();
    }

    /**
     * One document build result: the immutable snapshot plus the resolved backing file, carried
     * so a caller that needs the file name does not resolve the document's file content twice.
     */
    private record DocumentBuild(DocumentSnapshot snapshot, File file) {}

    private DocumentBuild documentBuild(final Object document) {
        final DocumentKind kind = documentKind(document);
        final Object contentOwner;
        final File file;
        if (kind == DocumentKind.IMAGE) {
            contentOwner = invokePublic(document, HOST_DOCUMENT_CONTENT_GETTER).orElse(null);
            file = imageSourceFile(contentOwner);
        } else {
            contentOwner = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::fileContent, document);
            file = contentOwner == null
                    ? null
                    : asFile(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                            resolver, GeneratedProjectWorkspaceCallSites::file, contentOwner));
        }
        final String documentId = identities.idFor(document, "document");
        final String fallbackName = file == null || file.getName().isBlank() ? "untitled" : file.getName();
        final Optional<String> contentId = Optional.ofNullable(contentOwner).map(content -> switch (kind) {
            case MODEL -> ProjectContentIdentity.forLifecycleContent(ProjectContentKind.MODEL, content);
            case ANIMATION_SCENE -> ProjectContentIdentity.forLifecycleContent(ProjectContentKind.ANIMATION, content);
            default -> identities.idFor(content, "content");
        });
        final Optional<ModelSnapshot> model =
                kind == DocumentKind.MODEL ? Optional.of(model(document, fallbackName)) : Optional.empty();
        final Optional<AnimationSnapshot> animation = kind == DocumentKind.ANIMATION_SCENE
                ? Optional.of(animationForScene(document, contentOwner, fallbackName))
                : Optional.empty();
        final String displayName =
                switch (kind) {
                    case MODEL -> model.orElseThrow().name();
                    case ANIMATION_SCENE -> animation.orElseThrow().name();
                    case IMAGE -> stringProperty(contentOwner, "getName").orElse(fallbackName);
                    default -> fallbackName;
                };
        return new DocumentBuild(
                new DocumentSnapshot(
                        documentId,
                        displayName,
                        "documents/" + documentId + "/" + safeSegment(fallbackName),
                        Optional.<Path>empty(),
                        model,
                        kind,
                        contentId,
                        animation),
                file);
    }

    private DocumentBuild document(final Object document) {
        return documentBuild(document);
    }

    private ModelSnapshot model(final Object modelingDocument, final String fallbackName) {
        final Object modelSource =
                invokePublic(modelingDocument, "getModelSource").orElse(modelingDocument);
        final String name = stringProperty(modelingDocument, "getModelName").orElse(fallbackName);
        return new ModelSnapshot(
                identities.idFor(modelSource, "model"), name, List.of(), List.of(), List.of(), List.of());
    }

    private AnimationSnapshot animationForScene(
            final Object sceneDocument, final Object resolvedFileContent, final String fallbackName) {
        final Object animationContent = isInstance(animationContentType, resolvedFileContent)
                ? resolvedFileContent
                : invokePublic(sceneDocument, "getAnimationContent").orElse(resolvedFileContent);
        if (animationContent == null || !isInstance(animationContentType, animationContent)) {
            throw new IllegalStateException("Animation scene has no reviewed animation content.");
        }
        return animation(animationContent, sceneDocument, fallbackName);
    }

    private AnimationSnapshot animation(
            final Object animationContent, final Object activeScene, final String fallbackName) {
        final Object animation = invokePublic(animationContent, "getAnimation").orElse(animationContent);
        final String name = stringProperty(animation, "getName").orElse(fallbackName);
        final List<String> sceneDocumentIds = new ArrayList<>();
        final Object rawScenes = invokePublic(animationContent, "getSceneDocs").orElse(List.of());
        if (rawScenes instanceof Iterable<?> iterable) {
            for (Object scene : iterable) {
                if (scene != null) sceneDocumentIds.add(identities.idFor(scene, "document"));
            }
        }
        final Object currentScene = activeScene != null
                ? activeScene
                : invokePublic(animationContent, "getCurrentSceneDoc").orElse(null);
        final Optional<String> activeSceneId =
                Optional.ofNullable(currentScene).map(scene -> identities.idFor(scene, "document"));
        activeSceneId.ifPresent(id -> {
            if (!sceneDocumentIds.contains(id)) sceneDocumentIds.add(id);
        });
        return new AnimationSnapshot(
                identities.idFor(animation, "animation"), name, Optional.empty(), sceneDocumentIds, activeSceneId);
    }

    private List<ProjectContentSnapshot> contents(final Object rawContents, final List<DocumentSnapshot> documents) {
        if (!(rawContents instanceof Iterable<?> iterable)) return List.of();
        final List<ProjectContentSnapshot> contents = new ArrayList<>();
        final java.util.Set<Object> visited = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
        collectContents(iterable, contents, visited);
        return joinDocumentIds(contents, documents);
    }

    /**
     * Appends each document's id to the contents it belongs to, in document order, without
     * duplicates — the same result the former per-content filter produced, in O(C+D).
     */
    static List<ProjectContentSnapshot> joinDocumentIds(
            final List<ProjectContentSnapshot> contents, final List<DocumentSnapshot> documents) {
        final Map<String, List<String>> documentIdsByContentId = new java.util.HashMap<>();
        for (DocumentSnapshot document : documents) {
            document.contentId()
                    .ifPresent(contentId -> documentIdsByContentId
                            .computeIfAbsent(contentId, key -> new ArrayList<>())
                            .add(document.documentId()));
        }
        return contents.stream()
                .map(content -> {
                    final List<String> documentIds = new ArrayList<>(content.documentIds());
                    documentIdsByContentId.getOrDefault(content.contentId(), List.of()).stream()
                            .filter(id -> !documentIds.contains(id))
                            .forEach(documentIds::add);
                    return new ProjectContentSnapshot(
                            content.contentId(),
                            content.name(),
                            content.kind(),
                            content.filePath(),
                            documentIds,
                            content.resources());
                })
                .toList();
    }

    private void collectContents(
            final Iterable<?> entries,
            final List<ProjectContentSnapshot> contents,
            final java.util.Set<Object> visited) {
        for (Object entry : entries) {
            if (entry == null || !visited.add(entry)) continue;
            if (isProjectContent(entry)) {
                contents.add(content(entry));
                continue;
            }
            final Object children = invokePublic(entry, "getChildren").orElse(List.of());
            if (children instanceof Iterable<?> nested) {
                collectContents(nested, contents, visited);
            }
        }
    }

    private boolean isProjectContent(final Object content) {
        return isInstance(fileContentType, content)
                || isInstance(imageProjectEntryType, content)
                || isInstance(layeredImageType, content);
    }

    private ProjectContentSnapshot content(final Object content) {
        if (isInstance(imageProjectEntryType, content) || isInstance(layeredImageType, content)) {
            return imageContent(content);
        }
        final ProjectContentKind kind = contentKind(content);
        final File file = asFile(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                resolver, GeneratedProjectWorkspaceCallSites::file, content));
        final String fallbackName = file == null || file.getName().isBlank() ? "Untitled" : file.getName();
        final String name =
                switch (kind) {
                    case MODEL -> stringProperty(content, "getModelName").orElse(fallbackName);
                    case ANIMATION ->
                        invokePublic(content, "getAnimation")
                                .flatMap(animation -> stringProperty(animation, "getName"))
                                .orElse(fallbackName);
                    default -> fallbackName;
                };
        final List<String> documentIds = new ArrayList<>();
        final Object rawDocuments = invokePublic(content, "getFileContentDocs").orElse(List.of());
        if (rawDocuments instanceof Iterable<?> iterable) {
            for (Object document : iterable) {
                if (document != null) documentIds.add(identities.idFor(document, "document"));
            }
        }
        final String contentId = kind == ProjectContentKind.MODEL || kind == ProjectContentKind.ANIMATION
                ? ProjectContentIdentity.forLifecycleContent(kind, content)
                : identities.idFor(content, "content");
        final List<ProjectResourceSnapshot> resources =
                kind == ProjectContentKind.ANIMATION ? animationResources(content, file) : List.of();
        return new ProjectContentSnapshot(contentId, name, kind, Optional.empty(), documentIds, resources);
    }

    private List<ProjectResourceSnapshot> animationResources(
            final Object animationFileContent, final File animationFile) {
        try {
            if (!resolver.authorizesFeature(
                    dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest.ADAPTER_SLICE_ID,
                    "cubism.project.read",
                    dev.turboism.mapping.verification.ProjectWorkspaceVerificationManifest
                            .ANIMATION_RESOURCE_ALIASES)) {
                return List.of();
            }
            final Object animation = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::animation, animationFileContent);
            if (animation == null) {
                return List.of();
            }
            final Object resourceManager = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::resourceManager, animation);
            if (resourceManager == null) {
                return List.of();
            }
            final Object rawRefs = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                    resolver, GeneratedProjectWorkspaceCallSites::refList, resourceManager);
            if (!(rawRefs instanceof Iterable<?> refList)) {
                return List.of();
            }
            final Path baseDir = animationFile != null && animationFile.getParentFile() != null
                    ? animationFile.getParentFile().toPath().toAbsolutePath().normalize()
                    : null;
            final List<ProjectResourceSnapshot> snapshots = new ArrayList<>();
            int fallbackCounter = 0;
            for (Object data : refList) {
                if (data == null) {
                    continue;
                }
                final Object rawGuid = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                        resolver, GeneratedProjectWorkspaceCallSites::guid, data);
                final String guid = rawGuid == null
                        ? null
                        : asNonBlankString(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::uuidString, rawGuid));
                final String resourceId = guid != null ? guid : "anim-res-" + (++fallbackCounter);
                final String rawName =
                        asNonBlankString(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::name, data));
                final Object ref = VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                        resolver, GeneratedProjectWorkspaceCallSites::ref, data);
                final File srcFile = ref != null
                                && VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.matchesType(
                                        resolver, GeneratedProjectWorkspaceCallSites::classHandle, ref)
                        ? asFile(VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.call(
                                resolver, GeneratedProjectWorkspaceCallSites::srcFile, ref))
                        : null;
                final String displayName = rawName != null
                        ? rawName
                        : (srcFile != null && !srcFile.getName().isBlank() ? srcFile.getName() : resourceId);
                final ResourceKind resourceKind = animationResourceKind(ref, srcFile);
                final Optional<String> relativePath = safeRelativeResourcePath(baseDir, srcFile);
                snapshots.add(new ProjectResourceSnapshot(resourceId, displayName, resourceKind, relativePath));
            }
            return List.copyOf(snapshots);
        } catch (RuntimeException ignored) {
            return List.of();
        }
    }

    private ResourceKind animationResourceKind(final Object ref, final File srcFile) {
        if (ref != null) {
            if (VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.matchesType(
                    resolver, GeneratedProjectWorkspaceCallSites::classHandle3, ref)) {
                return ResourceKind.AUDIO;
            }
            if (VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.matchesType(
                            resolver, GeneratedProjectWorkspaceCallSites::classHandle2, ref)
                    || VerifiedProjectWorkspaceHostOperations.WORKSPACE_CALL_SITES.matchesType(
                            resolver, GeneratedProjectWorkspaceCallSites::classHandleClass, ref)) {
                return ResourceKind.IMAGE;
            }
        }
        if (srcFile != null
                && srcFile.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".psd")) {
            return ResourceKind.PSD;
        }
        return ResourceKind.OTHER;
    }

    private static Optional<String> safeRelativeResourcePath(final Path baseDir, final File srcFile) {
        if (srcFile == null) {
            return Optional.empty();
        }
        if (baseDir != null) {
            try {
                final Path normalizedSrc = srcFile.toPath().toAbsolutePath().normalize();
                if (normalizedSrc.startsWith(baseDir)) {
                    final String rel =
                            baseDir.relativize(normalizedSrc).toString().replace('\\', '/');
                    if (!rel.isBlank() && !rel.startsWith("/") && !rel.contains("..")) {
                        return Optional.of(rel);
                    }
                }
            } catch (RuntimeException ignored) {
                // Fall back to file name below.
            }
        }
        final String fileName = srcFile.getName();
        if (fileName == null || fileName.isBlank() || fileName.contains("..") || fileName.startsWith("/")) {
            return Optional.empty();
        }
        return Optional.of(fileName);
    }

    private static String asNonBlankString(final Object raw) {
        if (raw instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }

    private ProjectContentSnapshot imageContent(final Object projectEntry) {
        final Object openedDocument =
                invokePublic(projectEntry, "getOpenedImageDocument").orElse(null);
        final Object layeredImage = isInstance(layeredImageType, projectEntry)
                ? projectEntry
                : invokePublic(openedDocument, HOST_OPENED_DOCUMENT_CONTENT_GETTER)
                        .orElse(null);
        final Object identityOwner = layeredImage == null ? projectEntry : layeredImage;
        final File file =
                Optional.ofNullable(imageSourceFile(projectEntry)).orElseGet(() -> imageSourceFile(layeredImage));
        final String fallbackName = file == null || file.getName().isBlank() ? "Untitled Image" : file.getName();
        final String name = stringProperty(layeredImage, "getName").orElse(fallbackName);
        final String contentId = identities.idFor(identityOwner, "content");
        final List<String> documentIds =
                openedDocument == null ? List.of() : List.of(identities.idFor(openedDocument, "document"));
        final List<ProjectResourceSnapshot> resources = file == null
                ? List.of()
                : List.of(new ProjectResourceSnapshot(
                        contentId + "-source", file.getName(), resourceKind(file), Optional.of(file.getName())));
        return new ProjectContentSnapshot(
                contentId, name, ProjectContentKind.IMAGE, Optional.empty(), documentIds, resources);
    }

    private DocumentKind documentKind(final Object document) {
        if (isInstance(modelingDocumentType, document)) return DocumentKind.MODEL;
        if (isInstance(animationSceneDocumentType, document)) return DocumentKind.ANIMATION_SCENE;
        if (isInstance(imageDocumentType, document)) return DocumentKind.IMAGE;
        if (isInstance(physicsSettingsDocumentType, document)) return DocumentKind.PHYSICS_SETTINGS;
        if (isInstance(gameDataDocumentType, document)) return DocumentKind.GAME_DATA;
        return DocumentKind.OTHER;
    }

    private ProjectContentKind contentKind(final Object content) {
        if (isInstance(modelingDocumentType, content)) return ProjectContentKind.MODEL;
        if (isInstance(animationContentType, content)) return ProjectContentKind.ANIMATION;
        if (isInstance(imageProjectEntryType, content) || isInstance(layeredImageType, content)) {
            return ProjectContentKind.IMAGE;
        }
        if (isInstance(gameDataDocumentType, content)) return ProjectContentKind.GAME_DATA;
        return ProjectContentKind.OTHER;
    }

    private File imageSourceFile(final Object source) {
        return invokePublic(source, "getPsdFile")
                .filter(File.class::isInstance)
                .map(File.class::cast)
                .orElse(null);
    }

    private static ResourceKind resourceKind(final File file) {
        final String name = file.getName().toLowerCase(java.util.Locale.ROOT);
        return name.endsWith(".psd") ? ResourceKind.PSD : ResourceKind.IMAGE;
    }

    private Optional<String> stringProperty(final Object target, final String methodName) {
        return invokePublic(target, methodName)
                .filter(String.class::isInstance)
                .map(String.class::cast)
                .filter(value -> !value.isBlank());
    }

    private Optional<Object> invokePublic(final Object target, final String methodName) {
        if (target == null) return Optional.empty();
        try {
            final Method method = MethodHandleCache.method(target.getClass(), methodName);
            return Optional.ofNullable(HostHandleBinder.invokeMethod(method, target));
        } catch (NoSuchMethodException | IllegalAccessException exception) {
            return Optional.empty();
        } catch (InvocationTargetException exception) {
            final Throwable cause = exception.getCause();
            if (cause instanceof RuntimeException runtimeException) throw runtimeException;
            if (cause instanceof Error error) throw error;
            throw new IllegalStateException("Reviewed Cubism public method failed: " + methodName, cause);
        }
    }

    private static Optional<Class<?>> hostClass(final ClassLoader classLoader, final String className) {
        try {
            return Optional.of(HostClassCache.load(classLoader, className, false));
        } catch (ClassNotFoundException exception) {
            return Optional.empty();
        }
    }

    private static boolean isInstance(final Optional<Class<?>> type, final Object value) {
        return value != null
                && type.filter(candidate -> candidate.isInstance(value)).isPresent();
    }

    private static File asFile(final Object value) {
        return value instanceof File file ? file : null;
    }

    private static String safeSegment(final String source) {
        final String sanitized = SEGMENT_EDGES
                .matcher(SEGMENT_DASHES
                        .matcher(SEGMENT_DISALLOWED.matcher(source).replaceAll("-"))
                        .replaceAll("-"))
                .replaceAll("");
        return sanitized.isBlank() ? "unknown" : sanitized;
    }

    private static String text(final Object value, final String fallback) {
        if (value instanceof String text && !text.isBlank()) return text;
        return fallback;
    }

    private static AdapterHostException mappingFailure(final String capabilityId) {
        return new AdapterHostException(
                SafeModeDiagnostic.Code.MAPPING_NOT_VERIFIED,
                capabilityId,
                "Verified project/workspace selector could not be resolved at runtime.");
    }

    private static AdapterHostException validationFailure(final String capabilityId) {
        return new AdapterHostException(
                SafeModeDiagnostic.Code.VALIDATION_FAILURE,
                capabilityId,
                "Project/workspace host data could not be converted safely.");
    }
}
