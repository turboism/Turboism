package dev.turboism.exportsettings.dialog;

import dev.turboism.adapter.cubism.lifecycle.ExportLifecycleCoordinator;
import dev.turboism.sdk.cubism.export.ExportLifecycleEvent;
import dev.turboism.sdk.plugin.Registration;
import java.lang.ref.Reference;
import java.lang.ref.ReferenceQueue;
import java.lang.ref.WeakReference;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Package-private dialog state, binding, option-resolution, and veto-decision value types for
 * {@link RuntimeExportSettingsAuthority}.
 */
final class ExportSettingsDialogStateTypes {

    private ExportSettingsDialogStateTypes() {}

    static final class PendingNativeExport {
        final Object owner;
        final ExportLifecycleCoordinator coordinator;
        final ExportLifecycleCoordinator.Invocation invocation;
        volatile Optional<String> targetName = Optional.empty();

        PendingNativeExport(
                final Object owner,
                final ExportLifecycleCoordinator coordinator,
                final ExportLifecycleCoordinator.Invocation invocation) {
            this.owner = owner;
            this.coordinator = coordinator;
            this.invocation = invocation;
        }
    }

    record Binding(
            String pluginId,
            long pluginGeneration,
            RuntimeExportSettingsContributionRegistry registry,
            Function<String, String> labelResolver) {
        Binding {
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(registry, "registry");
            Objects.requireNonNull(labelResolver, "labelResolver");
        }
    }

    /** One immutable option with its owning registry route. */
    record ResolvedOption(
            OptionIdentity identity,
            String optionId,
            String label,
            String pluginId,
            long pluginGeneration,
            RuntimeExportSettingsContributionRegistry registry) {
        ResolvedOption {
            Objects.requireNonNull(identity, "identity");
            Objects.requireNonNull(optionId, "optionId");
            Objects.requireNonNull(label, "label");
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(registry, "registry");
        }
    }

    /** Exact plugin-generation-local identity; local option ids are never global keys. */
    record OptionIdentity(String pluginId, long pluginGeneration, String optionId) {
        OptionIdentity {
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(optionId, "optionId");
        }

        String selectionKey() {
            return pluginId.length() + ":" + pluginId + ":" + pluginGeneration + ":" + optionId.length() + ":"
                    + optionId;
        }
    }

    /** Immutable snapshot of one dialog open; {@code failureKey} is non-null when unavailable. */
    record DialogSnapshot(List<ResolvedOption> options, String failureKey) {
        DialogSnapshot {
            options = List.copyOf(Objects.requireNonNull(options, "options"));
        }
    }

    static ExportLifecycleEvent.Descriptor nativeExportDescriptor(
            final ExportLifecycleEvent.Origin origin, final ExportSettingsIdentity identity) {
        return new ExportLifecycleEvent.Descriptor(
                ExportLifecycleEvent.Kind.EMBEDDED_MODEL,
                origin,
                identity == null ? Optional.empty() : Optional.of(identity.documentId()),
                identity == null
                        ? Optional.empty()
                        : Optional.of(identity.modelId().value()),
                Optional.empty(),
                Optional.empty());
    }

    /**
     * One decision-gate outcome: {@code allowed} continues the native export; a veto
     * with {@code vetoKey == null} is the armed orchestration handoff (the session
     * reports its own outcome); a veto with a key must reach the user-visible sink.
     */
    record Decision(
            boolean allowed,
            String vetoKey,
            String vetoDetail,
            ExportLifecycleCoordinator.Invocation lifecycleInvocation) {
        static Decision proceed() {
            return new Decision(true, null, null, null);
        }

        static Decision proceed(final ExportLifecycleCoordinator.Invocation invocation) {
            return new Decision(true, null, null, invocation);
        }

        static Decision silentVeto() {
            return new Decision(false, null, null, null);
        }

        static Decision vetoed(final String key) {
            return new Decision(false, key, null, null);
        }

        static Decision vetoed(final String key, final String detail) {
            return new Decision(false, key, detail, null);
        }
    }

    record SelectionRead(Map<String, Boolean> selection, boolean complete) {
        SelectionRead {
            selection = Map.copyOf(Objects.requireNonNull(selection, "selection"));
        }

        static SelectionRead unavailable() {
            return new SelectionRead(Map.of(), false);
        }
    }

    record IdentityRead(Optional<ExportSettingsIdentity> identity, boolean failed) {
        IdentityRead {
            identity = Objects.requireNonNull(identity, "identity");
        }

