package dev.turboism.ui.toolbar;

import dev.turboism.core.runtime.Registrations;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.action.EditorUiActionRouter;
import dev.turboism.ui.contribution.EditorUiContribution;
import dev.turboism.ui.contribution.EditorUiContributionProvider;
import dev.turboism.ui.contribution.EditorUiProviderAdmission;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Reversible horizontal tool-strip provider shared by fake and verified host operations. */
public final class HorizontalToolbarContributionProvider implements EditorUiContributionProvider {

    private final EditorUiProviderAdmission admission;
    private final HorizontalToolbarHostOperations host;
    private final EditorUiActionRouter actionRouter;

    /**
     * Creates a new {@code HorizontalToolbarContributionProvider} instance.
     *
     * @param admission the admission
     * @param host the host
     * @param actionRouter the action router
     */
    public HorizontalToolbarContributionProvider(
            final EditorUiProviderAdmission admission,
            final HorizontalToolbarHostOperations host,
            final EditorUiActionRouter actionRouter) {
        this.admission = Objects.requireNonNull(admission, "admission");
        if (admission.family() != EditorUiFamily.HORIZONTAL_TOOLBAR) {
            throw new IllegalArgumentException("horizontal-toolbar provider requires HORIZONTAL_TOOLBAR admission");
        }
        this.host = Objects.requireNonNull(host, "host");
        this.actionRouter = Objects.requireNonNull(actionRouter, "actionRouter");
    }

    @Override
    public EditorUiFamily family() {
        return EditorUiFamily.HORIZONTAL_TOOLBAR;
    }

    @Override
    public EditorUiProviderAdmission admission() {
        return admission;
    }

    @Override
    public boolean supportsIncrementalReconcile() {
        return true;
    }

    @Override
    public Registration apply(final long hostGeneration, final List<EditorUiContribution<?>> contributions) {
        if (!admission.isAdmittedTo(hostGeneration)) {
            throw new IllegalStateException("horizontal-toolbar provider admission is stale");
        }
        final List<HorizontalToolbarContributionDescriptor> descriptors = contributions.stream()
                .map(HorizontalToolbarContributionDescriptor::from)
                .toList();
        final Session session = new Session(hostGeneration);
        session.reconcile(descriptors);
        session.bindRebuild();
        return session;
    }

    @Override
    public Registration reconcile(
            final long hostGeneration, final List<EditorUiContribution<?>> contributions, final Registration existing) {
        if (!admission.isAdmittedTo(hostGeneration)) {
            throw new IllegalStateException("horizontal-toolbar provider admission is stale");
        }
        final List<HorizontalToolbarContributionDescriptor> descriptors = contributions.stream()
                .map(HorizontalToolbarContributionDescriptor::from)
                .toList();
        if (existing instanceof Session session && session.hostGeneration == hostGeneration && !session.isClosed()) {
            session.reconcile(descriptors);
            return session;
        }
        if (existing != null) {
            existing.close();
        }
        final Session next = new Session(hostGeneration);
        next.reconcile(descriptors);
        next.bindRebuild();
        return next;
    }

    private final class Session implements Registration {
        private final long hostGeneration;
        private final Map<String, InstalledEntry> installed = new LinkedHashMap<>();
        private List<HorizontalToolbarContributionDescriptor> lastDescriptors = List.of();
        private Registration rebuildRegistration = () -> {};
        private boolean closed;

        private Session(final long hostGeneration) {
            this.hostGeneration = hostGeneration;
        }

        private synchronized boolean isClosed() {
            return closed;
        }

        private synchronized void bindRebuild() {
            if (closed) {
                return;
            }
            rebuildRegistration = host.onRebuild(this::rebuildAll);
        }

        private synchronized void rebuildAll() {
            if (closed) {
                return;
            }
            final List<Registration> toClose = new ArrayList<>(installed.size());
            for (final InstalledEntry entry : installed.values()) {
                toClose.add(entry.registration());
            }
            installed.clear();
            Registrations.closeReverseThrowingFirst(toClose);
            reconcile(lastDescriptors);
        }

        private synchronized void reconcile(final List<HorizontalToolbarContributionDescriptor> descriptors) {
            if (closed) {
                return;
            }
            lastDescriptors = List.copyOf(descriptors);
            final Map<String, HorizontalToolbarContributionDescriptor> desired = new LinkedHashMap<>();
            for (final HorizontalToolbarContributionDescriptor descriptor : descriptors) {
                desired.put(key(descriptor), descriptor);
            }

            final List<Registration> removals = new ArrayList<>();
            final var iterator = installed.entrySet().iterator();
            while (iterator.hasNext()) {
                final Map.Entry<String, InstalledEntry> entry = iterator.next();
                if (!desired.containsKey(entry.getKey())) {
                    removals.add(entry.getValue().registration());
                    iterator.remove();
                }
            }
            Registrations.closeReverseThrowingFirst(removals);

            final List<Registration> newlyAttached = new ArrayList<>();
            try {
                for (final Map.Entry<String, HorizontalToolbarContributionDescriptor> entry : desired.entrySet()) {
                    final String id = entry.getKey();
                    final HorizontalToolbarContributionDescriptor descriptor = entry.getValue();
                    final InstalledEntry existing = installed.get(id);
                    if (existing != null) {
                        if (existing.descriptor().equals(descriptor)) {
                            continue;
                        }
                        if (existing.registration()
                                        instanceof HorizontalToolbarHostOperations.UpdatableRegistration updatable
                                && updatable.update(descriptor)) {
                            installed.put(id, new InstalledEntry(descriptor, existing.registration()));
                            continue;
                        }
                        existing.registration().close();
                        installed.remove(id);
                    }
                    final Registration reg = host.attach(
                            descriptor,
                            (actionId, uiEvent) -> actionRouter.invoke(descriptor.pluginId(), actionId, uiEvent));
                    newlyAttached.add(reg);
                    installed.put(id, new InstalledEntry(descriptor, reg));
                }
            } catch (RuntimeException | Error failure) {
                Registrations.closeReverseThrowingFirst(newlyAttached);
                throw failure;
            }
        }

        @Override
        public synchronized void close() {
            if (closed) {
                return;
            }
            closed = true;
            final List<Registration> toClose = new ArrayList<>(installed.size() + 1);
            toClose.add(rebuildRegistration);
            for (final InstalledEntry entry : installed.values()) {
                toClose.add(entry.registration());
            }
            installed.clear();
            rebuildRegistration = () -> {};
            Registrations.closeReverseThrowingFirst(toClose);
        }

        private static String key(final HorizontalToolbarContributionDescriptor descriptor) {
            return descriptor.pluginId() + ":" + descriptor.contributionId();
        }
    }

    private record InstalledEntry(HorizontalToolbarContributionDescriptor descriptor, Registration registration) {}
}
