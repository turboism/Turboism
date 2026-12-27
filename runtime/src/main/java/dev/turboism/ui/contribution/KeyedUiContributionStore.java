package dev.turboism.ui.contribution;

import dev.turboism.internal.Requirements;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EditorUiFamily;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Composable keyed contribution store managing lifecycle transactions for one plugin and
 * {@link EditorUiFamily}.
 *
 * <p>Each contribution is keyed by its plugin-scoped identifier. Replacing an existing key closes
 * the replaced authority registration before registering the new contribution with the bound
 * {@link EditorUiContributionAuthority}. If the authority rejects the contribution with a
 * {@link RuntimeException} or {@link Error}, the pending entry is rolled back out of the store
 * before the failure propagates. Returned {@link Registration} handles are idempotent.</p>
 *
 * @param <T> the stored contribution payload type
 */
public final class KeyedUiContributionStore<T> {

    private final String pluginId;
    private final EditorUiFamily family;
    private final String authorityInUseMessage;
    private final String unregisteredMessage;
    private volatile EditorUiContributionAuthority contributionAuthority;
    private final Map<String, StoredContribution<T>> contributions = new ConcurrentHashMap<>();

    /**
     * Creates a keyed contribution store scoped to a single plugin and UI family.
     *
     * @param pluginId the owning plugin identifier
     * @param family the Editor UI family for contributions stored here
     * @param contributionAuthority the initial authority that owns host reconciliation
     * @param authorityInUseMessage diagnostic message used when rebinding to a different authority
     *     while contributions are still active
     * @param unregisteredMessage diagnostic message used if an unbound stored registration is
     *     accessed
     * @throws NullPointerException if any argument is {@code null}
     * @throws IllegalArgumentException if {@code pluginId}, {@code authorityInUseMessage}, or
     *     {@code unregisteredMessage} is blank
     */
    public KeyedUiContributionStore(
            final String pluginId,
            final EditorUiFamily family,
            final EditorUiContributionAuthority contributionAuthority,
            final String authorityInUseMessage,
            final String unregisteredMessage) {
        this.pluginId = Requirements.text(pluginId, "pluginId");
        this.family = Objects.requireNonNull(family, "family");
        this.contributionAuthority = Objects.requireNonNull(contributionAuthority, "contributionAuthority");
        this.authorityInUseMessage = Requirements.text(authorityInUseMessage, "authorityInUseMessage");
        this.unregisteredMessage = Requirements.text(unregisteredMessage, "unregisteredMessage");
    }

    /**
     * Rebinds the authority this store routes contributions through.
     *
     * <p>Permitted only while no contributions are registered, or when rebinding the same
     * authority instance.</p>
     *
     * @param authority the authority to route contributions through
     * @throws NullPointerException if {@code authority} is {@code null}
     * @throws IllegalStateException if contributions exist and {@code authority} differs from the
     *     current one
     */
    public synchronized void bindContributionAuthority(final EditorUiContributionAuthority authority) {
        final EditorUiContributionAuthority requested = Objects.requireNonNull(authority, "authority");
        if (!contributions.isEmpty() && contributionAuthority != requested) {
            throw new IllegalStateException(authorityInUseMessage);
        }
        contributionAuthority = requested;
    }

    /**
     * Registers or replaces a keyed contribution in the store and bound authority, then notifies
     * {@code onChanged}.
     *
     * @param id the contribution key within this plugin and family
     * @param order the deterministic ordering value for the contribution
     * @param payload the contribution payload to store and submit to the authority
     * @param onChanged callback invoked after registration and on the first {@code close()} of the
     *     returned registration
     * @return an idempotent {@link Registration} that unregisters this exact stored contribution
     * @throws NullPointerException if {@code id}, {@code payload}, or {@code onChanged} is
     *     {@code null}
     * @throws IllegalArgumentException if {@code id} is blank
     */
    public Registration contribute(final String id, final int order, final T payload, final Runnable onChanged) {
        final String contributionId = Requirements.text(id, "id");
        final T storedPayload = Objects.requireNonNull(payload, "payload");
        final Runnable changeCallback = Objects.requireNonNull(onChanged, "onChanged");
        final StoredContribution<T> stored = new StoredContribution<>(storedPayload);
        final StoredContribution<T> previous = contributions.put(contributionId, stored);
        if (previous != null) {
            previous.registration(unregisteredMessage).close();
        }
        final Registration authorityRegistration;
        try {
            authorityRegistration = contributionAuthority.contribute(new EditorUiContribution<>(
                    new EditorUiContributionIdentity(pluginId, family, contributionId), order, storedPayload));
        } catch (RuntimeException | Error failure) {
            contributions.remove(contributionId, stored);
            throw failure;
        }
        stored.bind(authorityRegistration);
        changeCallback.run();
        return new KeyedRegistration(contributionId, stored, changeCallback);
    }

    /**
     * Returns whether a contribution is currently registered under {@code id}.
     *
     * @param id the contribution key to check
     * @return {@code true} if a contribution is currently stored under {@code id}
     */
    public boolean containsKey(final String id) {
        return contributions.containsKey(id);
    }

    /**
     * Returns the number of currently registered contributions.
     *
     * @return the active contribution count
     */
    public int size() {
        return contributions.size();
    }

    /**
     * Returns an immutable snapshot of all currently stored contribution payloads.
     *
     * @return an unmodifiable list of stored payloads
     */
    public List<T> snapshotValues() {
        return contributions.values().stream().map(StoredContribution::payload).toList();
    }

    private final class KeyedRegistration implements Registration {
        private final String id;
        private final StoredContribution<T> stored;
        private final Runnable onChanged;
        private boolean closed;

        private KeyedRegistration(final String id, final StoredContribution<T> stored, final Runnable onChanged) {
            this.id = id;
            this.stored = stored;
            this.onChanged = onChanged;
        }

        @Override
        public void close() {
            if (closed) {
                return;
            }
            closed = true;
            if (contributions.remove(id, stored)) {
                stored.registration(unregisteredMessage).close();
            }
            onChanged.run();
        }
    }

    private static final class StoredContribution<T> {
        private final T payload;
        private Registration registration;

        private StoredContribution(final T payload) {
            this.payload = Objects.requireNonNull(payload, "payload");
        }

        private T payload() {
            return payload;
        }

        private void bind(final Registration authorityRegistration) {
            registration = Objects.requireNonNull(authorityRegistration, "authorityRegistration");
        }

        private Registration registration(final String unregisteredMessage) {
            if (registration == null) {
                throw new IllegalStateException(unregisteredMessage);
            }
            return registration;
        }
    }
}
