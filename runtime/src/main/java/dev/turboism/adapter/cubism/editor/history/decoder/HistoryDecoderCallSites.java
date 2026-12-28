package dev.turboism.adapter.cubism.editor.history.decoder;

import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Module-level prebound handle table for {@code dev.turboism.adapter.cubism.editor.history.decoder}.
 *
 * <p>Binds verified method, field, and class-check handles on demand per {@link VerifiedMemberResolver}
 * inside a {@link VerifiedCallSiteBundle} without retaining a strong reference back to the resolver,
 * preserving lazy host-class loading for unmatched decoders while eliminating repeated string-alias
 * dispatch and per-element {@link ListUndoDecoder.FormFamily} authorization scans on hot paths.</p>
 */
final class HistoryDecoderCallSites implements AutoCloseable {

    private static final String MISSING_HANDLE_MESSAGE = "Verified host selector is unavailable in the access plan.";

    private record ActiveScope(VerifiedMemberResolver resolver, HistoryDecoderCallSites handles) {}

    private static final ThreadLocal<ActiveScope> ACTIVE_SCOPE = new ThreadLocal<>();

    private final WeakReference<VerifiedMemberResolver> resolverRef;
    private final VerifiedCallSiteBundle bundle = new VerifiedCallSiteBundle();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> methods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedMethodCallSite> staticMethods = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> fields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedFieldHandle> staticFields = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, VerifiedClassCheck> classes = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, String> exactOwnerBinaryNames = new ConcurrentHashMap<>();

    // Precomputed ListUndoDecoder hot-path authorization (metadata-only; loads no host classes).
    private final ListUndoDecoder.FormFamily[] authorizedFormFamilies;
    private final boolean floatColorAlphaAuthorized;

    // Optional direct hot-path fields retained for compatibility with ListUndoDecoder fast paths.
    final VerifiedMethodCallSite listUndo = null;
    final VerifiedMethodCallSite listRedo = null;
    final VerifiedMethodCallSite listTarget = null;
    final VerifiedMethodCallSite formGuid = null;
    final VerifiedMethodCallSite formGuidValue = null;
    final VerifiedMethodCallSite partSourceId = null;
    final VerifiedMethodCallSite partIdValue = null;
    final VerifiedMethodCallSite controllableSourceId = null;
    final VerifiedMethodCallSite idValue = null;
    final VerifiedMethodCallSite controllableSourceLocalName = null;
    final VerifiedMethodCallSite keyformGrid = null;
    final VerifiedMethodCallSite keyformGridBindings = null;
    final VerifiedMethodCallSite keyformGridFormsForGuid = null;
    final VerifiedClassCheck keyformOnGridClass = null;
    final VerifiedMethodCallSite keyformOnGridAccessKey = null;
    final VerifiedClassCheck keyformAccessKeyClass = null;
    final VerifiedMethodCallSite keyformAccessKeyCoordinates = null;
    final VerifiedClassCheck keyOnParameterClass = null;
    final VerifiedMethodCallSite keyOnParameterBinding = null;
    final VerifiedClassCheck keyformBindingClass = null;
    final VerifiedMethodCallSite keyformBindingParameter = null;
    final VerifiedMethodCallSite parameterSourceId = null;
    final VerifiedMethodCallSite parameterSourceName = null;
    final VerifiedMethodCallSite keyOnParameterValue = null;
    final VerifiedMethodCallSite floatColorRed = null;
    final VerifiedMethodCallSite floatColorGreen = null;
    final VerifiedMethodCallSite floatColorBlue = null;
    final VerifiedMethodCallSite floatColorAlpha = null;

    private HistoryDecoderCallSites(
            final VerifiedMemberResolver resolver,
            final ListUndoDecoder.FormFamily[] authorizedFormFamilies,
            final boolean floatColorAlphaAuthorized) {
        this.resolverRef = new WeakReference<>(resolver);
        this.authorizedFormFamilies = authorizedFormFamilies;
        this.floatColorAlphaAuthorized = floatColorAlphaAuthorized;
    }

    static HistoryDecoderCallSites open(final VerifiedMemberResolver resolver) {
        Objects.requireNonNull(resolver, "resolver");
        final List<ListUndoDecoder.FormFamily> authorized = new ArrayList<>();
        for (final ListUndoDecoder.FormFamily family : ListUndoDecoder.FormFamily.values()) {
            if (NativeHistoryDecoderRegistry.authorized(resolver, family.requiredAliases())) {
                authorized.add(family);
            }
        }
        final boolean floatColorAlphaAuthorized =
                NativeHistoryDecoderRegistry.authorized(resolver, Set.of("cubism.editor-model.float-color.alpha"));
        return new HistoryDecoderCallSites(
                resolver, authorized.toArray(new ListUndoDecoder.FormFamily[0]), floatColorAlphaAuthorized);
    }

