package dev.turboism.ui.table;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.internal.Requirements;
import dev.turboism.mapping.verification.compat.MaterializedVerificationRecords;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.InaccessibleObjectException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Scene palette profile backed by a reviewed selector contract and attested host sources. */
public final class SceneTableHostProfile {

    /** Controller class. */
    public static final String CONTROLLER_CLASS = "cubism.scene-palette.controller.class";
    /** Listener class. */
    public static final String LISTENER_CLASS = "cubism.scene-palette.listener.class";
    /** Modeling document class. */
    public static final String MODELING_DOCUMENT_CLASS = "cubism.scene-palette.modeling-document.class";
    /** Scene document class. */
    public static final String SCENE_DOCUMENT_CLASS = "cubism.scene-palette.document.class";
    /** Controller table data. */
    public static final String CONTROLLER_TABLE_DATA = "cubism.scene-palette.controller.table-data";
    /** Listener palette. */
    public static final String LISTENER_PALETTE = "cubism.scene-palette.listener.palette";
    /** Controller complete pack. */
    public static final String CONTROLLER_COMPLETE_PACK = "cubism.scene-palette.controller.complete-pack";
    /** Controller table. */
    public static final String CONTROLLER_TABLE = "cubism.scene-palette.controller.table";
    /** Controller selected row. */
    public static final String CONTROLLER_SELECTED_ROW = "cubism.scene-palette.controller.selected-row";
    /** Controller select row. */
    public static final String CONTROLLER_SELECT_ROW = "cubism.scene-palette.controller.select-row";
    /** Controller select row fallback. */
    public static final String CONTROLLER_SELECT_ROW_FALLBACK = "cubism.scene-palette.controller.select-row-fallback";
    /** Controller content. */
    public static final String CONTROLLER_CONTENT = "cubism.scene-palette.controller.content";
    /** Table swing. */
    public static final String TABLE_SWING = "cubism.scene-palette.table.swing";
    /** Content scene docs. */
    public static final String CONTENT_SCENE_DOCS = "cubism.scene-palette.content.scene-docs";
    /** Content file. */
    public static final String CONTENT_FILE = "cubism.scene-palette.content.file";
    /** Document scene source. */
    public static final String DOCUMENT_SCENE_SOURCE = "cubism.scene-palette.document.scene-source";
    /** Document open scene. */
    public static final String DOCUMENT_OPEN_SCENE = "cubism.scene-palette.document.open-scene";
    /** Document switch scene default. */
    public static final String DOCUMENT_SWITCH_SCENE_DEFAULT = "cubism.scene-palette.document.switch-scene-default";
    /** Source scene name. */
    public static final String SOURCE_SCENE_NAME = "cubism.scene-palette.source.scene-name";
    /** Source guid. */
    public static final String SOURCE_GUID = "cubism.scene-palette.source.guid";
    /** Source tag. */
    public static final String SOURCE_TAG = "cubism.scene-palette.source.tag";
    /** Source movie info. */
    public static final String SOURCE_MOVIE_INFO = "cubism.scene-palette.source.movie-info";
    /** Movie info display duration. */
    public static final String MOVIE_INFO_DISPLAY_DURATION = "cubism.scene-palette.movie-info.display-duration";
    /** Complete pack view context. */
    public static final String COMPLETE_PACK_VIEW_CONTEXT = "cubism.scene-palette.complete-pack.view-context";
    /** View context doc. */
    public static final String VIEW_CONTEXT_DOC = "cubism.scene-palette.view-context.doc";

    private static final String VERIFICATION_FAMILY = "scene-palette";

    private final String cubismVersion;
    private final HostArtifactDigest artifact;
    private final List<StaticSelector> selectors;

    SceneTableHostProfile(
            final String cubismVersion, final HostArtifactDigest artifact, final List<StaticSelector> selectors) {
        this.cubismVersion = Requirements.text(cubismVersion, "cubismVersion");
        this.artifact = Objects.requireNonNull(artifact, "artifact");
        this.selectors = List.copyOf(Objects.requireNonNull(selectors, "selectors"));
        if (this.selectors.isEmpty()) {
            throw new IllegalArgumentException("selectors must not be empty");
        }
        final long aliases =
                this.selectors.stream().map(StaticSelector::alias).distinct().count();
        if (aliases != this.selectors.size()) {
            throw new IllegalArgumentException("selector aliases must be unique");
        }
    }

