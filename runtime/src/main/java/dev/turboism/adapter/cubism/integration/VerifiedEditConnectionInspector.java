package dev.turboism.adapter.cubism.integration;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.util.Objects;
import java.util.Optional;

/**
 * Production {@link EditConnectionInspector}: reads the host's per-connection {@code ab}
 * session record exclusively through the verified WebSocket selectors.
 *
 * <p>Resolution chain (all members evidenced in
 * {@code host-evidence/integration-54compat/dispatcher-internals.md} and bound in the
 * editor-model verification records):</p>
 *
 * <pre>
 *   x.a            (holder singleton field, public static final)
 *     -&gt; x.a()    (dispatcher instance getter → l)
 *     -&gt; l.b(ws)  (socket → ab session record)
 *     -&gt; ab.h()   (registration-complete flag)
 *     -&gt; ab.g()   (persisted plugin authorization)
 *     -&gt; ab.i()   (per-connection session key)
 * </pre>
 *
 * <p>Any resolution or invocation failure — missing verified bindings, a stale host class
 * shape, an absent record — yields {@link Optional#empty()}: the router then answers
 * {@code PluginNotRegistered}, which is the fail-closed direction.</p>
 */
public final class VerifiedEditConnectionInspector implements EditConnectionInspector {
    private static final EditorCallSiteScope<GeneratedEditToggleIntegrationCallSites> CALL_SITE_SCOPE =
            new EditorCallSiteScope<>(
                    GeneratedEditToggleIntegrationCallSites::bind,
                    GeneratedEditToggleIntegrationCallSites::isClosed,
                    GeneratedEditToggleIntegrationCallSites::close);

    /** Verified alias constants matching the editor-model verification records. */
    public static final String ALIAS_HOLDER_INSTANCE = "cubism.integration.websocket.dispatch.holder-instance";

    /** Alias dispatcher instance. */
    public static final String ALIAS_DISPATCHER_INSTANCE = "cubism.integration.websocket.dispatch.instance";
    /** Alias session lookup. */
    public static final String ALIAS_SESSION_LOOKUP = "cubism.integration.websocket.dispatch.session-lookup";
    /** Alias session socket. */
    public static final String ALIAS_SESSION_SOCKET = "cubism.integration.websocket.session.socket";
    /** Alias session registered. */
    public static final String ALIAS_SESSION_REGISTERED = "cubism.integration.websocket.session.registered";
    /** Alias session approved. */
    public static final String ALIAS_SESSION_APPROVED = "cubism.integration.websocket.session.approved";
    /** Alias session key. */
    public static final String ALIAS_SESSION_KEY = "cubism.integration.websocket.session.key";

    private final VerifiedMemberResolver resolver;

    /**
     * Creates a new {@code VerifiedEditConnectionInspector} instance.
     *
     * @param resolver the resolver
     */
    public VerifiedEditConnectionInspector(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    @Override
    public Optional<EditConnectionInfo> inspect(final Object socket) {
        if (socket == null) {
            return Optional.empty();
        }
        try {
            final Object holder = CALL_SITE_SCOPE.getStaticField(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketDispatchHolderInstance);
            if (holder == null) {
                return Optional.empty();
            }
            final Object dispatcher = CALL_SITE_SCOPE.call(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketDispatchInstance, holder);
            if (dispatcher == null) {
                return Optional.empty();
            }
            final Object record = CALL_SITE_SCOPE.call(
                    resolver,
                    GeneratedEditToggleIntegrationCallSites::websocketDispatchSessionLookup,
                    dispatcher,
                    socket);
            if (record == null) {
                return Optional.empty();
            }
            // Sanity: the record must name this socket — a mismatched record means the host
            // surface drifted and the whole inspection is untrusted.
            final Object owner = CALL_SITE_SCOPE.call(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketSessionSocket, record);
            if (owner != socket) {
                return Optional.empty();
            }
            final boolean registered = Boolean.TRUE.equals(CALL_SITE_SCOPE.call(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketSessionRegistered, record));
            final boolean authorized = Boolean.TRUE.equals(CALL_SITE_SCOPE.call(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketSessionApproved, record));
            final Object key = CALL_SITE_SCOPE.call(
                    resolver, GeneratedEditToggleIntegrationCallSites::websocketSessionKey, record);
            return Optional.of(
                    new EditConnectionInfo(registered, authorized, key instanceof String text ? text : "", ""));
        } catch (RuntimeException | LinkageError failure) {
            return Optional.empty();
        }
    }
}
