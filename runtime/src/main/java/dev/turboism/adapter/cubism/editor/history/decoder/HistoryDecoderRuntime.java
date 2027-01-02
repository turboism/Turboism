package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedClassCheck;
import dev.turboism.mapping.verification.resolver.VerifiedFieldHandle;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.resolver.VerifiedMethodCallSite;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Module-level handle runtime for {@code dev.turboism.adapter.cubism.editor.history.decoder}.
 *
 * <p>Eagerly binds the hot-path {@link GeneratedHistoryDecoderCoreCallSites} table at construction,
 * lazily opens per-decoder generated call-site bundles on first match so unmatched host classes are
 * not eagerly loaded, and releases every opened bundle and dynamic Swing catalog handle on
 * {@link #close()}.</p>
 */
final class HistoryDecoderRuntime implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";
    private static final String FORM_KEY_FORMS_KEYFRAMES = "cubism.editor-model.form-key-forms.keyframes";

    static final String POST_STATE_UNAVAILABLE = "history.detail.post-state-unavailable";
    static final HistoryEditContext OBJECT_CONTEXT =
            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of());

    record BoundedString(String value, boolean truncated, boolean invalid) {
        static final BoundedString EMPTY = new BoundedString("", false, false);
        static final BoundedString INVALID = new BoundedString("", false, true);
    }

    record FormScopeSummary(int targets, int keyframes, boolean truncated) {
        static final FormScopeSummary EMPTY = new FormScopeSummary(0, 0, false);
    }

    private record ActiveScope(VerifiedMemberResolver resolver, HistoryDecoderRuntime handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final GeneratedHistoryDecoderCoreCallSites core;
    private final ListUndoDecoder.FormFamily[] authorizedFormFamilies;
    private final boolean floatColorAlphaAuthorized;
    private final boolean morphKeyformContextAuthorized;
    private final Map<String, String> exactOwnerBinaryNames;
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> catalogMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> catalogFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> catalogStaticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> catalogClasses = new ConcurrentHashMap<>();

    private volatile boolean closed;
    private volatile GeneratedHistoryDecoderSelectionCallSites selection;
    private volatile GeneratedHistoryDecoderPropertyCallSites property;
    private volatile GeneratedHistoryDecoderGroupCallSites group;
    private volatile GeneratedHistoryDecoderBasicDataCallSites basicData;
    private volatile GeneratedHistoryDecoderDomainCallSites domain;
    private volatile GeneratedHistoryDecoderStructureCallSites structure;

    private HistoryDecoderRuntime(
            final GeneratedHistoryDecoderCoreCallSites core,
            final VerifiedMemberResolver resolver,
            final ListUndoDecoder.FormFamily[] authorizedFormFamilies,
            final boolean floatColorAlphaAuthorized,
            final boolean morphKeyformContextAuthorized) {
        this.core = Objects.requireNonNull(core, "core");
        this.resolverRef = new WeakReference<>(Objects.requireNonNull(resolver, "resolver"));
        this.authorizedFormFamilies = authorizedFormFamilies;
        this.floatColorAlphaAuthorized = floatColorAlphaAuthorized;
        this.morphKeyformContextAuthorized = morphKeyformContextAuthorized;
        final Map<String, String> exactOwners = new HashMap<>();
        for (final StaticSelector selector : resolver.verifiedSelectors()) {
            if (selector.kind() == StaticSelector.Kind.CLASS) {
                exactOwners.put(selector.alias(), selector.ownerInternalName().replace('/', '.'));
            }
        }
        this.exactOwnerBinaryNames = Map.copyOf(exactOwners);
    }

    static HistoryDecoderRuntime open(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final List<ListUndoDecoder.FormFamily> authorized = new ArrayList<>();
        for (final ListUndoDecoder.FormFamily family : ListUndoDecoder.FormFamily.values()) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, family.requiredAliases())) {
                authorized.add(family);
            }
        }
        final boolean floatColorAlphaAuthorized =
                NativeHistoryDecoderRegistry.authorized(resolver, Set.of("cubism.editor-model.float-color.alpha"));
        final boolean morphKeyformContextAuthorized = NativeHistoryDecoderRegistry.authorized(
                resolver, EditorHistorySemanticSelectorContract.MORPH_KEYFORM_CONTEXT_ALIASES);
        final ListUndoDecoder.FormFamily[] authorizedArray = authorized.toArray(new ListUndoDecoder.FormFamily[0]);
        final GeneratedHistoryDecoderCoreCallSites core = GeneratedHistoryDecoderCoreCallSites.bind(resolver);
        return new HistoryDecoderRuntime(
                core, resolver, authorizedArray, floatColorAlphaAuthorized, morphKeyformContextAuthorized);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Function<HistoryDecoderRuntime, T> action) {
        final ActiveScope previous = ACTIVE_SCOPE.get();
        ACTIVE_SCOPE.set(new ActiveScope(resolver, handles));
        try {
            return action.apply(handles);
        } finally {
            if (previous == null) {
                ACTIVE_SCOPE.remove();
            } else {
                ACTIVE_SCOPE.set(previous);
            }
        }
    }

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<HistoryDecoderRuntime, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (HistoryDecoderRuntime transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    static HistoryDecoderRuntime current(final VerifiedMemberResolver resolver) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return active.handles();
        }
        return null;
    }

    static HistoryDecoderRuntime currentOrOpen(final VerifiedMemberResolver resolver) {
        final HistoryDecoderRuntime active = current(resolver);
        return active != null ? active : open(resolver);
    }

    boolean isClosed() {
        return closed || core.isClosed();
    }

    @Override
    public void close() {
        closed = true;
        closeQuietly(core);
        closeQuietly(selection);
        closeQuietly(property);
        closeQuietly(group);
        closeQuietly(basicData);
        closeQuietly(domain);
        closeQuietly(structure);
        selection = null;
        property = null;
        group = null;
        basicData = null;
        domain = null;
        structure = null;
        closeMap(catalogMethods);
        closeMap(catalogFields);
        closeMap(catalogStaticFields);
        closeMap(catalogClasses);
        resolverRef.clear();
    }

    GeneratedHistoryDecoderCoreCallSites core() {
        return core;
    }

    GeneratedHistoryDecoderSelectionCallSites selection() {
        final GeneratedHistoryDecoderSelectionCallSites existing = selection;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (selection == null) {
                selection = GeneratedHistoryDecoderSelectionCallSites.bind(requireActiveResolver("selection"));
            }
            return selection;
        }
    }

    GeneratedHistoryDecoderPropertyCallSites property() {
        final GeneratedHistoryDecoderPropertyCallSites existing = property;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (property == null) {
                property = GeneratedHistoryDecoderPropertyCallSites.bind(requireActiveResolver("property"));
            }
            return property;
        }
    }

    GeneratedHistoryDecoderGroupCallSites group() {
        final GeneratedHistoryDecoderGroupCallSites existing = group;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (group == null) {
                group = GeneratedHistoryDecoderGroupCallSites.bind(requireActiveResolver("group"));
            }
            return group;
        }
    }

    GeneratedHistoryDecoderBasicDataCallSites basicData() {
        final GeneratedHistoryDecoderBasicDataCallSites existing = basicData;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (basicData == null) {
                basicData = GeneratedHistoryDecoderBasicDataCallSites.bind(requireActiveResolver("basicData"));
            }
            return basicData;
        }
    }

    GeneratedHistoryDecoderDomainCallSites domain() {
        final GeneratedHistoryDecoderDomainCallSites existing = domain;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (domain == null) {
                domain = GeneratedHistoryDecoderDomainCallSites.bind(requireActiveResolver("domain"));
            }
            return domain;
        }
    }

    GeneratedHistoryDecoderStructureCallSites structure() {
        final GeneratedHistoryDecoderStructureCallSites existing = structure;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            if (structure == null) {
                structure = GeneratedHistoryDecoderStructureCallSites.bind(requireActiveResolver("structure"));
            }
            return structure;
        }
    }

    ListUndoDecoder.FormFamily[] authorizedFormFamilies() {
        return authorizedFormFamilies;
    }

    boolean isFormFamilyAuthorized(final ListUndoDecoder.FormFamily family) {
        for (final ListUndoDecoder.FormFamily authorized : authorizedFormFamilies) {
            if (authorized == family) {
                return true;
            }
        }
        return false;
    }

    boolean isFormFamilyExactInstance(final ListUndoDecoder.FormFamily family, final Object value) {
        return isExactClass(family.classAlias(), value);
    }

    Object invokeFormFamilySource(final ListUndoDecoder.FormFamily family, final Object form) {
        final GeneratedHistoryDecoderDomainCallSites dom = domain();
        final VerifiedMethodCallSite sourceMethod =
                switch (family) {
                    case ART_MESH -> dom.artMeshFormSource();
                    case ART_PATH -> dom.artPathFormSource();
                    case WARP_DEFORMER, ROTATION_DEFORMER -> dom.deformerFormSource();
                    case GLUE -> dom.glueFormSource();
                    case PART -> dom.partFormSource();
                    case ALIAS -> dom.aliasFormSource();
                };
        return sourceMethod.invoke(form);
    }

    boolean isFloatColorAlphaAuthorized() {
        return floatColorAlphaAuthorized;
    }

    boolean isMorphKeyformContextAuthorized() {
        return morphKeyformContextAuthorized;
    }

    boolean hasMethod(final String alias) {
        if (isClosed()) {
            return false;
        }
        if (catalogMethods.containsKey(alias)) {
            return true;
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        return resolver != null && resolver.hasAlias(alias);
    }

    boolean isExactClass(final String alias, final Object value) {
        if (isClosed()) {
            throw missing(alias);
        }
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = exactOwnerBinaryNames.get(alias);
        if (expectedBinaryName == null) {
            throw missing(alias);
        }
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return catalogClass(alias).isExactInstance(value);
    }

    VerifiedMethodCallSite catalogMethod(final String alias) {
        final VerifiedMethodCallSite existing = catalogMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogMethods.computeIfAbsent(alias, resolver::bind);
    }

    VerifiedFieldHandle catalogField(final String alias) {
        final VerifiedFieldHandle existing = catalogFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogFields.computeIfAbsent(alias, resolver::bindField);
    }

    VerifiedFieldHandle catalogStaticField(final String alias) {
        final VerifiedFieldHandle existing = catalogStaticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogStaticFields.computeIfAbsent(alias, resolver::bindStaticField);
    }

    VerifiedClassCheck catalogClass(final String alias) {
        final VerifiedClassCheck existing = catalogClasses.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return catalogClasses.computeIfAbsent(alias, resolver::bindClass);
    }

    private VerifiedMemberResolver requireActiveResolver(final String alias) {
        if (isClosed()) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "HistoryDecoderRuntime has been closed.",
                    null);
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        if (resolver == null) {
            throw missing(alias);
        }
        return resolver;
    }

    BoundedString readGuid(final Object guid) {
        if (guid == null) {
            return BoundedString.EMPTY;
        }
        if (!core.hasGuidValue()) {
            throw missing("cubism.editor-model.guid.value");
        }
        final Object raw = core.guidValue().invoke(guid);
        if (!(raw instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    static Object resolvePostState(final Object target, final Object redo, final boolean mayReadLiveTarget) {
        if (redo != null) {
            return redo;
        }
        return mayReadLiveTarget ? target : null;
    }

    static FormScopeSummary summarizeFormScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderRuntime handles,
            final Object formAnimationSet,
            final Boolean isLocal) {
        final Object rawMap = handles.basicData().formAnimationSetFormMap().invoke(formAnimationSet, isLocal);
        if (!(rawMap instanceof Map<?, ?> formMap)) {
            return null;
        }
        int targets = 0;
        int keyframes = 0;
        boolean truncated = false;
        for (final Object value : formMap.values()) {
            if (targets >= NativeHistoryDecodeContext.MAX_NODES) {
                truncated = true;
                break;
            }
            targets++;
            if (value instanceof Map<?, ?> nestedMap) {
                keyframes += nestedMap.size();
            } else if (value instanceof Collection<?> nestedCollection) {
                keyframes += nestedCollection.size();
            } else if (value != null && resolver.hasAlias(FORM_KEY_FORMS_KEYFRAMES)) {
                final Object rawList =
                        handles.basicData().formKeyFormsKeyframes().invoke(value);
                if (rawList instanceof Collection<?> keyformList) {
                    keyframes += keyformList.size();
                }
            }
        }
        return new FormScopeSummary(formMap.size(), keyframes, truncated);
    }

    static Object safeInvoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return withHandles(resolver, handles -> safeInvoke(handles, alias, receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static Object safeInvoke(final HistoryDecoderRuntime handles, final String alias, final Object receiver) {
        if (receiver == null || !handles.hasMethod(alias)) {
            return null;
        }
        try {
            return handles.catalogMethod(alias).invoke(receiver);
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static Object safeReadField(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        if (receiver == null || !resolver.hasAlias(alias)) {
            return null;
        }
        try {
            return withHandles(resolver, handles -> handles.catalogField(alias).read(receiver));
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    static NativeHistoryDecodeResult targetWithoutPostState(final String label, final HistoryTarget target) {
        return NativeHistoryDecodeResult.decoded(new HistoryEntryDetail(
                label,
                HistoryAction.DetailLevel.PARTIAL,
                HistoryOrigin.hostUnattributed(),
                List.of(target),
                List.of(),
                Optional.empty(),
                Optional.of(POST_STATE_UNAVAILABLE)));
    }

    static HistoryChange setChange(final String property, final String before, final String after) {
        return new HistoryChange(
                HistoryChange.Operation.SET,
                Optional.of(0),
                Optional.of(property),
                Optional.of(before),
                Optional.of(after),
                OBJECT_CONTEXT);
    }

    static BoundedString readBoundedString(final Object value) {
        if (value == null) {
            return BoundedString.EMPTY;
        }
        if (!(value instanceof String text)) {
            return BoundedString.INVALID;
        }
        return boundText(text);
    }

    static BoundedString boundText(final String text) {
        final String trimmed = text.trim();
        if (trimmed.length() <= NativeHistoryDecodeContext.MAX_STRING_LENGTH) {
            return new BoundedString(trimmed, false, false);
        }
        return new BoundedString(trimmed.substring(0, NativeHistoryDecodeContext.MAX_STRING_LENGTH), true, false);
    }

    static VerifiedAccessException missing(final String alias) {
        return new VerifiedAccessException(
                alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
    }

    private static void closeQuietly(final AutoCloseable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (final Exception ignored) {
            // Best-effort cleanup of bound handle tables.
        }
    }

    private static <T extends AutoCloseable> void closeMap(final ConcurrentHashMap<String, T> map) {
        for (final T handle : map.values()) {
            closeQuietly(handle);
        }
        map.clear();
    }
}