    /**
     * Resolves the reviewed scene palette profile for one exact host artifact from its
     * materialized {@code scene-palette} static verification record. Unreviewed artifacts fail
     * closed with {@link Optional#empty()}.
     *
     * @param artifact the artifact
     * @return the for artifact
     */
    public static Optional<SceneTableHostProfile> forArtifact(final HostArtifactDigest artifact) {
        Objects.requireNonNull(artifact, "artifact");
        return MaterializedVerificationRecords.loadForArtifact(VERIFICATION_FAMILY, artifact)
                .map(record -> new SceneTableHostProfile(record.cubismVersion(), artifact, record.selectors()));
    }

    /** Binds the statically verified contract to the exact reviewed host artifact and attested owners. */
    static Optional<Bound> bindArtifact(final Path artifact, final ClassLoader hostClassLoader) throws IOException {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(hostClassLoader, "hostClassLoader");
        final HostArtifactDigest digest = HostArtifactDigestCache.cached(artifact);
        final Optional<SceneTableHostProfile> resolved = forArtifact(digest);
        if (resolved.isEmpty()) {
            return Optional.empty();
        }
        final SceneTableHostProfile profile = resolved.orElseThrow();
        MaterializedVerificationRecords.attestHostClassSources(artifact, hostClassLoader, profile.selectors());
        final Bound bound = profile.bind(hostClassLoader);
        if (!digest.equals(HostArtifactDigestCache.cached(artifact))) {
            throw new IllegalArgumentException("Scene palette artifact changed during binding");
        }
        return Optional.of(bound);
    }

    /**
     * Returns the Cubism semantic version represented by this profile.
     *
     * @return the cubism version
     */
    public String cubismVersion() {
        return cubismVersion;
    }

    /**
     * Returns the actual host artifact digest this profile is bound to.
     *
     * @return the artifact
     */
    public HostArtifactDigest artifact() {
        return artifact;
    }

    List<StaticSelector> selectors() {
        return selectors;
    }

    /** Resolves every reviewed owner/name/descriptor before palette discovery may begin. */
    Bound bind(final ClassLoader hostClassLoader) {
        return new Bound(this, Objects.requireNonNull(hostClassLoader, "hostClassLoader"));
    }

    /** Fully pre-bound access plan for one admitted artifact and defining host classloader. */
    static final class Bound {
        private final SceneTableHostProfile profile;
        private final Map<String, Class<?>> classes = new LinkedHashMap<>();
        private final Map<String, Field> fields = new LinkedHashMap<>();
        private final Map<String, Method> methods = new LinkedHashMap<>();

        private Bound(final SceneTableHostProfile profile, final ClassLoader hostClassLoader) {
            this.profile = profile;
            for (StaticSelector selector : profile.selectors) {
                bind(selector, hostClassLoader);
            }
        }

        String cubismVersion() {
            return profile.cubismVersion;
        }

        boolean isController(final Object value) {
            return isInstance(CONTROLLER_CLASS, value);
        }

        boolean isNativeSceneRowListener(final Object value) {
            return isExactInstance(LISTENER_CLASS, value);
        }

        boolean isModelingDocument(final Object value) {
            return isInstance(MODELING_DOCUMENT_CLASS, value);
        }

        boolean isSceneDocument(final Object value) {
            return isInstance(SCENE_DOCUMENT_CLASS, value);
        }

        Object listenerPalette(final Object listener) {
            return read(LISTENER_PALETTE, listener);
        }

        Object controllerTableData(final Object palette) {
            return read(CONTROLLER_TABLE_DATA, palette);
        }

        Object controllerCompletePack(final Object palette) {
            return invoke(CONTROLLER_COMPLETE_PACK, palette);
        }

        Object controllerTable(final Object palette) {
            return invoke(CONTROLLER_TABLE, palette);
        }

        int controllerSelectedRow(final Object palette) {
            return ((Number) invoke(CONTROLLER_SELECTED_ROW, palette)).intValue();
        }

        void controllerSelectRow(final Object palette, final int row) {
            invoke(CONTROLLER_SELECT_ROW, palette, Integer.valueOf(row));
        }

        void controllerSelectRowFallback(final Object palette, final int row) {
            invoke(CONTROLLER_SELECT_ROW_FALLBACK, palette, Integer.valueOf(row));
        }

        Object controllerContent(final Object palette) {
            return invoke(CONTROLLER_CONTENT, palette);
        }

        Object tableSwing(final Object wrapper) {
            return invoke(TABLE_SWING, wrapper);
        }

        Object contentSceneDocs(final Object content) {
            return invoke(CONTENT_SCENE_DOCS, content);
        }

        Object contentFile(final Object content) {
            return invoke(CONTENT_FILE, content);
        }

        Object documentSceneSource(final Object document) {
            return invoke(DOCUMENT_SCENE_SOURCE, document);
        }

        void documentOpenScene(final Object document) {
            invoke(DOCUMENT_OPEN_SCENE, document);
        }