        static IdentityRead unavailable() {
            return new IdentityRead(Optional.empty(), true);
        }
    }

    /** Dialog-scoped state; transitions are synchronized on this object, never on lifecycle locks. */
    static final class DialogState<B> {
        private final List<ResolvedOption> options;
        private final long hostGeneration;
        private final ExportSettingsIdentity capturedIdentity;
        private String failureKey;
        private boolean invalidated;
        private boolean terminal;
        private B backend;
        private Registration attachment;

        DialogState(
                final List<ResolvedOption> options,
                final String failureKey,
                final long hostGeneration,
                final ExportSettingsIdentity capturedIdentity) {
            this.options = List.copyOf(options);
            this.failureKey = failureKey;
            this.hostGeneration = hostGeneration;
            this.capturedIdentity = capturedIdentity;
            this.invalidated = failureKey != null;
        }

        synchronized List<ResolvedOption> options() {
            return options;
        }

        synchronized String failureKey() {
            return failureKey;
        }

        synchronized long hostGeneration() {
            return hostGeneration;
        }

        synchronized ExportSettingsIdentity capturedIdentity() {
            return capturedIdentity;
        }

        synchronized boolean invalidated() {
            return invalidated;
        }

        synchronized boolean acceptsAttachment() {
            return !terminal && !invalidated && attachment == null;
        }

        synchronized void attach(final B requestedBackend, final Registration requestedAttachment) {
            backend = Objects.requireNonNull(requestedBackend, "backend");
            attachment = Objects.requireNonNull(requestedAttachment, "attachment");
        }

        synchronized void invalidate(final String key) {
            failureKey = Objects.requireNonNull(key, "key");
            invalidated = true;
        }

        synchronized void cancel() {
            terminal = true;
        }

        synchronized void terminal() {
            terminal = true;
        }

        synchronized B backend() {
            return backend;
        }

        synchronized Registration takeAttachment() {
            final Registration requested = attachment;
            attachment = null;
            backend = null;
            return requested;
        }
    }

    /** Synchronized weak-identity map for invalid dialog failure keys without invoking host equals/hashCode. */
    static final class WeakIdentityRegistry<V> {
        private final HashMap<Key, V> entries = new HashMap<>();
        private final ReferenceQueue<Object> queue = new ReferenceQueue<>();

        synchronized V get(final Object key) {
            if (key == null) {
                return null;
            }
            expungeStale();
            try {
                return entries.get(new LookupKey(key));
            } finally {
                Reference.reachabilityFence(key);
            }
        }

        synchronized void put(final Object key, final V value) {
            Objects.requireNonNull(key, "key");
            expungeStale();
            try {
                entries.put(new WeakKey(key, queue), value);
            } finally {
                Reference.reachabilityFence(key);
            }
        }

        synchronized void remove(final Object key) {
            if (key == null) {
                return;
            }
            expungeStale();
            try {
                entries.remove(new LookupKey(key));
            } finally {
                Reference.reachabilityFence(key);
            }
        }

        private void expungeStale() {
            Reference<?> ref;
            while ((ref = queue.poll()) != null) {
                entries.remove(ref);
            }
        }

        private interface Key {
            Object referent();

            int identityHash();
        }

        private static final class WeakKey extends WeakReference<Object> implements Key {
            private final int hash;

            WeakKey(final Object referent, final ReferenceQueue<Object> queue) {
                super(referent, queue);
                this.hash = System.identityHashCode(referent);
            }

            @Override
            public Object referent() {
                return get();
            }

            @Override
            public int identityHash() {
                return hash;
            }

            @Override
            public int hashCode() {
                return hash;
            }

            @Override
            public boolean equals(final Object other) {
                if (this == other) {
                    return true;
                }
                if (!(other instanceof Key key) || hash != key.identityHash()) {
                    return false;
                }
                final Object target = get();
                return target != null && target == key.referent();
            }
        }

        private static final class LookupKey implements Key {
            private final Object target;
            private final int hash;

            LookupKey(final Object target) {
                this.target = target;
                this.hash = System.identityHashCode(target);
            }

            @Override
            public Object referent() {
                return target;
            }

            @Override
            public int identityHash() {
                return hash;
            }

            @Override
            public int hashCode() {
                return hash;
            }

            @Override
            public boolean equals(final Object other) {
                return other instanceof Key key && hash == key.identityHash() && target == key.referent();
            }
        }
    }
}