    static <T> T runWithScope(
            final VerifiedMemberResolver resolver,
            final HistoryDecoderCallSites handles,
            final Function<HistoryDecoderCallSites, T> action) {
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

    static <T> T withHandles(final VerifiedMemberResolver resolver, final Function<HistoryDecoderCallSites, T> action) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return action.apply(active.handles());
        }
        try (HistoryDecoderCallSites transientHandles = open(resolver)) {
            return runWithScope(resolver, transientHandles, action);
        }
    }

    static HistoryDecoderCallSites currentOrOpen(final VerifiedMemberResolver resolver) {
        final ActiveScope active = ACTIVE_SCOPE.get();
        if (active != null && active.resolver() == resolver && !active.handles().isClosed()) {
            return active.handles();
        }
        return open(resolver);
    }

    boolean isClosed() {
        return bundle.isClosed();
    }

    @Override
    public void close() {
        bundle.close();
        resolverRef.clear();
        methods.clear();
        staticMethods.clear();
        fields.clear();
        staticFields.clear();
        classes.clear();
        exactOwnerBinaryNames.clear();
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
        return isExactInstance(family.classAlias(), value);
    }

    Object invokeFormFamilySource(final ListUndoDecoder.FormFamily family, final Object form) {
        return requireMethod(family.sourceAlias()).invoke(form);
    }

    boolean isFloatColorAlphaAuthorized() {
        return floatColorAlphaAuthorized;
    }

    Object invoke(final String alias, final Object target) {
        return requireMethod(alias).invoke(target);
    }

    Object invoke(final String alias, final Object target, final Object arg0) {
        return requireMethod(alias).invoke(target, arg0);
    }

    Object invoke(final String alias, final Object target, final Object arg0, final Object arg1) {
        return requireMethod(alias).invoke(target, arg0, arg1);
    }

    Object invoke(final String alias, final Object target, final Object... arguments) {
        return requireMethod(alias).invoke(target, arguments);
    }

    Object invokeStatic(final String alias) {
        return requireStaticMethod(alias).invokeStatic();
    }

    Object invokeStatic(final String alias, final Object arg0) {
        return requireStaticMethod(alias).invokeStatic(arg0);
    }

    Object invokeStatic(final String alias, final Object... arguments) {
        return requireStaticMethod(alias).invokeStatic(arguments);
    }

    Object readField(final String alias, final Object target) {
        return requireField(alias).read(target);
    }

    Object readStaticField(final String alias) {
        return requireStaticField(alias).readStatic();
    }

    boolean isInstance(final String alias, final Object value) {
        return requireClassCheck(alias).isInstance(value);
    }

    boolean isExactInstance(final String alias, final Object value) {
        if (value == null) {
            return false;
        }
        final String expectedBinaryName = requireExactOwnerBinaryName(alias);
        if (!expectedBinaryName.equals(value.getClass().getName())) {
            return false;
        }
        return requireClassCheck(alias).isExactInstance(value);
    }

    private String requireExactOwnerBinaryName(final String alias) {
        final String existing = exactOwnerBinaryNames.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return exactOwnerBinaryNames.computeIfAbsent(alias, key -> {
            final dev.turboism.mapping.verification.StaticSelector selector = resolver.verifiedSelector(key);
            if (selector.kind() != dev.turboism.mapping.verification.StaticSelector.Kind.CLASS) {
                throw new VerifiedAccessException(
                        key,
                        VerifiedAccessException.FailureKind.RESOLUTION,
                        "Verified host selector is not a class.",
                        null);
            }
            return selector.ownerInternalName().replace('/', '.');
        });
    }

    boolean hasMethod(final String alias) {
        if (bundle.isClosed()) {
            return false;
        }
        if (methods.containsKey(alias)) {
            return true;
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        return resolver != null && resolver.hasAlias(alias);
    }

    VerifiedMethodCallSite requireMethod(final String alias) {
        final VerifiedMethodCallSite existing = methods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return methods.computeIfAbsent(alias, key -> bundle.register(resolver.bind(key)));
    }

    VerifiedMethodCallSite requireStaticMethod(final String alias) {
        final VerifiedMethodCallSite existing = staticMethods.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticMethods.computeIfAbsent(alias, key -> bundle.register(resolver.bindStatic(key)));
    }

    VerifiedFieldHandle requireField(final String alias) {
        final VerifiedFieldHandle existing = fields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return fields.computeIfAbsent(alias, key -> bundle.register(resolver.bindField(key)));
    }

    VerifiedFieldHandle requireStaticField(final String alias) {
        final VerifiedFieldHandle existing = staticFields.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return staticFields.computeIfAbsent(alias, key -> bundle.register(resolver.bindStaticField(key)));
    }

    VerifiedClassCheck requireClassCheck(final String alias) {
        final VerifiedClassCheck existing = classes.get(alias);
        if (existing != null) {
            return existing;
        }
        final VerifiedMemberResolver resolver = requireActiveResolver(alias);
        return classes.computeIfAbsent(alias, key -> bundle.register(resolver.bindClass(key)));
    }

    private VerifiedMemberResolver requireActiveResolver(final String alias) {
        if (bundle.isClosed()) {
            throw new VerifiedAccessException(
                    alias,
                    VerifiedAccessException.FailureKind.RESOLUTION,
                    "HistoryDecoderCallSites has been closed.",
                    null);
        }
        final VerifiedMemberResolver resolver = resolverRef.get();
        if (resolver == null) {
            throw missing(alias);
        }
        return resolver;
    }

    static VerifiedAccessException missing(final String alias) {
        return new VerifiedAccessException(
                alias, VerifiedAccessException.FailureKind.RESOLUTION, MISSING_HANDLE_MESSAGE, null);
    }
}