        void documentSwitchSceneDefault(final Object document) {
            invoke(DOCUMENT_SWITCH_SCENE_DEFAULT, null, document, null, Integer.valueOf(1), null);
        }

        Object sourceSceneName(final Object source) {
            return invoke(SOURCE_SCENE_NAME, source);
        }

        Object sourceGuid(final Object source) {
            return invoke(SOURCE_GUID, source);
        }

        Object sourceTag(final Object source) {
            return invoke(SOURCE_TAG, source);
        }

        Object sourceMovieInfo(final Object source) {
            return invoke(SOURCE_MOVIE_INFO, source);
        }

        int movieInfoDisplayDuration(final Object movieInfo) {
            return ((Number) invoke(MOVIE_INFO_DISPLAY_DURATION, movieInfo)).intValue();
        }

        Object completePackViewContext(final Object completePack) {
            return invoke(COMPLETE_PACK_VIEW_CONTEXT, completePack);
        }

        Object viewContextDoc(final Object viewContext) {
            return invoke(VIEW_CONTEXT_DOC, viewContext);
        }

        private boolean isInstance(final String alias, final Object value) {
            return value != null && requiredClass(alias).isInstance(value);
        }

        private boolean isExactInstance(final String alias, final Object value) {
            return value != null && value.getClass().equals(requiredClass(alias));
        }

        private Object read(final String alias, final Object target) {
            final Field field = requiredField(alias);
            if (target == null || !field.getDeclaringClass().isInstance(target)) {
                throw accessFailure();
            }
            try {
                return field.get(target);
            } catch (IllegalAccessException | IllegalArgumentException failure) {
                throw accessFailure();
            }
        }

        private Object invoke(final String alias, final Object target, final Object... arguments) {
            final Method method = requiredMethod(alias);
            if (!Modifier.isStatic(method.getModifiers())
                    && (target == null || !method.getDeclaringClass().isInstance(target))) {
                throw accessFailure();
            }
            try {
                return HostHandleBinder.invokeMethod(method, target, arguments);
            } catch (IllegalAccessException | IllegalArgumentException | InvocationTargetException failure) {
                throw accessFailure();
            }
        }

        private void bind(final StaticSelector selector, final ClassLoader hostClassLoader) {
            try {
                final Class<?> owner = HostClassCache.load(
                        hostClassLoader, selector.ownerInternalName().replace('/', '.'), false);
                if (owner.getClassLoader() != hostClassLoader) {
                    throw accessFailure();
                }
                if (selector.kind() == StaticSelector.Kind.CLASS) {
                    classes.put(selector.alias(), owner);
                    return;
                }
                if (selector.kind() == StaticSelector.Kind.FIELD) {
                    final Field field = HostHandleBinder.declaredField(owner, selector.memberName());
                    final Class<?> fieldType = MethodType.fromMethodDescriptorString(
                                    "()" + selector.descriptor(), hostClassLoader)
                            .returnType();
                    requireMemberShape(field.getModifiers(), field.getType().equals(fieldType), selector);
                    fields.put(selector.alias(), field);
                    return;
                }
                final MethodType type = MethodType.fromMethodDescriptorString(selector.descriptor(), hostClassLoader);
                final Method method =
                        HostHandleBinder.declaredMethodMember(owner, selector.memberName(), type.parameterArray());
                requireMemberShape(method.getModifiers(), method.getReturnType().equals(type.returnType()), selector);
                methods.put(selector.alias(), method);
            } catch (ClassNotFoundException
                    | NoSuchFieldException
                    | NoSuchMethodException
                    | InaccessibleObjectException
                    | IllegalArgumentException
                    | LinkageError
                    | SecurityException failure) {
                throw accessFailure();
            }
        }

        private static void requireMemberShape(
                final int modifiers, final boolean descriptorMatches, final StaticSelector selector) {
            if (!descriptorMatches
                    || (modifiers & selector.requiredAccessFlags()) != selector.requiredAccessFlags()
                    || (modifiers & selector.forbiddenAccessFlags()) != 0) {
                throw accessFailure();
            }
        }

        private Class<?> requiredClass(final String alias) {
            final Class<?> value = classes.get(alias);
            if (value == null) throw accessFailure();
            return value;
        }

        private Field requiredField(final String alias) {
            final Field value = fields.get(alias);
            if (value == null) throw accessFailure();
            return value;
        }

        private Method requiredMethod(final String alias) {
            final Method value = methods.get(alias);
            if (value == null) throw accessFailure();
            return value;
        }

        private static IllegalArgumentException accessFailure() {
            return new IllegalArgumentException("Scene palette host binding failed safely.");
        }
    }
}
